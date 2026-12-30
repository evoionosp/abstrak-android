package org.evoionosp.abstrak.presentation.home
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogResult
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.usecase.SelectLibraryUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.usecase.RefreshListeningStatsUseCase
import org.evoionosp.abstrak.playback.PlaybackConnection
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogShelves
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryViewAction
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.toDomain
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.evoionosp.abstrak.presentation.ui.state.contentOrNull
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        private val observeSessionUseCase: ObserveSessionUseCase,
        homeShelves: HomeShelvesSnapshot,
        listening: ListeningSnapshot,
        private val refreshHomeCatalogUseCase: RefreshHomeCatalogUseCase,
        private val refreshListeningStatsUseCase: RefreshListeningStatsUseCase,
        private val selectLibraryUseCase: SelectLibraryUseCase,
        private val appSettingsStore: AppSettingsStore,
        settingsSnapshot: AppSettingsSnapshot,
        private val playbackConnection: PlaybackConnection,
        private val snackbar: SnackbarController,
        private val localNetworkPrompt: LocalNetworkPrompt,
    ) : ViewModel() {
        // from the shelves and the listening the splash waited for, so the first frame shows them, not placeholders, and
        // from the settings in memory, so offline mode's note is there from the first frame too
        private val _uiState =
            MutableStateFlow(
                HomeUiState(listening = listening.history.value.contentOrNull())
                    .following(settingsSnapshot.settings.value)
                    .showing(homeShelves.shelves.value),
            )
        val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
        private val _events = MutableSharedFlow<HomeUiEvent>(extraBufferCapacity = 1)
        val events: SharedFlow<HomeUiEvent> = _events.asSharedFlow()

        init {
            viewModelScope.launch {
                observeSessionUseCase().collect { session ->
                    val username = session?.username ?: ""
                    val firstName =
                        username
                            .substringBefore(
                                " ",
                            ).substringBefore("@")
                            .ifBlank { username }
                    _uiState.update { it.copy(username = firstName) }
                }
            }
            viewModelScope.launch {
                // signed out, the screen is on its way out: what it shows stays until then
                homeShelves.shelves.filterNotNull().collect { shelves -> _uiState.update { it.showing(shelves) } }
            }
            viewModelScope.launch {
                listening.history.collect { read -> _uiState.update { it.copy(listening = read.contentOrNull()) } }
            }
            viewModelScope.launch {
                settingsSnapshot.settings.collect { settings -> _uiState.update { it.following(settings) } }
            }
        }

        private fun HomeUiState.following(settings: AppSettings?): HomeUiState =
            if (settings == null) {
                this
            } else {
                copy(libraryView = settings.libraryView, isOfflineMode = settings.useOfflineMode)
            }

        /** One state per library, so a switch never shows the new library's name over the last one's books. */
        private fun HomeUiState.showing(shelves: CatalogShelves?): HomeUiState =
            if (shelves == null) {
                this
            } else {
                copy(
                    libraries = shelves.libraries,
                    selectedLibraryId = shelves.selectedLibraryId,
                    selectedLibraryName = shelves.selectedLibraryName,
                    syncIndicator = shelves.syncIndicator,
                    content = shelves.content,
                )
            }

        fun playAudiobook(audiobook: AudiobookUiModel) {
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == audiobook.id
            ) {
                playbackConnection.play()
            } else {
                playbackConnection.playAudiobook(audiobook.toDomain())
            }
        }

        /** Switches library; its books sync if the daily library sync is due for it. */
        fun onLibrarySelected(libraryId: String) {
            if (_uiState.value.selectedLibraryId == libraryId) return
            viewModelScope.launch {
                when (val selected = selectLibraryUseCase(libraryId)) {
                    is DomainResult.Success -> {
                        if (refreshHomeCatalogUseCase(force = false) is RefreshHomeCatalogResult.SessionExpired) {
                            expireSession(LIBRARY_SWITCH)
                        }
                    }

                    is DomainResult.Failure -> {
                        ShownErrors.error(selected.error.name, LIBRARY_SWITCH)
                        snackbar.error(R.string.error_home_library_select)
                    }
                }
            }
        }

        /** Pull to refresh: syncs the library now, whenever it last synced. */
        fun refresh() {
            if (_uiState.value.isOfflineMode) {
                ShownErrors.warning("OFFLINE_MODE", LIBRARY_REFRESH)
                snackbar.warning(R.string.library_sync_offline_mode_on)
                return
            }
            performRefresh(silent = false)
        }

        /** Back in the app: syncs the library only if the daily sync is due. */
        fun refreshSilently() {
            performRefresh(silent = true)
        }

        fun setOfflineMode(enabled: Boolean) {
            viewModelScope.launch {
                appSettingsStore.setOfflineMode(enabled)
            }
        }

        fun changeLibraryView(action: LibraryViewAction) {
            val libraryId = _uiState.value.selectedLibraryId
            viewModelScope.launch {
                appSettingsStore.updateLibraryView { view ->
                    when (action) {
                        is LibraryViewAction.ShowAsList -> {
                            view.copy(asList = action.enabled)
                        }

                        is LibraryViewAction.HideFinished -> {
                            view.copy(
                                finishedHiddenIn = libraryId.takeIf { action.enabled },
                            )
                        }

                        is LibraryViewAction.GroupBySeries -> {
                            view.copy(groupBySeries = action.enabled)
                        }

                        is LibraryViewAction.SortBy -> {
                            view.copy(sort = view.sort.choosing(action.by))
                        }
                    }
                }
            }
        }

        private fun performRefresh(silent: Boolean) {
            // on its own: the library's refresh neither waits for the stats nor fails with them
            viewModelScope.launch { refreshListeningStatsUseCase(force = !silent) }
            viewModelScope.launch {
                if (!silent) {
                    _uiState.update { it.copy(isRefreshing = true) }
                }
                when (val result = refreshHomeCatalogUseCase(force = !silent)) {
                    RefreshHomeCatalogResult.Success, RefreshHomeCatalogResult.Superseded -> {
                    }

                    is RefreshHomeCatalogResult.SessionExpired -> {
                        stopRefreshing(silent)
                        expireSession(LIBRARY_REFRESH)
                        return@launch
                    }

                    is RefreshHomeCatalogResult.Failure -> {
                        if (!silent) {
                            showRefreshFailure(result.error)
                        }
                    }
                }
                stopRefreshing(silent)
            }
        }

        private fun stopRefreshing(silent: Boolean) {
            if (!silent) {
                _uiState.update { it.copy(isRefreshing = false) }
            }
        }

        private suspend fun showRefreshFailure(error: CatalogError) {
            if (error == CatalogError.LOCAL_NETWORK_ACCESS) {
                localNetworkPrompt.show(LIBRARY_REFRESH)
                return
            }
            when (error) {
                CatalogError.CONNECTIVITY_UNAVAILABLE, CatalogError.NO_AUDIOBOOK_LIBRARIES -> {
                    ShownErrors.warning(error.name, LIBRARY_REFRESH)
                }

                else -> {
                    ShownErrors.error(error.name, LIBRARY_REFRESH)
                }
            }
            when (error) {
                CatalogError.CONNECTIVITY_UNAVAILABLE -> snackbar.warning(R.string.catalog_offline)
                CatalogError.NO_AUDIOBOOK_LIBRARIES -> snackbar.warning(R.string.home_no_libraries)
                else -> snackbar.error(toMessageRes(error))
            }
        }

        /** Back to sign-in, removing nothing: the same account finds its downloads and unsent progress again. */
        private fun expireSession(where: String) {
            ShownErrors.warning("SESSION_EXPIRED", where)
            snackbar.warning(R.string.error_session_expired)
            _events.tryEmit(HomeUiEvent.SessionExpired)
        }

        /** NETWORK is a request that failed with the phone online: offline, the repositories say so before asking. */
        private fun toMessageRes(error: CatalogError): Int =
            when (error) {
                CatalogError.AUTH -> R.string.error_server_denied
                CatalogError.NETWORK -> R.string.error_server_unreachable
                CatalogError.LOCAL_NETWORK_ACCESS -> R.string.local_network_needed
                CatalogError.CONNECTIVITY_UNAVAILABLE -> R.string.error_network
                CatalogError.NO_AUDIOBOOK_LIBRARIES -> R.string.home_no_libraries
                CatalogError.NOT_FOUND -> R.string.error_home_library_select
                CatalogError.SUPERSEDED, CatalogError.UNKNOWN -> R.string.error_unknown
            }

        private companion object {
            const val LIBRARY_REFRESH = "Library refresh"
            const val LIBRARY_SWITCH = "Library switch"
        }
    }
