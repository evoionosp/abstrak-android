package org.evoionosp.abstrak.data.library.repository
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
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.library.local.dao.LibraryDao
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.mapper.isAudiobookLibrary
import org.evoionosp.abstrak.data.library.remote.mapper.toEntity
import org.evoionosp.abstrak.data.network.joinOrTry
import org.evoionosp.abstrak.data.network.toCatalogError
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.session.SessionOwnership
import retrofit2.HttpException
import timber.log.Timber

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
        private val sessionOwnership: SessionOwnership,
        private val serverReachability: ServerReachability,
    ) : LibraryRepository {
        override fun observeLibraries(): Flow<List<AudiobookLibrary>> =
            libraryDao.observeLibraries().map { entities ->
                entities.map { it.toDomain() }
            }

        override fun observeSelectedLibrary(): Flow<AudiobookLibrary?> =
            libraryDao.observeSelectedLibrary().map { entity ->
                entity?.toDomain()
            }

        private val libraryLists = SingleFlight<Pair<String, String>, DomainResult<Unit>>()

        /** One request at a time: a refresh asked for while one is on its way joins it. */
        override suspend fun refreshLibraries(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<Unit> =
            libraryLists.joinOrTry(serverReachability, baseUrl to accessToken) { readLibraries(baseUrl, accessToken) }

        private suspend fun readLibraries(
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
                        val previousSelectionId = libraryDao.getSelectedLibrary()?.id
                        val libraries =
                            serviceFactory
                                .create(baseUrl)
                                .libraries(authorization = "Bearer $accessToken")
                                .libraries
                                .orEmpty()
                                .filter { it.isAudiobookLibrary() }
                        if (libraries.isEmpty()) {
                            Timber.i("Library list refreshed: the server has no audiobook libraries")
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
                        database.withTransactionIfOwned(sessionOwnership, accessToken) {
                            libraryDao.upsertLibraries(entities)
                            libraryDao.deleteLibrariesNotIn(entities.map { it.id })
                            audiobookDao.deleteByLibrariesNotIn(entities.map { it.id })
                            syncStateDao.deleteByLibrariesNotIn(entities.map { it.id })
                        } ?: return@withContext DomainResult.Success(Unit)
                        Timber.i(
                            "Library list refreshed: %d libraries, library %s selected",
                            entities.size,
                            selectedLibraryId,
                        )
                        DomainResult.Success(Unit)
                    } catch (exception: HttpException) {
                        if (exception.code() == 401 || exception.code() == 403) {
                            Timber.d("Refreshing the libraries failed with HTTP %d", exception.code())
                        } else {
                            Timber.w("Refreshing the libraries failed with HTTP %d", exception.code())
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
                        Timber.e(exception, "Refreshing the libraries failed")
                        DomainResult.Failure(CatalogError.UNKNOWN)
                    } catch (exception: IOException) {
                        Timber.d(exception, "Refreshing the libraries failed: no connection")
                        Timber.i("Library list refresh failed: no connection (%s)", exception.causeClasses())
                        // said even with the libraries on the device: a refresh stops here, as the books wouldn't come either
                        DomainResult.Failure(exception.toCatalogError())
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        Timber.e(exception, "Refreshing the libraries failed")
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
