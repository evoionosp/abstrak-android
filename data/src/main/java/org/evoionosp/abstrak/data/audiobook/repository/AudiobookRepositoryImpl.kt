package org.evoionosp.abstrak.data.audiobook.repository
import androidx.room.withTransaction
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.dao.PendingProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.entity.BookProgressEntity
import org.evoionosp.abstrak.data.audiobook.local.mapper.toDomain
import org.evoionosp.abstrak.data.audiobook.local.mapper.toEntity
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.dto.UpdateProgressRequestDto
import org.evoionosp.abstrak.data.library.remote.mapper.toBookProgressEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toChapterEntities
import org.evoionosp.abstrak.data.library.remote.mapper.toDetailEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toPlaybackProgress
import org.evoionosp.abstrak.data.library.remote.mapper.toTrackEntities
import org.evoionosp.abstrak.data.network.joinOrTry
import org.evoionosp.abstrak.data.network.toCatalogError
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import retrofit2.HttpException
import timber.log.Timber

@Singleton
class AudiobookRepositoryImpl
    @Inject
    constructor(
        private val database: AbstrakDatabase,
        private val audiobookDao: AudiobookDao,
        private val audiobookDetailDao: AudiobookDetailDao,
        private val bookProgressDao: BookProgressDao,
        private val pendingProgressDao: PendingProgressDao,
        private val syncStateDao: LibrarySyncStateDao,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
        private val sessionOwnership: SessionOwnership,
        private val clock: WallClock,
        private val serverReachability: ServerReachability,
    ) : AudiobookRepository {
        // one request at a time for each: a caller asking while one is on its way joins it
        private val details = SingleFlight<Pair<String, String>, DomainResult<Unit>>()
        private val progressOfEveryBook = SingleFlight<Pair<String, String>, DomainResult<Unit>>()
        private val progressOfBook = SingleFlight<Pair<String, String>, DomainResult<PlaybackProgress?>>()
        private val progressReads = AtomicLong()
        private val progressRecordLock = Mutex()

        private val progressReadFences = ProgressReadFences()

        /** When the server last took a save of each book: a read of its records sent before can't drop the book's. */
        private val sentAtMillis = ConcurrentHashMap<String, Long>()

        private val librarySyncOrder = AtomicLong()
        private val settledLibrarySyncs = ConcurrentHashMap<String, Long>()
        private val savedLibrarySnapshots = ConcurrentHashMap<String, Long>()

        /** Where each book in progress is, as the catalog's cards show it. */
        private val places: Flow<Map<String, Double>> =
            bookProgressDao.observePlaces().map { places ->
                places.associate { it.audiobookId to it.currentTimeSeconds }
            }

        override fun observeAudiobooks(libraryId: String): Flow<List<Audiobook>> =
            audiobookDao.observeAudiobooks(libraryId).withPlaces()

        override fun observeAllAudiobooks(): Flow<List<Audiobook>> = audiobookDao.observeAllAudiobooks().withPlaces()

        override fun observeAudiobook(
            libraryId: String,
            audiobookId: String,
        ): Flow<Audiobook?> =
            combine(
                audiobookDao.observeAudiobook(libraryId = libraryId, audiobookId = audiobookId),
                bookProgressDao.observe(audiobookId),
            ) { entity, record ->
                entity?.toDomain()?.copy(progressSeconds = record?.toDomain()?.resumeSeconds)
            }.distinctUntilChanged()

        private fun Flow<List<AudiobookEntity>>.withPlaces(): Flow<List<Audiobook>> =
            combine(map { entities -> entities.map { it.toDomain() } }, places) { books, placed ->
                if (placed.isEmpty()) {
                    books
                } else {
                    books.map { book -> placed[book.id]?.let { book.copy(progressSeconds = it) } ?: book }
                }
            }.distinctUntilChanged()

        override fun observeAudiobookDetail(
            libraryId: String,
            audiobookId: String,
        ): Flow<AudiobookDetail?> =
            combine(
                audiobookDetailDao.observeDetail(libraryId, audiobookId),
                audiobookDetailDao.observeChapters(audiobookId),
                audiobookDetailDao.observeTracks(audiobookId),
            ) { detail, chapters, tracks ->
                detail?.toDomain(
                    chapters = chapters,
                    tracks = tracks,
                )
            }

        override fun observeContinueListening(libraryId: String): Flow<List<Audiobook>> =
            bookProgressDao.observeContinueListening(libraryId, CONTINUE_LISTENING_LIMIT).map { shelf ->
                shelf.map { it.audiobook.toDomain().copy(progressSeconds = it.currentTimeSeconds) }
            }

        override fun observeProgress(audiobookId: String): Flow<PlaybackProgress?> =
            bookProgressDao.observe(audiobookId).map { it?.toDomain() }.distinctUntilChanged()

        override fun observeStartedBooks(): Flow<Set<String>> =
            bookProgressDao.observeStarted().map { it.toSet() }.distinctUntilChanged()

        override fun observeFinishedBooks(): Flow<Set<String>> =
            bookProgressDao.observeFinished().map { it.toSet() }.distinctUntilChanged()

        override fun observeLibrarySyncStatus(libraryId: String): Flow<SyncStatus> =
            syncStateDao.observeSyncState(libraryId).map {
                it.toDomain()
            }

        override suspend fun refreshAudiobookDetail(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            audiobookId: String,
        ): DomainResult<Unit> =
            details.joinOrTry(serverReachability, audiobookId to accessToken) {
                readAudiobookDetail(baseUrl, accessToken, libraryId, audiobookId)
            }

        private suspend fun readAudiobookDetail(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            audiobookId: String,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                try {
                    val item =
                        serviceFactory.create(baseUrl).item(
                            authorization = "Bearer $accessToken",
                            itemId = audiobookId,
                        )
                    if (item.id.isNullOrBlank()) {
                        DomainResult.Failure(CatalogError.NOT_FOUND)
                    } else {
                        val now = System.currentTimeMillis()
                        val summary =
                            item.toEntity(
                                baseUrl = baseUrl,
                                fallbackLibraryId = libraryId,
                            )
                        val detail =
                            item.toDetailEntity(
                                baseUrl = baseUrl,
                                fallbackLibraryId = libraryId,
                                refreshedAtMillis = now,
                            )
                        if (summary == null || detail == null) {
                            return@withContext DomainResult.Failure(CatalogError.NOT_FOUND)
                        }
                        val chapters = item.toChapterEntities(audiobookId = detail.audiobookId)
                        val tracks =
                            item.toTrackEntities(
                                baseUrl = baseUrl,
                                audiobookId = detail.audiobookId,
                            )
                        database.withTransactionIfOwned(sessionOwnership, accessToken) {
                            audiobookDao.upsertAudiobooks(listOf(summary))
                            audiobookDetailDao.upsertDetail(detail)
                            audiobookDetailDao.deleteChapters(detail.audiobookId)
                            audiobookDetailDao.deleteTracks(detail.audiobookId)
                            if (chapters.isNotEmpty()) {
                                audiobookDetailDao.upsertChapters(chapters)
                            }
                            if (tracks.isNotEmpty()) {
                                audiobookDetailDao.upsertTracks(tracks)
                            }
                        }
                        DomainResult.Success(Unit)
                    }
                } catch (exception: HttpException) {
                    val error =
                        when (exception.code()) {
                            401, 403 -> CatalogError.AUTH
                            404 -> CatalogError.NOT_FOUND
                            else -> CatalogError.UNKNOWN
                        }
                    if (error == CatalogError.UNKNOWN) {
                        Timber.w("Refreshing the details of %s failed with HTTP %d", audiobookId, exception.code())
                    } else {
                        Timber.d("Refreshing the details of %s failed with HTTP %d", audiobookId, exception.code())
                    }
                    DomainResult.Failure(error)
                } catch (exception: IllegalArgumentException) {
                    Timber.e(
                        exception,
                        "Refreshing the details of %s failed",
                        audiobookId,
                    )
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    Timber.d(
                        "Refreshing the details of %s failed: no connection (%s)",
                        audiobookId,
                        exception.causeClasses(),
                    )
                    DomainResult.Failure(exception.toCatalogError())
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Refreshing the details of %s failed", audiobookId)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        override suspend fun refreshAudiobooks(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                val syncOrder = librarySyncOrder.incrementAndGet()
                if (!connectivityObserver.isConnected()) {
                    markSyncFailure(libraryId, CatalogError.CONNECTIVITY_UNAVAILABLE, accessToken, syncOrder)
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                    if (isOlderLibrarySync(libraryId, syncOrder)) return@withTransactionIfOwned
                    syncStateDao.upsert(
                        LibrarySyncStateEntity(
                            libraryId = libraryId,
                            status = "SYNCING",
                            lastSyncedAtMillis = currentLastSyncedAt(libraryId),
                            error = null,
                        ),
                    )
                }
                val startedAtNanos = System.nanoTime()
                try {
                    Timber.i("Catalog sync of library %s started", libraryId)
                    val response =
                        serviceFactory.create(baseUrl).libraryItems(
                            authorization = "Bearer $accessToken",
                            libraryId = libraryId,
                        )
                    val items = response.results.orEmpty()
                    val audiobooks =
                        items.mapNotNull { item ->
                            item.toEntity(
                                baseUrl = baseUrl,
                                fallbackLibraryId = libraryId,
                            )
                        }
                    database.withTransactionIfOwned(sessionOwnership, accessToken) {
                        // A failed attempt has no snapshot to supersede this one.
                        if (syncOrder < (savedLibrarySnapshots[libraryId] ?: 0L)) return@withTransactionIfOwned
                        audiobookDao.deleteByLibraryId(libraryId)
                        if (audiobooks.isNotEmpty()) {
                            audiobookDao.upsertAudiobooks(audiobooks)
                        }
                        syncStateDao.upsert(
                            LibrarySyncStateEntity(
                                libraryId = libraryId,
                                status = "SUCCESS",
                                lastSyncedAtMillis = System.currentTimeMillis(),
                                error = null,
                            ),
                        )
                        savedLibrarySnapshots[libraryId] = syncOrder
                        if (!isOlderLibrarySync(libraryId, syncOrder)) settledLibrarySyncs[libraryId] = syncOrder
                    }
                    Timber.i(
                        "Catalog sync of library %s finished: %d books of %d items in %d ms",
                        libraryId,
                        audiobooks.size,
                        items.size,
                        elapsedMillis(startedAtNanos),
                    )
                    DomainResult.Success(Unit)
                } catch (exception: HttpException) {
                    val error =
                        if (exception.code() == 401 || exception.code() == 403) {
                            CatalogError.AUTH
                        } else {
                            CatalogError.UNKNOWN
                        }
                    if (error == CatalogError.UNKNOWN) {
                        Timber.w("Refreshing the books of library %s failed with HTTP %d", libraryId, exception.code())
                    } else {
                        Timber.d("Refreshing the books of library %s failed with HTTP %d", libraryId, exception.code())
                    }
                    catalogSyncFailed(libraryId, error, "HTTP ${exception.code()}", startedAtNanos)
                    markSyncFailure(libraryId, error, accessToken, syncOrder)
                    DomainResult.Failure(error)
                } catch (exception: IllegalArgumentException) {
                    Timber.e(
                        exception,
                        "Refreshing the books of library %s failed",
                        libraryId,
                    )
                    catalogSyncFailed(libraryId, CatalogError.UNKNOWN, exception.causeClasses(), startedAtNanos)
                    markSyncFailure(libraryId, CatalogError.UNKNOWN, accessToken, syncOrder)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    Timber.d(
                        "Refreshing the books of library %s failed: no connection (%s)",
                        libraryId,
                        exception.causeClasses(),
                    )
                    val error = exception.toCatalogError()
                    catalogSyncFailed(libraryId, error, exception.causeClasses(), startedAtNanos)
                    markSyncFailure(libraryId, error, accessToken, syncOrder)
                    DomainResult.Failure(error)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Refreshing the books of library %s failed", libraryId)
                    catalogSyncFailed(libraryId, CatalogError.UNKNOWN, exception.causeClasses(), startedAtNanos)
                    markSyncFailure(libraryId, CatalogError.UNKNOWN, accessToken, syncOrder)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        /** Every failed sync leaves a breadcrumb, expected ones too: syncs start only online, so offline adds none. */
        private fun catalogSyncFailed(
            libraryId: String,
            error: CatalogError,
            cause: String,
            startedAtNanos: Long,
        ) {
            Timber.i(
                "Catalog sync of library %s failed: %s (%s) after %d ms",
                libraryId,
                error,
                cause,
                elapsedMillis(startedAtNanos),
            )
        }

        override suspend fun refreshProgress(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> =
            progressOfEveryBook.joinOrTry(serverReachability, baseUrl to accessToken) {
                readProgress(baseUrl, accessToken)
            }

        private suspend fun readProgress(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                // a save the device makes from here on is newer than anything the answer can hold
                val askedAtMillis = clock.nowMillis()
                val readOrder = startProgressRead()
                try {
                    val records =
                        serviceFactory
                            .create(baseUrl)
                            .meProgress(authorization = "Bearer $accessToken")
                            .mediaProgress
                            .orEmpty()
                            .mapNotNull { it.toBookProgressEntity() }
                    val kept =
                        committingProgressRecord {
                            val committed =
                                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                                    keepServerRecords(records, askedAtMillis, readOrder)
                                }
                            if (committed != null) {
                                progressReadFences.bulkAbsence(committed.present, readOrder)
                            }
                            committed
                        }
                    if (kept != null) {
                        Timber.i(
                            "Progress read from the server: %d books, %d newer than the device's, %d gone from the server",
                            records.size,
                            kept.taken,
                            kept.dropped,
                        )
                    }
                    DomainResult.Success(Unit)
                } catch (exception: HttpException) {
                    val error =
                        if (exception.code() == 401 || exception.code() == 403) {
                            CatalogError.AUTH
                        } else {
                            CatalogError.UNKNOWN
                        }
                    if (error == CatalogError.UNKNOWN) {
                        Timber.w("Reading the progress of every book failed with HTTP %d", exception.code())
                    } else {
                        Timber.d("Reading the progress of every book failed with HTTP %d", exception.code())
                    }
                    DomainResult.Failure(error)
                } catch (exception: IllegalArgumentException) {
                    Timber.e(exception, "Reading the progress of every book failed")
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    Timber.d("Reading the progress of every book failed: no connection (%s)", exception.causeClasses())
                    DomainResult.Failure(exception.toCatalogError())
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Reading the progress of every book failed")
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } finally {
                    finishProgressRead(readOrder)
                }
            }
        }

        private class KeptRecords(
            val taken: Int,
            val dropped: Int,
            val present: Set<String>,
        )

        /**
         * Takes the server's record of each book where it's newer than the device's (a tie is the server's), and drops
         * the device's record of a book the server has none of, unless the answer can't know of it ([outlives]).
         */
        private suspend fun keepServerRecords(
            server: List<BookProgressEntity>,
            askedAtMillis: Long,
            readOrder: Long,
        ): KeptRecords {
            val newest =
                server.groupBy { it.audiobookId }.mapValues { (_, records) ->
                    records.maxBy { it.lastUpdateMillis }
                }
            val onDevice = bookProgressDao.getAll().associateBy { it.audiobookId }
            val eligible = newest.filterKeys { !absentAfter(it, readOrder) }
            val taken = eligible.values.filter { takesOver(onDevice[it.audiobookId], it) }
            val queued = pendingProgressDao.getAll().mapTo(HashSet()) { it.audiobookId }
            val dropped =
                onDevice.values
                    .filter {
                        !absentAfter(it.audiobookId, readOrder) &&
                            it.audiobookId !in newest && !it.outlives(askedAtMillis, it.audiobookId in queued)
                    }.map { it.audiobookId }
            if (taken.isNotEmpty()) bookProgressDao.upsertAll(taken)
            dropped.chunked(DELETE_BATCH).forEach { bookProgressDao.deleteAll(it) }
            return KeptRecords(taken.size, dropped.size, newest.keys)
        }

        /** A committed record and its ordering marker stay together, even if the caller stops waiting. */
        private suspend fun <T> committingProgressRecord(block: suspend () -> T): T =
            progressRecordLock.withLock { withContext(NonCancellable) { block() } }

        private suspend fun startProgressRead(): Long =
            progressRecordLock.withLock {
                progressReads.incrementAndGet().also { progressReadFences.started(it) }
            }

        private suspend fun finishProgressRead(readOrder: Long) {
            withContext(NonCancellable) {
                progressRecordLock.withLock { progressReadFences.finished(readOrder) }
            }
        }

        private fun absentAfter(
            audiobookId: String,
            readOrder: Long,
        ): Boolean = progressReadFences.rejects(audiobookId, readOrder)

        /**
         * Whether the device's record stays though an answer to a request sent at [askedAtMillis] has none: a save of the
         * book is queued, the server took one after that, or the record is newer than the request.
         */
        private fun BookProgressEntity.outlives(
            askedAtMillis: Long,
            isQueued: Boolean,
        ): Boolean =
            isQueued || (sentAtMillis[audiobookId] ?: Long.MIN_VALUE) >= askedAtMillis ||
                lastUpdateMillis >= askedAtMillis

        /** As [keepServerRecords] does for every book, with the server's [record] of one, or the server having none. */
        private suspend fun keepServerRecord(
            accessToken: String,
            audiobookId: String,
            record: BookProgressEntity?,
            askedAtMillis: Long,
            readOrder: Long,
        ): DomainResult<Unit> =
            try {
                committingProgressRecord {
                    val committed =
                        database.withTransactionIfOwned(sessionOwnership, accessToken) {
                            if (absentAfter(audiobookId, readOrder)) {
                                return@withTransactionIfOwned DomainResult.Failure(CatalogError.SUPERSEDED)
                            }
                            val onDevice = bookProgressDao.get(audiobookId)
                            val queued = pendingProgressDao.get(audiobookId)
                            // The queued save itself still needs sending; a record newer than it supersedes this reply.
                            if (record != null && onDevice != null &&
                                onDevice.lastUpdateMillis > record.lastUpdateMillis &&
                                (queued == null || onDevice.lastUpdateMillis > queued.savedAtMillis)
                            ) {
                                return@withTransactionIfOwned DomainResult.Failure(CatalogError.SUPERSEDED)
                            }
                            val removed =
                                record == null && onDevice != null &&
                                    !onDevice.outlives(askedAtMillis, queued != null)
                            if (record != null) {
                                if (takesOver(onDevice, record)) bookProgressDao.upsert(record)
                            } else if (removed) {
                                bookProgressDao.delete(audiobookId)
                            }
                            DomainResult.Success(Unit)
                        }
                    when (committed) {
                        is DomainResult.Success -> {
                            if (record == null) progressReadFences.absent(audiobookId, readOrder)
                            DomainResult.Success(Unit)
                        }

                        is DomainResult.Failure -> {
                            committed
                        }

                        null -> {
                            DomainResult.Failure(CatalogError.SUPERSEDED)
                        }
                    }
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                Timber.w(exception, "Keeping the server's progress of %s failed", audiobookId)
                DomainResult.Failure(CatalogError.UNKNOWN)
            }

        /** The server's [record] replaces the device's, unless the device's is the same or newer (ProgressMerge). */
        private fun takesOver(
            onDevice: BookProgressEntity?,
            record: BookProgressEntity,
        ): Boolean =
            onDevice == null ||
                (onDevice != record && !ProgressMerge.isDeviceNewer(onDevice.toDomain(), record.toDomain()))

        override suspend fun fetchProgress(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
        ): DomainResult<PlaybackProgress?> =
            progressOfBook.joinOrTry(serverReachability, audiobookId to accessToken) {
                readProgress(baseUrl, accessToken, audiobookId)
            }

        private suspend fun readProgress(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
        ): DomainResult<PlaybackProgress?> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                val askedAtMillis = clock.nowMillis()
                val readOrder = startProgressRead()
                try {
                    val dto =
                        serviceFactory.create(baseUrl).mediaProgress(
                            authorization = "Bearer $accessToken",
                            itemId = audiobookId,
                        )
                    val progress = dto.toPlaybackProgress()
                    val kept =
                        keepServerRecord(
                            accessToken,
                            audiobookId,
                            progress
                                .toEntity(audiobookId, dto.progress)
                                .copy(hiddenFromContinueListening = dto.hideFromContinueListening == true),
                            askedAtMillis,
                            readOrder,
                        )
                    if (kept is DomainResult.Failure) kept else DomainResult.Success(progress)
                } catch (exception: HttpException) {
                    when (exception.code()) {
                        // no progress to read: none yet, the book is gone, or it's no longer the user's
                        403, 404 -> {
                            Timber.d("No progress for %s on the server (HTTP %d)", audiobookId, exception.code())
                            val kept =
                                keepServerRecord(accessToken, audiobookId, record = null, askedAtMillis, readOrder)
                            if (kept is DomainResult.Failure) kept else DomainResult.Success(null)
                        }

                        401 -> {
                            Timber.d("Reading the progress of %s failed with HTTP 401", audiobookId)
                            DomainResult.Failure(CatalogError.AUTH)
                        }

                        else -> {
                            Timber.w("Reading the progress of %s failed with HTTP %d", audiobookId, exception.code())
                            DomainResult.Failure(CatalogError.UNKNOWN)
                        }
                    }
                } catch (exception: IllegalArgumentException) {
                    Timber.e(exception, "Reading the progress of %s failed", audiobookId)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    Timber.d(
                        "Reading the progress of %s failed: no connection (%s)",
                        audiobookId,
                        exception.causeClasses(),
                    )
                    DomainResult.Failure(exception.toCatalogError())
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Reading the progress of %s failed", audiobookId)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } finally {
                    finishProgressRead(readOrder)
                }
            }
        }

        override suspend fun recordProgress(
            audiobookId: String,
            progress: PlaybackProgress,
        ) {
            withContext(ioDispatcher) {
                try {
                    database.withTransaction {
                        val saved = progress.toEntity(audiobookId)
                        // hidden from Continue Listening until the place moves, as the server keeps it
                        val hidden =
                            bookProgressDao.get(audiobookId)?.let {
                                it.hiddenFromContinueListening && it.currentTimeSeconds == saved.currentTimeSeconds
                            } == true
                        bookProgressDao.upsert(saved.copy(hiddenFromContinueListening = hidden))
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.w(exception, "Recording the progress of %s failed", audiobookId)
                }
            }
        }

        override suspend fun dropProgress(audiobookId: String) {
            withContext(ioDispatcher) {
                try {
                    committingProgressRecord {
                        database.withTransaction { bookProgressDao.delete(audiobookId) }
                        progressReadFences.absent(audiobookId, progressReads.incrementAndGet())
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.w(exception, "Dropping the progress of %s failed", audiobookId)
                }
            }
        }

        override suspend fun saveProgress(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
            progress: PlaybackProgress,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                val duration = progress.durationSeconds?.takeIf { it > 0 }
                val ratio =
                    if (duration != null) {
                        (progress.currentTimeSeconds / duration).coerceIn(0.0, 1.0)
                    } else {
                        0.0
                    }
                try {
                    val response =
                        serviceFactory.create(baseUrl).updateMediaProgress(
                            authorization = "Bearer $accessToken",
                            itemId = audiobookId,
                            body =
                                UpdateProgressRequestDto(
                                    currentTime = progress.currentTimeSeconds,
                                    duration = duration,
                                    progress = ratio,
                                    isFinished = progress.isFinished,
                                    lastUpdate = progress.lastUpdateMillis.takeIf { it > 0L },
                                    finishedAt =
                                        (progress.finishedAtMillis ?: progress.lastUpdateMillis)
                                            .takeIf { progress.isFinished && it > 0L },
                                ),
                        )
                    if (response.isSuccessful) {
                        committingProgressRecord {
                            val owned = database.withTransactionIfOwned(sessionOwnership, accessToken) { true }
                            if (owned == true) {
                                sentAtMillis[audiobookId] = clock.nowMillis()
                            }
                        }
                        DomainResult.Success(Unit)
                    } else {
                        DomainResult.Failure(saveProgressFailure(audiobookId, response.code()))
                    }
                } catch (exception: HttpException) {
                    DomainResult.Failure(saveProgressFailure(audiobookId, exception.code()))
                } catch (exception: IllegalArgumentException) {
                    Timber.e(exception, "Saving the progress of %s failed", audiobookId)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    Timber.d(
                        "Saving the progress of %s failed: no connection (%s)",
                        audiobookId,
                        exception.causeClasses(),
                    )
                    DomainResult.Failure(exception.toCatalogError())
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Timber.e(exception, "Saving the progress of %s failed", audiobookId)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        /** A 403 means the user may no longer have the book: like a 404, no retry changes it, so it isn't AUTH. */
        private fun saveProgressFailure(
            audiobookId: String,
            code: Int,
        ): CatalogError {
            val error =
                when (code) {
                    401 -> CatalogError.AUTH
                    403, 404 -> CatalogError.NOT_FOUND
                    else -> CatalogError.UNKNOWN
                }
            if (error == CatalogError.UNKNOWN) {
                Timber.w("Saving the progress of %s failed with HTTP %d", audiobookId, code)
            } else {
                Timber.d("Saving the progress of %s failed with HTTP %d", audiobookId, code)
            }
            return error
        }

        private suspend fun markSyncFailure(
            libraryId: String,
            error: CatalogError,
            accessToken: String,
            syncOrder: Long,
        ) {
            database.withTransactionIfOwned(sessionOwnership, accessToken) {
                if (isOlderLibrarySync(libraryId, syncOrder)) return@withTransactionIfOwned
                val hasCachedItems = audiobookDao.countByLibraryId(libraryId) > 0
                syncStateDao.upsert(
                    LibrarySyncStateEntity(
                        libraryId = libraryId,
                        status = if (hasCachedItems) "STALE" else "FAILED",
                        lastSyncedAtMillis = currentLastSyncedAt(libraryId),
                        error = error.name,
                    ),
                )
                settledLibrarySyncs[libraryId] = syncOrder
            }
        }

        private fun isOlderLibrarySync(
            libraryId: String,
            syncOrder: Long,
        ): Boolean = syncOrder < (settledLibrarySyncs[libraryId] ?: 0L)

        private suspend fun currentLastSyncedAt(libraryId: String): Long? =
            syncStateDao.getSyncState(libraryId)?.lastSyncedAtMillis
    }

private fun elapsedMillis(startedAtNanos: Long): Long = (System.nanoTime() - startedAtNanos) / 1_000_000

/** As many books as the server's own list of books in progress gave Continue Listening. */
private const val CONTINUE_LISTENING_LIMIT = 50

/** Keeps a delete's ids well under the 999 values older Android versions bind a statement. */
private const val DELETE_BATCH = 500
