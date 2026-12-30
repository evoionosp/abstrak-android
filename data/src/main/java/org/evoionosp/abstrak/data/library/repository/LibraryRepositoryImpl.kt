package org.evoionosp.abstrak.data.library.repository
import androidx.room.withTransaction
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.audiobook.local.dao.AudiobookDao
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.data.library.local.dao.LibraryDao
import org.evoionosp.abstrak.data.library.local.dao.LibrarySyncStateDao
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.data.library.local.mapper.toDomain
import org.evoionosp.abstrak.data.library.remote.api.AudiobookshelfLibraryServiceFactory
import org.evoionosp.abstrak.data.library.remote.dto.LibraryDto
import org.evoionosp.abstrak.data.library.remote.mapper.isAudiobookLibrary
import org.evoionosp.abstrak.data.library.remote.mapper.toEntity
import org.evoionosp.abstrak.data.network.joinOrTry
import org.evoionosp.abstrak.data.network.toCatalogError
import org.evoionosp.abstrak.data.session.withTransactionIfOwned
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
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

        private val libraryLists = SingleFlight<Pair<String, String>, DomainResult<LibraryListRefresh>>()
        private val libraryListOrder = AtomicLong()
        private val listWrites = Mutex()
        private var committedListOrder = 0L

        /** Joins the list already on its way unless the user needs a short try. */
        override suspend fun refreshLibraries(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<LibraryListRefresh> =
            libraryLists.joinOrTry(serverReachability, baseUrl to accessToken) { readLibraries(baseUrl, accessToken) }

        private suspend fun readLibraries(
            baseUrl: String,
            accessToken: String,
        ): DomainResult<LibraryListRefresh> =
            withContext(ioDispatcher) {
                if (!connectivityObserver.isConnected()) {
                    val hasCachedLibraries = libraryDao.countLibraries() > 0
                    if (hasCachedLibraries) {
                        DomainResult.Success(LibraryListRefresh.Ready)
                    } else {
                        DomainResult.Failure(CatalogError.CONNECTIVITY_UNAVAILABLE)
                    }
                } else {
                    try {
                        val order = libraryListOrder.incrementAndGet()
                        val libraries =
                            serviceFactory
                                .create(baseUrl)
                                .libraries(authorization = "Bearer $accessToken")
                                .libraries
                                .orEmpty()
                                .filter { it.isAudiobookLibrary() }
                        keepSnapshot(accessToken, order, libraries)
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
                                DomainResult.Success(LibraryListRefresh.Ready)
                            }

                            else -> {
                                DomainResult.Failure(CatalogError.UNKNOWN)
                            }
                        }
                    } catch (exception: IllegalArgumentException) {
                        Timber.e(exception, "Refreshing the libraries failed")
                        DomainResult.Failure(CatalogError.UNKNOWN)
                    } catch (exception: IOException) {
                        Timber.d("Refreshing the libraries failed: no connection (%s)", exception.causeClasses())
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

        private suspend fun keepSnapshot(
            accessToken: String,
            order: Long,
            libraries: List<LibraryDto>,
        ): DomainResult<LibraryListRefresh> =
            listWrites.withLock {
                if (order < committedListOrder) return@withLock DomainResult.Success(LibraryListRefresh.Superseded)
                // Keep a committed list and its order marker together if the caller stops waiting.
                withContext(NonCancellable) {
                    val result =
                        database.withTransactionIfOwned(sessionOwnership, accessToken) { keepLibraries(libraries) }
                            ?: return@withContext DomainResult.Success(LibraryListRefresh.Superseded)
                    committedListOrder = order
                    result
                }.also { coroutineContext.ensureActive() }
            }

        private suspend fun keepLibraries(libraries: List<LibraryDto>): DomainResult<LibraryListRefresh> {
            if (libraries.isEmpty()) {
                libraryDao.deleteAll()
                audiobookDao.deleteAll()
                syncStateDao.deleteAll()
                Timber.i("Library list refreshed: the server has no audiobook libraries")
                return DomainResult.Failure(CatalogError.NO_AUDIOBOOK_LIBRARIES)
            }
            val previousSelectionId = libraryDao.getSelectedLibrary()?.id
            val selectedLibraryId =
                libraries.firstOrNull { it.id == previousSelectionId }?.id
                    ?: libraries.firstNotNullOfOrNull { it.id }
            val entities = libraries.mapNotNull { it.toEntity(isSelected = it.id == selectedLibraryId) }
            val ids = entities.map { it.id }
            libraryDao.upsertLibraries(entities)
            libraryDao.deleteLibrariesNotIn(ids)
            audiobookDao.deleteByLibrariesNotIn(ids)
            syncStateDao.deleteByLibrariesNotIn(ids)
            Timber.i("Library list refreshed: %d libraries, library %s selected", entities.size, selectedLibraryId)
            return DomainResult.Success(LibraryListRefresh.Ready)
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
