package org.evoionosp.abstrak.presentation.splash

data class SplashUiState(
    val startup: StartupState = StartupState.Starting,
    val isOfflineMode: Boolean = false,
    /** What the startup error screen is doing for the user: until it's done, its buttons wait. */
    val runningActions: Set<StartupAction> = emptySet(),
)

/** The startup error screen's actions. Retry and Turn off offline mode both load the catalog. */
enum class StartupAction {
    LOAD_CATALOG,
    LOG_OUT,
}
