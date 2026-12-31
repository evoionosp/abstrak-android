package org.evoionosp.abstrak.presentation.ui.catalog

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.stats.usecase.RefreshListeningStatsUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot

/** Refreshes the catalog and switches library for a tab that shows it, saying what went wrong. One for each tab. */
class CatalogRefresher
    @Inject
    constructor(
        private val refreshCatalog: RefreshHomeCatalogUseCase,
        private val refreshListeningStats: RefreshListeningStatsUseCase,
        private val selectLibrary: SelectLibraryUseCase,
        private val settingsSnapshot: AppSettingsSnapshot,
        private val snackbar: SnackbarController,
        private val localNetworkPrompt: LocalNetworkPrompt,
    ) {
        private val _isRefreshing = MutableStateFlow(false)

        /** Whether a pull to refresh is at work. */
        val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()
        private val _sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        /** Back to sign-in, removing nothing: the same account finds its downloads and unsent progress again. */
        val sessionExpired: Flow<Unit> = _sessionExpired.asSharedFlow()

        /** Pull to refresh: syncs the library now, whenever it last synced. */
        suspend fun refresh() {
            if (settingsSnapshot.settings.value?.useOfflineMode == true) {
                ShownErrors.warning("OFFLINE_MODE", REFRESH)
                snackbar.warning(R.string.library_sync_offline_mode_on)
                return
            }
            besideListeningStats(force = true) {
                _isRefreshing.value = true
                try {
                    when (val result = refreshCatalog(force = true)) {
                        RefreshHomeCatalogResult.Success, RefreshHomeCatalogResult.Superseded -> Unit
                        RefreshHomeCatalogResult.SessionExpired -> expireSession(REFRESH)
                        is RefreshHomeCatalogResult.Failure -> showFailure(result.error)
                    }
                } finally {
                    _isRefreshing.value = false
                }
            }
        }

        /** Back in the app: syncs the library only if the daily sync is due, and says nothing if that fails. */
        suspend fun refreshIfDue() =
            besideListeningStats(force = false) {
                if (refreshCatalog(force = false) == RefreshHomeCatalogResult.SessionExpired) expireSession(REFRESH)
            }

        /** Switches library; its books sync if the daily library sync is due for it. */
        suspend fun switchTo(libraryId: String) {
            val selected = selectLibrary(libraryId)
            if (selected is DomainResult.Failure) {
                ShownErrors.error(selected.error.name, SWITCH)
                snackbar.error(R.string.error_home_library_select)
            } else if (refreshCatalog(force = false) == RefreshHomeCatalogResult.SessionExpired) {
                expireSession(SWITCH)
            }
        }

        /** The library's refresh neither waits for the stats nor fails with them. */
        private suspend fun besideListeningStats(
            force: Boolean,
            refresh: suspend () -> Unit,
        ) = supervisorScope {
            launch { refreshListeningStats(force) }
            refresh()
        }

        private suspend fun showFailure(error: CatalogError) {
            when (error) {
                CatalogError.LOCAL_NETWORK_ACCESS -> localNetworkPrompt.show(REFRESH)

                CatalogError.CONNECTIVITY_UNAVAILABLE -> warn(error, R.string.catalog_offline)

                CatalogError.NO_AUDIOBOOK_LIBRARIES -> warn(error, R.string.home_no_libraries)

                CatalogError.AUTH -> fail(error, R.string.error_server_denied)

                // a request that failed with the phone online: offline, the repositories say so before asking
                CatalogError.NETWORK -> fail(error, R.string.error_server_unreachable)

                CatalogError.NOT_FOUND -> fail(error, R.string.error_home_library_select)

                CatalogError.SUPERSEDED, CatalogError.UNKNOWN -> fail(error, R.string.error_unknown)
            }
        }

        private fun warn(
            error: CatalogError,
            messageResId: Int,
        ) {
            ShownErrors.warning(error.name, REFRESH)
            snackbar.warning(messageResId)
        }

        private fun fail(
            error: CatalogError,
            messageResId: Int,
        ) {
            ShownErrors.error(error.name, REFRESH)
            snackbar.error(messageResId)
        }

        private fun expireSession(where: String) {
            ShownErrors.warning("SESSION_EXPIRED", where)
            snackbar.warning(R.string.error_session_expired)
            _sessionExpired.tryEmit(Unit)
        }

        private companion object {
            const val REFRESH = "Library refresh"
            const val SWITCH = "Library switch"
        }
    }
