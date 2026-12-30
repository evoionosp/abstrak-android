package org.evoionosp.abstrak.domain.catalog.usecase
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.usecase.RefreshProgressUseCase
import org.evoionosp.abstrak.domain.auth.TokenRefreshResult
import org.evoionosp.abstrak.domain.catalog.CatalogRefreshTracker
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.library.usecase.ObserveLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.ObserveSelectedLibraryUseCase
import org.evoionosp.abstrak.domain.library.usecase.RefreshLibrariesUseCase
import org.evoionosp.abstrak.domain.library.usecase.SyncLibraryBooksUseCase
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.SingleFlight
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase

sealed class RefreshHomeCatalogResult {
    data object Success : RefreshHomeCatalogResult()

    data object SessionExpired : RefreshHomeCatalogResult()

    data object Superseded : RefreshHomeCatalogResult()

    data class Failure(
        val error: CatalogError,
    ) : RefreshHomeCatalogResult()
}

@Singleton
class RefreshHomeCatalogUseCase
    @Inject
    constructor(
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val refreshLibrariesUseCase: RefreshLibrariesUseCase,
        private val observeSelectedLibraryUseCase: ObserveSelectedLibraryUseCase,
        private val observeLibrariesUseCase: ObserveLibrariesUseCase,
        private val syncLibraryBooksUseCase: SyncLibraryBooksUseCase,
        private val refreshProgressUseCase: RefreshProgressUseCase,
        private val refreshTracker: CatalogRefreshTracker,
        private val serverReachability: ServerReachability,
    ) {
        private val refreshes = SingleFlight<HomeRefresh, RefreshHomeCatalogResult>()

        /** What a refresh does: for one sign-in and library, the daily sync's or a pull to refresh's. */
        private data class HomeRefresh(
            val signInKey: String,
            val libraryId: String?,
            val force: Boolean,
        )

        /**
         * Syncs the library list and books when the daily sync is due or [force]d, with progress read alongside.
         * A pull to refresh forces the sync; startup retries are [askedByUser] without forcing it.
         * The same refresh on its way is joined unless the user needs a short try.
         */
        suspend operator fun invoke(
            force: Boolean,
            askedByUser: Boolean = force,
        ): RefreshHomeCatalogResult =
            if (askedByUser) {
                AskedByUser.run(shortTry = serverReachability.isUnreachable()) { refreshHome(force) }
            } else {
                refreshHome(force)
            }

        private suspend fun refreshHome(force: Boolean): RefreshHomeCatalogResult {
            val session = getValidSessionUseCase.current() ?: return RefreshHomeCatalogResult.SessionExpired
            val key = HomeRefresh(session.signInKey, selectedLibraryId(), force)
            val request: suspend () -> RefreshHomeCatalogResult = {
                refreshTracker.track(session.signInKey) {
                    val renewal = getValidSessionUseCase.refresh(session)
                    if (renewal == TokenRefreshResult.Unreachable && AskedByUser.isCurrent()) {
                        return@track RefreshHomeCatalogResult.Failure(CatalogError.NETWORK)
                    }
                    val ready =
                        when (renewal) {
                            is TokenRefreshResult.Refreshed -> {
                                renewal.session
                            }

                            TokenRefreshResult.LoggedOut, TokenRefreshResult.Superseded -> {
                                return@track RefreshHomeCatalogResult.SessionExpired
                            }

                            TokenRefreshResult.Retryable, TokenRefreshResult.Unreachable -> {
                                session
                            }
                        }
                    refresh(ready, force)
                }
            }
            return if (AskedByUser.needsShortTry(serverReachability)) request() else refreshes.run(key, request)
        }

        private suspend fun refresh(
            session: LoginSession,
            force: Boolean,
        ): RefreshHomeCatalogResult =
            coroutineScope {
                val progress =
                    async { refreshProgressUseCase(baseUrl = session.baseUrl, accessToken = session.accessToken) }
                val result = refreshCatalog(session, force)
                if (result == RefreshHomeCatalogResult.SessionExpired ||
                    result == RefreshHomeCatalogResult.Superseded
                ) {
                    progress.cancel()
                    return@coroutineScope result
                }
                if (!progress.await().isAuthFailure()) return@coroutineScope result
                if (sessionEnded()) return@coroutineScope RefreshHomeCatalogResult.SessionExpired
                if (result is RefreshHomeCatalogResult.Failure) return@coroutineScope result
                RefreshHomeCatalogResult.Failure(CatalogError.AUTH)
            }

        private suspend fun refreshCatalog(
            session: LoginSession,
            force: Boolean,
        ): RefreshHomeCatalogResult {
            val libraryRefreshResult =
                if (force ||
                    isLibrarySyncDue()
                ) {
                    refreshLibraries(session)
                } else {
                    DomainResult.Success(LibraryListRefresh.Ready)
                }
            if (libraryRefreshResult ==
                DomainResult.Success(LibraryListRefresh.Superseded)
            ) {
                return RefreshHomeCatalogResult.Superseded
            }
            if (libraryRefreshResult.isAuthFailure() && sessionEnded()) return RefreshHomeCatalogResult.SessionExpired
            // the list couldn't reach the server: the books wouldn't either
            if (libraryRefreshResult is DomainResult.Failure &&
                (libraryRefreshResult.error in UNANSWERED || serverReachability.isUnreachable())
            ) {
                return RefreshHomeCatalogResult.Failure(libraryRefreshResult.error)
            }
            val selectedLibraryId =
                selectedLibraryId() ?: return resultFor(libraryRefreshResult, CatalogError.NO_AUDIOBOOK_LIBRARIES)
            val audiobookRefreshResult =
                syncLibraryBooksUseCase(
                    baseUrl = session.baseUrl,
                    accessToken = session.accessToken,
                    libraryId = selectedLibraryId,
                    force = force,
                ) ?: DomainResult.Success(Unit)
            if (audiobookRefreshResult.isAuthFailure() && sessionEnded()) return RefreshHomeCatalogResult.SessionExpired
            return when {
                libraryRefreshResult is DomainResult.Failure -> {
                    RefreshHomeCatalogResult.Failure(libraryRefreshResult.error)
                }

                audiobookRefreshResult is DomainResult.Failure -> {
                    RefreshHomeCatalogResult.Failure(audiobookRefreshResult.error)
                }

                else -> {
                    RefreshHomeCatalogResult.Success
                }
            }
        }

        /** A 401 or 403 with the session still here isn't a reason to sign out: only a refused refresh ends it. */
        private suspend fun sessionEnded(): Boolean = getValidSessionUseCase.current() == null

        private suspend fun selectedLibraryId(): String? =
            observeSelectedLibraryUseCase().first()?.id
                ?: observeLibrariesUseCase().first().firstOrNull()?.id

        private suspend fun isLibrarySyncDue(): Boolean {
            val libraryId = selectedLibraryId() ?: return true
            return syncLibraryBooksUseCase.isDue(libraryId)
        }

        private fun resultFor(
            libraryRefreshResult: DomainResult<LibraryListRefresh>,
            fallbackError: CatalogError,
        ): RefreshHomeCatalogResult =
            if (libraryRefreshResult is DomainResult.Failure) {
                RefreshHomeCatalogResult.Failure(libraryRefreshResult.error)
            } else {
                RefreshHomeCatalogResult.Failure(fallbackError)
            }

        private suspend fun refreshLibraries(session: LoginSession): DomainResult<LibraryListRefresh> =
            refreshLibrariesUseCase(
                baseUrl = session.baseUrl,
                accessToken = session.accessToken,
            )

        private fun DomainResult<*>.isAuthFailure(): Boolean =
            this is DomainResult.Failure && error == CatalogError.AUTH

        private companion object {
            /** A request that got no answer from the server, held back on the device or let go unanswered. */
            val UNANSWERED =
                setOf(CatalogError.NETWORK, CatalogError.CONNECTIVITY_UNAVAILABLE, CatalogError.LOCAL_NETWORK_ACCESS)
        }
    }
