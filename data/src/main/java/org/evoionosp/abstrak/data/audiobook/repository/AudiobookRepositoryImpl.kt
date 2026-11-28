package org.evoionosp.abstrak.data.audiobook.repository
import android.util.Log
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDetailDao
import org.evoionosp.abstrak.data.audiobook.local.dao.ContinueListeningDao
import org.evoionosp.abstrak.data.audiobook.local.dao.PendingProgressDao
import org.evoionosp.abstrak.data.audiobook.local.entity.ContinueListeningEntity
import org.evoionosp.abstrak.data.audiobook.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.entity.LibrarySyncStateEntity
import org.evoionosp.abstrak.data.library.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryApiService
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.dto.UpdateProgressRequestDto
import org.evoionosp.abstrak.data.library.remote.mapper.toChapterEntities
import org.evoionosp.abstrak.data.library.remote.mapper.toContinueListeningEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toDetailEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toEntity
import org.evoionosp.abstrak.data.library.remote.mapper.toTrackEntities
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.session.SessionOwnership
import retrofit2.HttpException

@Singleton
class AudiobookRepositoryImpl
    @Inject
    constructor(
        private val database: AbstrakDatabase,
        private val audiobookDao: AudiobookDao,
        private val audiobookDetailDao: AudiobookDetailDao,
        private val continueListeningDao: ContinueListeningDao,
        private val pendingProgressDao: PendingProgressDao,
        private val syncStateDao: LibrarySyncStateDao,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
        private val sessionOwnership: SessionOwnership,
    ) : AudiobookRepository {
        companion object {
            private const val TAG = "AudiobookRefresh"
        }

        override fun observeAudiobooks(libraryId: String): Flow<List<Audiobook>> =
            audiobookDao.observeAudiobooks(libraryId).map { entities ->
                entities.map { it.toDomain() }
            }

        override fun observeAllAudiobooks(): Flow<List<Audiobook>> =
            audiobookDao.observeAllAudiobooks().map { entities ->
                entities.map { it.toDomain() }
            }

        override fun observeAudiobook(
            libraryId: String,
            audiobookId: String,
        ): Flow<Audiobook?> =
            audiobookDao
                .observeAudiobook(
                    libraryId = libraryId,
                    audiobookId = audiobookId,
                ).map { entity ->
                    entity?.toDomain()
                }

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
            continueListeningDao.observeContinueListening(libraryId).map { items ->
                items.map { it.audiobook.toDomain().copy(progressSeconds = it.currentTimeSeconds) }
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
                        // an answer for a session that has since ended has nothing left to update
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
                    DomainResult.Failure(error)
                } catch (exception: IllegalArgumentException) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    DomainResult.Failure(CatalogError.NETWORK)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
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
                if (!connectivityObserver.isConnected()) {
                    markSyncFailure(libraryId, CatalogError.CONNECTIVITY_UNAVAILABLE, accessToken)
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                // like every write for this refresh: none once its session no longer speaks for the
                // signed-in account, so a refresh begun before a sign-out leaves no row behind
                database.withTransactionIfOwned(sessionOwnership, accessToken) {
                    syncStateDao.upsert(
                        LibrarySyncStateEntity(
                            libraryId = libraryId,
                            status = "SYNCING",
                            lastSyncedAtMillis = currentLastSyncedAt(libraryId),
                            error = null,
                        ),
                    )
                }
                try {
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.d(
                            TAG,
                            "Refreshing audiobooks for libraryId=$libraryId baseUrl=$baseUrl tokenPresent=${accessToken.isNotBlank()} tokenLength=${accessToken.length}",
                        )
                    }
                    val response =
                        serviceFactory.create(baseUrl).libraryItems(
                            authorization = "Bearer $accessToken",
                            libraryId = libraryId,
                        )
                    val audiobooks =
                        response.results.orEmpty().mapNotNull { item ->
                            item.toEntity(
                                baseUrl = baseUrl,
                                fallbackLibraryId = libraryId,
                            )
                        }
                    database.withTransactionIfOwned(sessionOwnership, accessToken) {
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
                    }
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.d(
                            TAG,
                            "Audiobook refresh success libraryId=$libraryId itemCount=${audiobooks.size}",
                        )
                    }
                    DomainResult.Success(Unit)
                } catch (exception: HttpException) {
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.w(
                            TAG,
                            "Audiobook refresh failed with HTTP ${exception.code()} for GET /api/libraries/$libraryId/items at baseUrl=$baseUrl",
                            exception,
                        )
                    }
                    val error =
                        if (exception.code() == 401 || exception.code() == 403) {
                            CatalogError.AUTH
                        } else {
                            CatalogError.UNKNOWN
                        }
                    markSyncFailure(libraryId, error, accessToken)
                    DomainResult.Failure(error)
                } catch (exception: IllegalArgumentException) {
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.e(
                            TAG,
                            "Audiobook refresh invalid base URL for libraryId=$libraryId baseUrl=$baseUrl",
                            exception,
                        )
                    }
                    markSyncFailure(libraryId, CatalogError.UNKNOWN, accessToken)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.w(
                            TAG,
                            "Audiobook refresh network failure for libraryId=$libraryId baseUrl=$baseUrl",
                            exception,
                        )
                    }
                    markSyncFailure(libraryId, CatalogError.NETWORK, accessToken)
                    DomainResult.Failure(CatalogError.NETWORK)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.e(
                            TAG,
                            "Audiobook refresh unexpected failure for libraryId=$libraryId baseUrl=$baseUrl",
                            exception,
                        )
                    }
                    markSyncFailure(libraryId, CatalogError.UNKNOWN, accessToken)
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        override suspend fun refreshContinueListening(
            baseUrl: String,
            accessToken: String,
            libraryId: String,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                try {
                    val service = serviceFactory.create(baseUrl)
                    val response =
                        service.itemsInProgress(
                            authorization = "Bearer $accessToken",
                            limit = 50,
                        )
                    val entities =
                        response.results.orEmpty().filter { item ->
                            item.libraryId == libraryId
                        }
                    val audiobooks =
                        entities.mapNotNull { item ->
                            item.toEntity(
                                baseUrl = baseUrl,
                                fallbackLibraryId = libraryId,
                            )
                        }
                    val continueItems =
                        entities.mapNotNull { item ->
                            item.toContinueListeningEntity(fallbackLibraryId = libraryId)
                        }
                    val hydratedItems = hydrateCurrentTime(service, accessToken, continueItems)
                    database.withTransactionIfOwned(sessionOwnership, accessToken) {
                        if (audiobooks.isNotEmpty()) {
                            audiobookDao.upsertAudiobooks(audiobooks)
                        }
                        val shelf = mergeQueuedProgress(hydratedItems, pendingProgressDao.getForLibrary(libraryId))
                        continueListeningDao.deleteByLibraryId(libraryId)
                        if (shelf.isNotEmpty()) {
                            continueListeningDao.upsert(shelf)
                        }
                    }
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.d(
                            TAG,
                            "Continue Listening refresh success libraryId=$libraryId serverItemCount=${hydratedItems.size}",
                        )
                    }
                    DomainResult.Success(Unit)
                } catch (exception: HttpException) {
                    if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                        Log.w(
                            TAG,
                            "Continue Listening refresh failed with HTTP ${exception.code()} for GET /api/me/items-in-progress at baseUrl=$baseUrl",
                            exception,
                        )
                    }
                    val error =
                        if (exception.code() == 401 || exception.code() == 403) {
                            CatalogError.AUTH
                        } else if (exception.code() == 404) {
                            CatalogError.NOT_FOUND
                        } else {
                            CatalogError.UNKNOWN
                        }
                    DomainResult.Failure(error)
                } catch (exception: IllegalArgumentException) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    DomainResult.Failure(CatalogError.NETWORK)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        private suspend fun hydrateCurrentTime(
            service: AudiobookshelfLibraryApiService,
            accessToken: String,
            items: List<ContinueListeningEntity>,
        ): List<ContinueListeningEntity> =
            coroutineScope {
                items
                    .map { item ->
                        async {
                            if (item.currentTimeSeconds != null) {
                                item
                            } else {
                                item.copy(
                                    currentTimeSeconds =
                                        fetchCurrentTimeSeconds(
                                            service = service,
                                            accessToken = accessToken,
                                            audiobookId = item.audiobookId,
                                        ),
                                )
                            }
                        }
                    }.awaitAll()
            }

        private suspend fun fetchCurrentTimeSeconds(
            service: AudiobookshelfLibraryApiService,
            accessToken: String,
            audiobookId: String,
        ): Double? =
            try {
                service
                    .mediaProgress(
                        authorization = "Bearer $accessToken",
                        itemId = audiobookId,
                    ).currentTime
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                null
            }

        override suspend fun fetchProgress(
            baseUrl: String,
            accessToken: String,
            audiobookId: String,
        ): DomainResult<PlaybackProgress?> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    return@withContext DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                }
                try {
                    val dto =
                        serviceFactory.create(baseUrl).mediaProgress(
                            authorization = "Bearer $accessToken",
                            itemId = audiobookId,
                        )
                    DomainResult.Success(
                        PlaybackProgress(
                            currentTimeSeconds = dto.currentTime ?: 0.0,
                            durationSeconds = dto.duration,
                            isFinished = dto.isFinished ?: false,
                            lastUpdateMillis = dto.lastUpdate ?: 0L,
                            finishedAtMillis = dto.finishedAt?.takeIf { dto.isFinished == true && it > 0L },
                        ),
                    )
                } catch (exception: HttpException) {
                    when (exception.code()) {
                        // no progress to read: none yet, the book is gone, or it's no longer the user's
                        403, 404 -> DomainResult.Success(null)

                        401 -> DomainResult.Failure(CatalogError.AUTH)

                        else -> DomainResult.Failure(CatalogError.UNKNOWN)
                    }
                } catch (exception: IllegalArgumentException) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    DomainResult.Failure(CatalogError.NETWORK)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        override suspend fun recordListeningProgress(
            libraryId: String,
            audiobookId: String,
            positionSeconds: Double,
            isFinished: Boolean,
        ) {
            withContext(ioDispatcher) {
                try {
                    if (leavesContinueListening(isFinished, positionSeconds)) {
                        continueListeningDao.deleteByAudiobookId(audiobookId)
                    } else {
                        continueListeningDao.upsert(
                            listOf(
                                ContinueListeningEntity(
                                    audiobookId = audiobookId,
                                    libraryId = libraryId,
                                    progressLastUpdateMillis = System.currentTimeMillis(),
                                    currentTimeSeconds = positionSeconds,
                                ),
                            ),
                        )
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Log.w(TAG, "Recording listening progress for $audiobookId failed", exception)
                }
            }
        }

        override suspend fun dropFromContinueListening(audiobookId: String) {
            withContext(ioDispatcher) {
                try {
                    continueListeningDao.deleteByAudiobookId(audiobookId)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Log.w(TAG, "Dropping $audiobookId from Continue Listening failed", exception)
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
                                    // a finishing save finished it when recorded, unless it says otherwise
                                    finishedAt =
                                        (progress.finishedAtMillis ?: progress.lastUpdateMillis)
                                            .takeIf { progress.isFinished && it > 0L },
                                ),
                        )
                    if (response.isSuccessful) {
                        DomainResult.Success(Unit)
                    } else {
                        DomainResult.Failure(saveProgressError(response.code()))
                    }
                } catch (exception: HttpException) {
                    DomainResult.Failure(saveProgressError(exception.code()))
                } catch (exception: IllegalArgumentException) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                } catch (exception: IOException) {
                    DomainResult.Failure(CatalogError.NETWORK)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    DomainResult.Failure(CatalogError.UNKNOWN)
                }
            }
        }

        /**
         * A 403 says this user may not have the book (any more), which no retry changes: like a
         * 404 it turns the save down for good, rather than reading as a session to sign in again.
         */
        private fun saveProgressError(code: Int): CatalogError =
            when (code) {
                401 -> CatalogError.AUTH
                403, 404 -> CatalogError.NOT_FOUND
                else -> CatalogError.UNKNOWN
            }

        /** Records [libraryId]'s refresh as failed, unless the session that made it is gone. */
        private suspend fun markSyncFailure(
            libraryId: String,
            error: CatalogError,
            accessToken: String,
        ) {
            database.withTransactionIfOwned(sessionOwnership, accessToken) {
                val hasCachedItems = audiobookDao.countByLibraryId(libraryId) > 0
                syncStateDao.upsert(
                    LibrarySyncStateEntity(
                        libraryId = libraryId,
                        status = if (hasCachedItems) "STALE" else "FAILED",
                        lastSyncedAtMillis = currentLastSyncedAt(libraryId),
                        error = error.name,
                    ),
                )
            }
        }

        private suspend fun currentLastSyncedAt(libraryId: String): Long? =
            syncStateDao.getSyncState(libraryId)?.lastSyncedAtMillis
    }
