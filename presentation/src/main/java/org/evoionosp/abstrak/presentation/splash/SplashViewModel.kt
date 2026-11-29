package org.evoionosp.abstrak.presentation.splash
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.library.model.BootstrapHomeCatalogResult
import org.evoionosp.abstrak.domain.library.usecase.BootstrapHomeCatalogUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.LogoutUserUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

@HiltViewModel
class SplashViewModel
    @Inject
    constructor(
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val logoutUserUseCase: LogoutUserUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val bootstrapHomeCatalogUseCase: BootstrapHomeCatalogUseCase,
        private val appSettingsStore: AppSettingsStore,
        private val connectivityObserver: ConnectivityObserver,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(SplashUiState())
        val uiState: StateFlow<SplashUiState> = _uiState.asStateFlow()
        private var currentSession: LoginSession? = null

        init {
            viewModelScope.launch {
                observeSessionUseCase()
                    .onEach { currentSession = it }
                    .distinctUntilChanged { old, new -> old.isSameRouting(new) }
                    .collectLatest { session ->
                        if (session == null) {
                            _uiState.update { it.copy(isLoading = false, startupDestination = StartupDestination.Auth) }
                            return@collectLatest
                        }
                        bootstrapCatalog()
                    }
            }
            viewModelScope.launch {
                observeSessionUseCase().collect { session ->
                    if (session == null) return@collect
                    _uiState.update { state ->
                        when (val destination = state.startupDestination) {
                            is StartupDestination.Home -> {
                                if (destination.session == session) {
                                    state
                                } else {
                                    state.copy(
                                        startupDestination = StartupDestination.Home(session),
                                    )
                                }
                            }

                            is StartupDestination.CatalogLoadError -> {
                                if (destination.session == session) {
                                    state
                                } else {
                                    state.copy(
                                        startupDestination = destination.copy(session = session),
                                    )
                                }
                            }

                            StartupDestination.Auth -> {
                                state
                            }
                        }
                    }
                }
            }
        }

        init {
            viewModelScope.launch {
                appSettingsStore.settings
                    .map { it.useOfflineMode }
                    .distinctUntilChanged()
                    .collect { offline -> _uiState.update { it.copy(isOfflineMode = offline) } }
            }
        }

        /**
         * Turns offline mode off and loads the catalog again: the way out of the startup error when
         * offline mode is what kept the catalog from loading (a cache cleared while it was on).
         */
        fun turnOffOfflineModeAndRetry() {
            if (currentSession == null) return
            viewModelScope.launch {
                appSettingsStore.setOfflineMode(false)
                // connectivity follows the setting a moment later; without a network, try anyway and say so
                withTimeoutOrNull(OFFLINE_MODE_SETTLE_MILLIS) { connectivityObserver.observe().first { it } }
                bootstrapCatalog()
            }
        }

        fun retryCatalogBootstrap() {
            if (currentSession == null) return
            viewModelScope.launch {
                bootstrapCatalog()
            }
        }

        fun logout() {
            viewModelScope.launch {
                logoutUserUseCase()
            }
        }

        private suspend fun bootstrapCatalog() {
            _uiState.update { it.copy(isLoading = true) }
            val activeSession =
                getValidSessionUseCase() ?: run {
                    _uiState.update { it.copy(isLoading = false) }
                    return
                }
            val bootstrapResult =
                bootstrapHomeCatalogUseCase(
                    baseUrl = activeSession.baseUrl,
                    accessToken = activeSession.accessToken,
                )
            currentCoroutineContext().ensureActive()
            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    startupDestination =
                        when (bootstrapResult) {
                            is BootstrapHomeCatalogResult.Success,
                            BootstrapHomeCatalogResult.NoLibrariesAvailable,
                            -> {
                                StartupDestination.Home(activeSession)
                            }

                            is BootstrapHomeCatalogResult.Failure -> {
                                StartupDestination.CatalogLoadError(
                                    session = activeSession,
                                    error = bootstrapResult.error,
                                )
                            }
                        },
                )
            }
        }

        private fun LoginSession?.isSameRouting(other: LoginSession?): Boolean {
            if (this == null || other == null) return this == null && other == null
            return baseUrl == other.baseUrl && username == other.username && userId == other.userId
        }

        private companion object {
            /** How long to wait for connectivity to follow offline mode turning off before trying anyway. */
            const val OFFLINE_MODE_SETTLE_MILLIS = 2_000L
        }
    }
