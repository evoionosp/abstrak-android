package org.evoionosp.abstrak.presentation.auth
import org.evoionosp.abstrak.domain.server.model.ServerStatus

data class AuthUiState(
    val protocol: String = "https://",
    val baseUrl: String = "",
    val isBaseUrlValid: Boolean = false,
    val username: String = "",
    val password: String = "",
    val server: ServerStep = ServerStep.NotChecked,
) {
    val isChecking: Boolean
        get() = server == ServerStep.Checking

    val isConnectEnabled: Boolean
        get() = !isChecking && isBaseUrlValid

    val showInvalidBaseUrl: Boolean
        get() = baseUrl.isNotBlank() && !isBaseUrlValid
}

/** How far connecting to the server has come. Editing its URL starts over. */
sealed interface ServerStep {
    data object NotChecked : ServerStep

    data object Checking : ServerStep

    /**
     * The server is on the local network, and Android turned down local network access, which the check needs:
     * [androidWillAsk] it again, or only the app's settings grant it now.
     */
    data class LocalNetworkDenied(
        val androidWillAsk: Boolean,
    ) : ServerStep

    /** The check passed for [baseUrl]: that's what signing in uses. */
    data class Checked(
        val baseUrl: String,
        val status: ServerStatus,
        val isSigningIn: Boolean = false,
    ) : ServerStep
}
