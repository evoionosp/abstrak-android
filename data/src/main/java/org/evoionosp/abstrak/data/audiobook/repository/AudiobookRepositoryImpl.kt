package org.evoionosp.abstrak.data.audiobook.repository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.dao.BookProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.AudiobookEntity
import org.evoionosp.abstrak.data.audiobook.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity.Status
import org.evoionosp.abstrak.data.library.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.mapper.toChapterEntities
import org.evoionosp.abstrak.data.library.remote.mapper.toDetailEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toTrackEntities
import org.evoionosp.abstrak.data.network.HTTP_NOT_FOUND
import org.evoionosp.abstrak.data.network.ServerRequests
import org.evoionosp.abstrak.data.network.bearer
import org.evoionosp.abstrak.data.network.catalogErrorFor
import org.evoionosp.abstrak.data.network.joinOrTry
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.time.WallClock
import timber.log.Timber

@Singleton
class AudiobookRepositoryImpl
    @Inject
    constructor(
        private val database: AbstrakDatabase,
        private val audiobookDao: AudiobookDao,
        private val audiobookDetailDao: AudiobookDetailDao,
        private val bookProgressDao: BookProgressDao,
        private val syncStateDao: LibrarySyncStateDao,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
        private val sessionOwnership: SessionOwnership,
        private val clock: WallClock,
        private val serverReachability: ServerReachability,
    ) : AudiobookRepository {
        private val requests = ServerRequests(connectivityObserver, ioDispatcher)

        /** A caller asking for a book's details while they're on their way joins that request. */
        private val details = SingleFlight<Pair<String, String>, DomainResult<Unit>>()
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
        ): DomainResult<Unit> =
            requests.run("Refreshing the details of $audiobookId", ::detailErrorFor) {
                val item =
                    serviceFactory.create(baseUrl).item(
                        authorization = bearer(accessToken),
                        itemId = audiobookId,
                    )
                val summary = item.toEntity(baseUrl = baseUrl, fallbackLibraryId = libraryId)
                val detail =
                    item.toDetailEntity(
                        baseUrl = baseUrl,
                        fallbackLibraryId = libraryId,
                        refreshedAtMillis = clock.nowMillis(),
                    )
                // not a book the app can show
                if (summary == null || detail == null) return@run DomainResult.Failure(CatalogError.NOT_FOUND)
                val chapters = item.toChapterEntities(audiobookId = detail.audiobookId)
                val tracks = item.toTrackEntities(baseUrl = baseUrl, audiobookId = detail.audiobookId)
                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                    audiobookDao.upsertAudiobooks(listOf(summary))
                    audiobookDetailDao.upsertDetail(detail)
                    audiobookDetailDao.deleteChapters(detail.audiobookId)
                    audiobookDetailDao.deleteTracks(detail.audiobookId)
                    audiobookDetailDao.upsertChapters(chapters)
                    audiobookDetailDao.upsertTracks(tracks)
                }
                DomainResult.Success(Unit)
            }

        private fun detailErrorFor(status: Int): CatalogError =
            if (status == HTTP_NOT_FOUND) CatalogError.NOT_FOUND else catalogErrorFor(status)

        override suspend fun refreshAudiobooks(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
        ): DomainResult<Unit> =
            withContext(ioDispatcher) {
                val syncOrder = librarySyncOrder.incrementAndGet()
                val startedAtNanos = System.nanoTime()
                val result =
                    requests.run(
                        what = "Refreshing the books of library $libraryId",
                        // every failed sync leaves a breadcrumb, expected ones too, but for one the device was offline for
                        onFailure = { error, cause ->
                            Timber.i(
                                "Catalog sync of library %s failed: %s (%s) after %d ms",
                                libraryId,
                                error,
                                cause,
                                elapsedMillis(startedAtNanos),
                            )
                        },
                    ) { syncLibrary(baseUrl, accessToken, libraryId, syncOrder, startedAtNanos) }
                if (result is DomainResult.Failure) markSyncFailure(libraryId, result.error, accessToken, syncOrder)
                result
            }

        private suspend fun syncLibrary(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
            syncOrder: Long,
            startedAtNanos: Long,
        ): DomainResult<Unit> {
            database.withTransactionIfOwned(sessionOwnership, accessToken) {
                if (isOlderLibrarySync(libraryId, syncOrder)) return@withTransactionIfOwned
                keepSyncState(libraryId, Status.SYNCING, currentLastSyncedAt(libraryId))
            }
            Timber.i("Catalog sync of library %s started", libraryId)
            val items =
                serviceFactory
                    .create(baseUrl)
                    .libraryItems(authorization = bearer(accessToken), libraryId = libraryId)
                    .results
                    .orEmpty()
            val audiobooks = items.mapNotNull { it.toEntity(baseUrl = baseUrl, fallbackLibraryId = libraryId) }
            database.withTransactionIfOwned(sessionOwnership, accessToken) {
                // A failed attempt has no snapshot to supersede this one.
                if (syncOrder < (savedLibrarySnapshots[libraryId] ?: 0L)) return@withTransactionIfOwned
                audiobookDao.deleteByLibraryId(libraryId)
                audiobookDao.upsertAudiobooks(audiobooks)
                keepSyncState(libraryId, Status.SUCCESS, clock.nowMillis())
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
            return DomainResult.Success(Unit)
        }

        private suspend fun markSyncFailure(
            libraryId: String,
            error: CatalogError,
            accessToken: String,
            syncOrder: Long,
        ) {
            try {
                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                    if (isOlderLibrarySync(libraryId, syncOrder)) return@withTransactionIfOwned
                    val hasCachedItems = audiobookDao.countByLibraryId(libraryId) > 0
                    keepSyncState(
                        libraryId,
                        if (hasCachedItems) Status.STALE else Status.FAILED,
                        currentLastSyncedAt(libraryId),
                        error,
                    )
                    settledLibrarySyncs[libraryId] = syncOrder
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                // as on a full disk, which failed the sync itself
                Timber.w(exception, "Keeping how the sync of library %s ended failed", libraryId)
            }
        }

        private suspend fun keepSyncState(
            libraryId: String,
            status: Status,
            lastSyncedAtMillis: Long?,
            error: CatalogError? = null,
        ) = syncStateDao.upsert(LibrarySyncStateEntity(libraryId, status.name, lastSyncedAtMillis, error?.name))

        private fun isOlderLibrarySync(
            libraryId: String,
            syncOrder: Long,
        ): Boolean = syncOrder < (settledLibrarySyncs[libraryId] ?: 0L)

        private suspend fun currentLastSyncedAt(libraryId: String): Long? =
            syncStateDao.getSyncState(libraryId)?.lastSyncedAtMillis
    }

private fun elapsedMillis(startedAtNanos: Long): Long = (System.nanoTime() - startedAtNanos) / 1_000_000
