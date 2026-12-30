package org.evoionosp.abstrak.presentation.auth
import org.evoionosp.abstrak.domain.server.model.ServerStatus

data class AuthUiState(
    val protocol: String = "https://",
    val baseUrl: String = "",
    val username: String = "",
    val password: String = "",
    val isChecking: Boolean = false,
    val isLoggingIn: Boolean = false,
    val showLoginFields: Boolean = false,
    val serverStatus: ServerStatus? = null,
    val isBaseUrlValid: Boolean = false,
    /** The server URL the check passed for: what signing in uses. Editing the URL clears it. */
    val verifiedBaseUrl: String? = null,
    /** Android turned down local network access, which the server's check needs; null otherwise. */
    val localNetworkDenial: LocalNetworkDenial? = null,
) {
    val isConnectEnabled: Boolean
        get() = !isChecking && isBaseUrlValid

    val showInvalidBaseUrl: Boolean
        get() = baseUrl.isNotBlank() && !isBaseUrlValid
}

/**
 * The server is on the local network, and Android turned down local network access: [androidWillAsk] it again, or only
 * the app's settings grant it now.
 */
data class LocalNetworkDenial(
    val androidWillAsk: Boolean,
)
