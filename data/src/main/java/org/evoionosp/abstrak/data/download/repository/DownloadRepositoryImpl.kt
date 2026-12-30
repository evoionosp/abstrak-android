package org.evoionosp.abstrak.data.download.repository
import android.database.sqlite.SQLiteFullException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.mapper.toAudiobook
import org.evoionosp.abstrak.data.download.file.DownloadFileStore
import org.evoionosp.abstrak.data.download.file.isPlayableDownload
import org.evoionosp.abstrak.data.download.local.dao.TrackDownloadDao
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.download.local.mapper.queuedRow
import org.evoionosp.abstrak.data.download.local.mapper.toDomain
import org.evoionosp.abstrak.data.download.work.DownloadWorkScheduler
import org.evoionosp.abstrak.data.download.work.inoFromUrl
import org.evoionosp.abstrak.data.storage.StorageMeter
import org.evoionosp.abstrak.domain.download.model.BookDownloadSummary
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionStore
import timber.log.Timber

@Singleton
class DownloadRepositoryImpl
    @Inject
    constructor(
        private val trackDownloadDao: TrackDownloadDao,
        private val audiobookDetailDao: AudiobookDetailDao,
        private val fileStore: DownloadFileStore,
        private val storageMeter: StorageMeter,
        private val scheduler: DownloadWorkScheduler,
        private val sessionStore: SessionStore,
        private val accountDataLock: AccountDataLock,
        @Named("io") private val ioDispatcher: CoroutineDispatcher,
        @Named("application_scope") private val applicationScope: CoroutineScope,
    ) : DownloadRepository {
        private val filesDeleted = MutableStateFlow(0)

        override fun observeTrackDownloads(audiobookId: String): Flow<List<TrackDownload>> =
            combine(
                trackDownloadDao.observeForBook(audiobookId),
                audiobookDetailDao.observeTracks(audiobookId),
            ) { rows, tracks ->
                val remoteUrls = tracks.associate { it.trackIndex to it.remoteUrl }
                rows.map { it.toReportedDownload(remoteUrls[it.trackIndex]) }
            }.flowOn(ioDispatcher)

        override fun observeDownloadedBooks(): Flow<List<DownloadedBook>> =
            combine(
                trackDownloadDao.observeDownloadedBooks(),
                // a download change re-runs only the first query, so each change emits once, consistently
                audiobookDetailDao.observeAllTracks(),
            ) { books, tracks ->
                val remoteUrls = tracks.associate { (it.audiobookId to it.trackIndex) to it.remoteUrl }
                books.mapNotNull { book ->
                    book.downloads
                        .map { it.toReportedDownload(remoteUrls[it.audiobookId to it.trackIndex]) }
                        .toSummaryOrNull(book.detail.audiobookId)
                        ?.let { summary -> DownloadedBook(audiobook = book.detail.toAudiobook(), summary = summary) }
                }
            }.flowOn(ioDispatcher)

        /** A row as the app sees it: finished only while it can play, see [isUsable]. */
        private fun TrackDownloadEntity.toReportedDownload(catalogRemoteUrl: String?): TrackDownload {
            val download = toDomain()
            val unusable = download.status == DownloadStatus.COMPLETED && !isUsable(catalogRemoteUrl)
            return if (unusable) download.copy(status = DownloadStatus.FAILED) else download
        }

        override fun observeStorageUsage(): Flow<StorageUsage> =
            flow {
                val cacheBytes = storageMeter.cacheBytes()
                emitAll(
                    combine(trackDownloadDao.observeAll(), filesDeleted) { rows, _ ->
                        StorageUsage(
                            downloadsBytes = rows.sumOf { it.bytesDownloaded },
                            cacheBytes = cacheBytes,
                            deviceFreeBytes = storageMeter.deviceFreeBytes(),
                        )
                    },
                )
            }.distinctUntilChanged()
                .flowOn(ioDispatcher)

        override suspend fun enqueueTracks(
            audiobookId: String,
            trackIndexes: List<Int>,
            wifiOnly: Boolean,
        ) {
            if (trackIndexes.isEmpty()) return
            val owner = sessionStore.dataOwner() ?: return
            withContext(ioDispatcher) {
                accountDataLock.withLock {
                    if (sessionStore.dataOwner() != owner) return@withLock
                    val rows = trackDownloadDao.getForBook(audiobookId)
                    val usable = rows.filter { isUsable(it) }.map { it.trackIndex }.toSet()
                    val fresh = trackIndexes.filter { it !in usable }
                    if (fresh.isEmpty()) return@withLock
                    // a download that can't play any more (gone, unreadable, or replaced on the server) starts over
                    rows
                        .filter { it.status == DownloadStatus.COMPLETED.name && it.trackIndex in fresh }
                        .forEach { trackDownloadDao.deleteTrack(it.audiobookId, it.trackIndex) }
                    trackDownloadDao.insertIgnore(
                        fresh.map { queuedRow(audiobookId, it, wifiOnly, now()) },
                    )
                    trackDownloadDao.requeueTracks(audiobookId, fresh, wifiOnly, now())
                    if (!wifiOnly && rows.any { it.wifiOnly && it.isActive }) {
                        trackDownloadDao.allowAnyNetwork(audiobookId, now())
                        val active = trackDownloadDao.getForBook(audiobookId).filter { it.isActive }
                        if (sessionStore.dataOwner() != owner) return@withLock
                        scheduler.resumeBook(audiobookId, active.map { it.trackIndex }, wifiOnly = false, owner)
                    } else {
                        if (sessionStore.dataOwner() != owner) return@withLock
                        scheduler.scheduleBook(audiobookId, fresh, wifiOnly, owner)
                    }
                    Timber.i(
                        "Downloads queued: tracks %s of %s%s",
                        fresh,
                        audiobookId,
                        if (wifiOnly) ", on Wi-Fi only" else "",
                    )
                }
            }
        }

        override suspend fun cancelBook(audiobookId: String) {
            withContext(ioDispatcher) {
                val unfinished =
                    trackDownloadDao
                        .getForBook(audiobookId)
                        .filter { it.status != DownloadStatus.COMPLETED.name }
                        .map { it.trackIndex }
                cancelUnfinished(audiobookId, unfinished)
                scheduler.cancelBook(audiobookId)
                Timber.i("Downloads cancelled: tracks %s of %s", unfinished, audiobookId)
            }
        }

        override suspend fun cancelTracks(
            audiobookId: String,
            trackIndexes: List<Int>,
        ) {
            if (trackIndexes.isEmpty()) return
            withContext(ioDispatcher) {
                cancelUnfinished(audiobookId, trackIndexes)
                Timber.i("Downloads cancelled: tracks %s of %s", trackIndexes, audiobookId)
            }
        }

        override suspend fun deleteBook(audiobookId: String) {
            applicationScope
                .async(ioDispatcher) {
                    deleteRowsFirst(
                        deleteRows = { trackDownloadDao.deleteBook(audiobookId) },
                        freeSpace = {
                            scheduler.cancelBook(audiobookId)
                            fileStore.deleteBookFiles(audiobookId)
                        },
                    )
                    filesDeleted.update { it + 1 }
                    Timber.i("Downloads deleted: %s", audiobookId)
                }.await()
        }

        override suspend fun deleteTrack(
            audiobookId: String,
            trackIndex: Int,
        ) {
            withContext(ioDispatcher) {
                val owner = sessionStore.dataOwner()
                fileStore.deleteTrackFiles(audiobookId, trackIndex)
                trackDownloadDao.deleteTrack(audiobookId, trackIndex)
                if (owner !=
                    null
                ) {
                    scheduleRecovery(
                        owner,
                        audiobookId,
                        trackDownloadDao.getForBook(audiobookId).filter { it.isActive },
                    )
                }
                Timber.i("Download deleted: track %d of %s", trackIndex, audiobookId)
            }
        }

        override suspend fun deleteAll() {
            applicationScope
                .async(ioDispatcher) {
                    deleteRowsFirst(
                        deleteRows = { trackDownloadDao.deleteAll() },
                        freeSpace = {
                            scheduler.cancelAll()
                            fileStore.deleteAll()
                        },
                    )
                    filesDeleted.update { it + 1 }
                    Timber.i("All downloads deleted")
                }.await()
        }

        override suspend fun localFileForTrack(
            audiobookId: String,
            trackIndex: Int,
        ): String? =
            withContext(ioDispatcher) {
                val row = trackDownloadDao.getTrack(audiobookId, trackIndex) ?: return@withContext null
                row.localPath?.takeIf { isUsable(row) }
            }

        override suspend fun reconcileStorage() {
            withContext(ioDispatcher) {
                val requeued = trackDownloadDao.requeueStaleDownloading(now() - STALE_DOWNLOADING_MILLIS, now())
                val rows = trackDownloadDao.getAll()
                // downloads that can't play any more stop showing as downloaded, so they can download again
                val unusable = rows.filter { it.status == DownloadStatus.COMPLETED.name && !isUsable(it) }
                unusable.forEach { trackDownloadDao.deleteTrack(it.audiobookId, it.trackIndex) }
                if (requeued > 0 || unusable.isNotEmpty()) {
                    Timber.i(
                        "Storage check: %d interrupted downloads queued again, %d that can't play dropped%s",
                        requeued,
                        unusable.size,
                        unusable
                            .map { it.audiobookId }
                            .distinct()
                            .takeIf { it.isNotEmpty() }
                            ?.joinToString(prefix = ", of ")
                            .orEmpty(),
                    )
                }
                val referenced =
                    buildSet {
                        rows.forEach { row ->
                            row.localPath?.let { add(it) }
                            add(fileStore.tempFile(row.audiobookId, row.trackIndex).absolutePath)
                        }
                    }
                fileStore.deleteOrphanedFiles(referenced, now() - ORPHAN_AGE_MILLIS)
            }
        }

        override suspend fun pauseDownloads() {
            // A cancelled batch puts its unfinished tracks back in the queue; queued ones stay there.
            scheduler.cancelAll()
        }

        override suspend fun resumeDownloads() {
            withContext(ioDispatcher) {
                val owner = sessionStore.dataOwner() ?: return@withContext
                trackDownloadDao.getAll().filter { it.isActive }.groupBy { it.audiobookId }.forEach { (book, tracks) ->
                    scheduleRecovery(owner, book, tracks)
                }
            }
        }

        suspend fun resumeDownloads(
            audiobookId: String,
            trackIndexes: List<Int>,
            accountKey: String,
        ) {
            withContext(ioDispatcher) {
                if (sessionStore.dataOwner() != accountKey) return@withContext
                val denied = trackIndexes.toSet()
                scheduleRecovery(
                    accountKey,
                    audiobookId,
                    trackDownloadDao.getForBook(audiobookId).filter {
                        it.isActive &&
                            it.trackIndex in denied
                    },
                )
            }
        }

        suspend fun followLocalNetworkDownloads(
            access: LocalNetworkAccess,
            offline: Flow<Boolean>,
        ) {
            val signIn = sessionStore.session.map { it?.signInKey }.distinctUntilChanged()
            var previousSignIn: String? = null
            var wasGranted = false
            var wasOffline = true
            combine(signIn, access.granted, offline) { key, granted, isOffline -> Triple(key, granted, isOffline) }
                .collect { (key, granted, isOffline) ->
                    val shouldResume =
                        key != null && !isOffline &&
                            (key != previousSignIn || wasOffline || (granted && !wasGranted))
                    previousSignIn = key
                    wasGranted = granted
                    wasOffline = isOffline
                    if (shouldResume) resumeDownloads()
                }
        }

        private suspend fun deleteRowsFirst(
            deleteRows: suspend () -> Unit,
            freeSpace: suspend () -> Unit,
        ) {
            try {
                deleteRows()
            } catch (full: SQLiteFullException) {
                Timber.w(full, "The database is full: deleting the files first")
                freeSpace()
                deleteRows()
                return
            }
            freeSpace()
        }

        private suspend fun cancelUnfinished(
            audiobookId: String,
            trackIndexes: List<Int>,
        ) {
            trackIndexes.forEach { trackIndex ->
                if (trackDownloadDao.deleteUnfinishedTrack(audiobookId, trackIndex) > 0) {
                    fileStore.deleteTrackFiles(audiobookId, trackIndex)
                }
            }
        }

        private suspend fun scheduleRecovery(
            accountKey: String,
            audiobookId: String,
            tracks: List<TrackDownloadEntity>,
        ) {
            tracks.groupBy { it.wifiOnly }.forEach { (wifiOnly, batch) ->
                accountDataLock.withLock {
                    if (sessionStore.dataOwner() == accountKey) {
                        scheduler.resumeBook(audiobookId, batch.map { it.trackIndex }, wifiOnly, accountKey)
                    }
                }
            }
        }

        override suspend fun usableTrackIndexes(audiobookId: String): Set<Int> =
            withContext(ioDispatcher) {
                trackDownloadDao
                    .getForBook(audiobookId)
                    .filter { isUsable(it) }
                    .map { it.trackIndex }
                    .toSet()
            }

        /** The one rule for a download that plays: finished, still there and readable, and the server's version. */
        private suspend fun isUsable(row: TrackDownloadEntity): Boolean =
            row.isUsable(audiobookDetailDao.getTrackRemoteUrl(row.audiobookId, row.trackIndex))

        private fun TrackDownloadEntity.isUsable(catalogRemoteUrl: String?): Boolean =
            status == DownloadStatus.COMPLETED.name && catalogRemoteUrl != null &&
                isPlayableDownload(localPath) && !isStaleIdentity(catalogRemoteUrl)

        /** Downloaded from a file the server has since replaced (its ino in the track's URL changed). */
        private fun TrackDownloadEntity.isStaleIdentity(catalogRemoteUrl: String): Boolean {
            val stored = trackIno ?: return false
            val catalogIno = inoFromUrl(catalogRemoteUrl) ?: return false
            return stored != catalogIno
        }

        private val TrackDownloadEntity.isActive: Boolean
            get() = status == DownloadStatus.QUEUED.name || status == DownloadStatus.DOWNLOADING.name

        private fun List<TrackDownload>.toSummaryOrNull(audiobookId: String): BookDownloadSummary? {
            if (isEmpty()) return null
            val statuses = map { it.status }
            return BookDownloadSummary(
                audiobookId = audiobookId,
                totalTracks = size,
                completedTracks = statuses.count { it == DownloadStatus.COMPLETED },
                activeTracks = statuses.count { it == DownloadStatus.QUEUED || it == DownloadStatus.DOWNLOADING },
                failedTracks = statuses.count { it == DownloadStatus.FAILED },
                bytesDownloaded = sumOf { it.bytesDownloaded },
                totalBytes = takeIf { all -> all.all { it.totalBytes != null } }?.sumOf { it.totalBytes!! },
                status = BookDownloadSummary.aggregateStatus(statuses),
            )
        }

        private fun now(): Long = System.currentTimeMillis()

        private companion object {
            const val ORPHAN_AGE_MILLIS = 3_600_000L
            const val STALE_DOWNLOADING_MILLIS = 600_000L
        }
    }
