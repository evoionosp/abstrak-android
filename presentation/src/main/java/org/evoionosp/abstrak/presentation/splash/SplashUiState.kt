package org.evoionosp.abstrak.presentation.splash

data class SplashUiState(
    val isLoading: Boolean = true,
    val startupDestination: StartupDestination = StartupDestination.Auth,
    /** Offline mode is on: the catalog can't load from the server until it is turned off. */
    val isOfflineMode: Boolean = false,
)
