package org.evoionosp.abstrak.data.library.repository
import android.util.Log
import androidx.room.withTransaction
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.library.local.dao.LibraryDao
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.mapper.isAudiobookLibrary
import org.evoionosp.abstrak.data.library.remote.mapper.toEntity
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.session.SessionOwnership
import retrofit2.HttpException

@Singleton
class LibraryRepositoryImpl
    @Inject
    constructor(
        private val database: AbstrakDatabase,
        private val libraryDao: LibraryDao,
        private val audiobookDao: AudiobookDao,
        private val syncStateDao: LibrarySyncStateDao,
        private val serviceFactory: AudiobookshelfLibraryServiceFactory,
        private val connectivityObserver: ConnectivityObserver,
        @param:Named("io") private val ioDispatcher: CoroutineDispatcher,
        private val sessionOwnership: SessionOwnership = SessionOwnership { true },
    ) : LibraryRepository {
        companion object {
            private const val TAG = "LibraryRefresh"
        }

        override fun observeLibraries(): Flow<List<AudiobookLibrary>> =
            libraryDao.observeLibraries().map { entities ->
                entities.map { it.toDomain() }
            }

        override fun observeSelectedLibrary(): Flow<AudiobookLibrary?> =
            libraryDao.observeSelectedLibrary().map { entity ->
                entity?.toDomain()
            }

        override suspend fun refreshLibraries(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    val hasCachedLibraries = libraryDao.countLibraries() > 0
                    if (hasCachedLibraries) {
                        DomainResult.Success(Unit)
                    } else {
                        DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                    }
                } else {
                    try {
                        if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                            Log.d(
                                TAG,
                                "Refreshing libraries from baseUrl=$baseUrl tokenPresent=${accessToken.isNotBlank()} tokenLength=${accessToken.length}",
                            )
                        }
                        val previousSelectionId = libraryDao.getSelectedLibrary()?.id
                        val libraries =
                            serviceFactory
                                .create(baseUrl)
                                .libraries(authorization = "Bearer $accessToken")
                                .libraries
                                .orEmpty()
                                .filter { it.isAudiobookLibrary() }
                        if (libraries.isEmpty()) {
                            database.withTransactionIfOwned(sessionOwnership, accessToken) {
                                libraryDao.deleteAll()
                                audiobookDao.deleteAll()
                                syncStateDao.deleteAll()
                            } ?: return@withContext DomainResult.Success(Unit)
                            return@withContext DomainResult.Failure(
                                CatalogError.NO_AUDIOBOOK_LIBRARIES,
                            )
                        }
                        val selectedLibraryId =
                            libraries.firstOrNull { it.id == previousSelectionId }?.id
                                ?: libraries.firstNotNullOfOrNull { dto -> dto.id }
                        val entities =
                            libraries.mapNotNull { dto ->
                                dto.toEntity(isSelected = dto.id == selectedLibraryId)
                            }
                        // an answer for a session that has since ended has nothing left to update
                        database.withTransactionIfOwned(sessionOwnership, accessToken) {
                            libraryDao.upsertLibraries(entities)
                            libraryDao.deleteLibrariesNotIn(entities.map { it.id })
                            audiobookDao.deleteByLibrariesNotIn(entities.map { it.id })
                            syncStateDao.deleteByLibrariesNotIn(entities.map { it.id })
                        } ?: return@withContext DomainResult.Success(Unit)
                        if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                            Log.d(
                                TAG,
                                "Library refresh success count=${entities.size} selectedLibraryId=$selectedLibraryId",
                            )
                        }
                        DomainResult.Success(Unit)
                    } catch (exception: HttpException) {
                        if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                            Log.w(
                                TAG,
                                "Library refresh failed with HTTP ${exception.code()} for GET /api/libraries at baseUrl=$baseUrl",
                                exception,
                            )
                        }
                        when {
                            // never hidden behind the cache: the caller decides whether the session ended
                            exception.code() == 401 || exception.code() == 403 -> {
                                DomainResult.Failure(CatalogError.AUTH)
                            }

                            libraryDao.countLibraries() > 0 -> {
                                DomainResult.Success(Unit)
                            }

                            else -> {
                                DomainResult.Failure(CatalogError.UNKNOWN)
                            }
                        }
                    } catch (exception: IllegalArgumentException) {
                        if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                            Log.e(
                                TAG,
                                "Library refresh failed due to invalid base URL: $baseUrl",
                                exception,
                            )
                        }
                        DomainResult.Failure(CatalogError.UNKNOWN)
                    } catch (exception: IOException) {
                        if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                            Log.w(
                                TAG,
                                "Library refresh network failure for baseUrl=$baseUrl",
                                exception,
                            )
                        }
                        if (libraryDao.countLibraries() > 0) {
                            DomainResult.Success(Unit)
                        } else {
                            DomainResult.Failure(CatalogError.NETWORK)
                        }
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        if (org.evoionosp.abstrak.data.BuildConfig.DEBUG) {
                            Log.e(
                                TAG,
                                "Library refresh unexpected failure for baseUrl=$baseUrl",
                                exception,
                            )
                        }
                        DomainResult.Failure(CatalogError.UNKNOWN)
                    }
                }
            }
        }

        override suspend fun selectLibrary(libraryId: String): DomainResult<Unit> {
            return withContext(ioDispatcher) {
                val libraryExists = libraryDao.getLibraries().any { it.id == libraryId }
                if (!libraryExists) {
                    return@withContext DomainResult.Failure(CatalogError.NOT_FOUND)
                }
                database.withTransaction {
                    libraryDao.selectLibrary(libraryId)
                }
                DomainResult.Success(Unit)
            }
        }
    }
