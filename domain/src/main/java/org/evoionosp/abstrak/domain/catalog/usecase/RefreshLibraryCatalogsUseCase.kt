package org.evoionosp.abstrak.domain.catalog.usecase
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase

enum class CatalogRefreshStage {
    SELECTED_LIBRARY,
    OTHER_LIBRARIES,
}

sealed interface CatalogRefreshEvent {
    data class Reached(
        val stage: CatalogRefreshStage,
    ) : CatalogRefreshEvent

    /**
     * A library's sync threw: the repository reports what the server answers as results, so this is the rest (a
     * local database failure, say), for the caller to log. The other libraries still sync.
     */
    data class LibraryFailed(
        val libraryId: String,
        val cause: Throwable,
    ) : CatalogRefreshEvent
}

class RefreshLibraryCatalogsUseCase
    @Inject
    constructor(
        private val connectivityObserver: ConnectivityObserver,
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val libraryRepository: LibraryRepository,
        private val syncLibraryBooksUseCase: SyncLibraryBooksUseCase,
    ) {
        /** Once online, syncs each due library, the selected one first, reporting each stage; logging out stops it. */
        operator fun invoke(): Flow<CatalogRefreshEvent> =
            channelFlow {
                connectivityObserver.observe().first { it }
                if (getValidSessionUseCase() == null) return@channelFlow
                val pass =
                    launch {
                        val libraries =
                            libraryRepository.observeLibraries().first().filter { syncLibraryBooksUseCase.isDue(it.id) }
                        val (selected, others) = libraries.partition { it.isSelected }
                        if (selected.isNotEmpty()) {
                            send(
                                CatalogRefreshEvent.Reached(CatalogRefreshStage.SELECTED_LIBRARY),
                            )
                        }
                        selected.forEach { refresh(it.id)?.let { failure -> send(failure) } }
                        if (others.isNotEmpty()) send(CatalogRefreshEvent.Reached(CatalogRefreshStage.OTHER_LIBRARIES))
                        others.forEach { refresh(it.id)?.let { failure -> send(failure) } }
                    }
                val logoutWatch =
                    launch {
                        observeSessionUseCase().first { it == null }
                        pass.cancel()
                    }
                pass.join()
                logoutWatch.cancel()
            }

        private suspend fun refresh(libraryId: String): CatalogRefreshEvent.LibraryFailed? {
            val session = getValidSessionUseCase() ?: return null
            return try {
                syncLibraryBooksUseCase(
                    baseUrl = session.baseUrl,
                    accessToken = session.accessToken,
                    libraryId = libraryId,
                    force = false,
                )
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CatalogRefreshEvent.LibraryFailed(libraryId, e)
            }
        }
    }
