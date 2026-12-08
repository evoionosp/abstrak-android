package org.evoionosp.abstrak.presentation.splash
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.session.LoginSession

/** The longest the splash waits for what the first screen draws, all of it read from the device. */
internal const val STARTUP_BUDGET_MILLIS = 3_000L

/** Where the app is in starting up. The system splash stays up while it's [Starting]. */
sealed interface StartupState {
    /** Reading what the first screen draws, from the device alone: never the network, never a token refresh. */
    data object Starting : StartupState

    data object SignedOut : StartupState

    /** Home, its shelves read from the device, or in its Loading state when that took longer than the budget. */
    data class Ready(
        val session: LoginSession,
    ) : StartupState

    /** No library on the device, and none can load now: the user has to act (retry, turn off offline mode, log out). */
    data class CatalogLoadError(
        val session: LoginSession,
        val error: CatalogError,
    ) : StartupState
}
