package org.evoionosp.abstrak.presentation.splash
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.catalog.usecase.RefreshHomeCatalogUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.playback.LastBookRestore
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailabilitySource
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogShelves
import org.evoionosp.abstrak.presentation.ui.catalog.HomeShelvesSnapshot
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.nowplaying.NowPlayingReadiness
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.stats.ListeningSnapshot
import timber.log.Timber

/**
 * The startup state machine. It reads only what is on the device, the session (never refreshed here), the theme,
 * Home's shelves and listening, what can play offline, and the last book coming back with what the mini player draws of
 * it, for at most [STARTUP_BUDGET_MILLIS], then routes. The token refresh and any sync run in the background
 * (CatalogSyncCoordinator), and nothing here waits for them.
 */
@HiltViewModel
class SplashViewModel
    @Inject
    constructor(
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val logoutUserUseCase: LogoutUserUseCase,
        private val refreshHomeCatalogUseCase: RefreshHomeCatalogUseCase,
        private val homeShelves: HomeShelvesSnapshot,
        private val listening: ListeningSnapshot,
        private val catalogAvailability: CatalogAvailabilitySource,
        private val appSettingsStore: AppSettingsStore,
        private val connectivityObserver: ConnectivityObserver,
        private val lastBookRestore: LastBookRestore,
        private val nowPlaying: NowPlayingReadiness,
        @param:Named("application_scope") private val applicationScope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
    ) : ViewModel() {
        private val actions = InFlightActions<StartupAction>(viewModelScope)
        private val _uiState = MutableStateFlow(SplashUiState())
        val uiState: StateFlow<SplashUiState> =
            combine(_uiState, actions.running) { state, running -> state.copy(runningActions = running) }
                .stateIn(viewModelScope, SharingStarted.Eagerly, SplashUiState())
        private val themeLoaded = MutableStateFlow(false)
        private var currentSession: LoginSession? = null

        init {
            viewModelScope.launch {
                observeSessionUseCase()
                    .onEach { session ->
                        currentSession = session
                        keepSessionCurrent(session)
                    }.distinctUntilChanged { old, new -> old?.signInKey == new?.signInKey }
                    .collectLatest { session -> if (session == null) signOut() else start(session.signInKey) }
            }
            viewModelScope.launch {
                appSettingsStore.settings
                    .map { it.useOfflineMode }
                    .distinctUntilChanged()
                    .collect { offline -> _uiState.update { it.copy(isOfflineMode = offline) } }
            }
        }

        /** The stored theme has loaded, so the first screen draws in it: the splash needn't wait for it any more. */
        fun onThemeLoaded() {
            themeLoaded.value = true
        }

        /** The way out of the startup error when offline mode kept the catalog from loading. */
        fun turnOffOfflineModeAndRetry() {
            if (currentSession == null) return
            runAlone(StartupAction.LOAD_CATALOG) {
                appSettingsStore.setOfflineMode(false)
                // connectivity follows the setting a moment later; without a network, try anyway and say so
                withTimeoutOrNull(OFFLINE_MODE_SETTLE_MILLIS) { connectivityObserver.observe().first { it } }
                refreshHomeCatalogUseCase(force = false, askedByUser = true)
            }
        }

        fun retryCatalogBootstrap() {
            if (currentSession == null) return
            runAlone(StartupAction.LOAD_CATALOG) { refreshHomeCatalogUseCase(force = false, askedByUser = true) }
        }

        fun logout() {
            if (actions.running.value.isNotEmpty()) return
            actions.track(StartupAction.LOG_OUT) {
                applicationScope.launch(mainDispatcher) {
                    logoutUserUseCase().failures.forEach { Timber.w(it.cause, "Logging out: %s failed", it.step) }
                }
            }
        }

        /** One at a time: a catalog load that ends after a logout would route back to the session that's gone. */
        private fun runAlone(
            action: StartupAction,
            block: suspend () -> Unit,
        ) {
            if (actions.running.value.isEmpty()) actions.launch(action) { block() }
        }

        private suspend fun signOut() {
            withTimeoutOrNull(STARTUP_BUDGET_MILLIS) { themeLoaded.first { it } }
            _uiState.update { it.copy(startup = StartupState.SignedOut) }
        }

        /**
         * Waits, for at most the budget, for this sign-in's shelves and listening, what can play offline, the theme and
         * its last book coming back, with what the mini player draws of it, so Home's first frame has the mini player
         * in full, after a sign-in too; then follows the shelves. Only a device with no library and no way to load one
         * now leaves Home, for the startup error.
         */
        private suspend fun start(signInKey: String) {
            withTimeoutOrNull(STARTUP_BUDGET_MILLIS) {
                homeShelves.shelves.first { it?.signInKey == signInKey }
                listening.history.first { it != ScreenState.Loading }
                catalogAvailability.availability.first { it.isKnown }
                themeLoaded.first { it }
                lastBookRestore.awaitLastBook(signInKey)
                nowPlaying.awaitFirstFrame()
            }
            homeShelves.shelves.collect { shelves -> follow(signInKey, shelves?.takeIf { it.signInKey == signInKey }) }
        }

        private fun follow(
            signInKey: String,
            shelves: CatalogShelves?,
        ) {
            val session = currentSession?.takeIf { it.signInKey == signInKey } ?: return
            val current = _uiState.value.startup
            val error = shelves?.loadError
            val next =
                when {
                    error != null -> {
                        StartupState.CatalogLoadError(session, error)
                    }

                    // a load from the error screen shows there, until it brings a library or news there's none
                    current is StartupState.CatalogLoadError && shelves?.isLoadingLibraries == true -> {
                        current
                    }

                    else -> {
                        StartupState.Ready(session)
                    }
                }
            if (next is StartupState.CatalogLoadError &&
                next.error != (current as? StartupState.CatalogLoadError)?.error
            ) {
                ShownErrors.error(next.error.name, "Startup")
            }
            if (next != current) _uiState.update { it.copy(startup = next) }
        }

        /** A refreshed token keeps the sign-in, and the screen it's on, with the new session. */
        private fun keepSessionCurrent(session: LoginSession?) {
            if (session == null) return
            _uiState.update { state ->
                val startup =
                    when (val current = state.startup) {
                        is StartupState.Ready -> {
                            if (current.session.signInKey ==
                                session.signInKey
                            ) {
                                current.copy(session = session)
                            } else {
                                current
                            }
                        }

                        is StartupState.CatalogLoadError -> {
                            if (current.session.signInKey ==
                                session.signInKey
                            ) {
                                current.copy(session = session)
                            } else {
                                current
                            }
                        }

                        else -> {
                            current
                        }
                    }
                state.copy(startup = startup)
            }
        }

        private companion object {
            const val OFFLINE_MODE_SETTLE_MILLIS = 2_000L
        }
    }

private val CatalogShelves.isLoadingLibraries: Boolean
    get() = libraries.isEmpty() && content == ScreenState.Loading
