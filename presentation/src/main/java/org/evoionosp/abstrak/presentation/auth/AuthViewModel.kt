package org.evoionosp.abstrak.presentation.auth
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.usecase.SignInResult
import org.evoionosp.abstrak.domain.auth.usecase.SignInUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.usecase.CheckServerUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAnswer
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAsk
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import timber.log.Timber

@HiltViewModel
class AuthViewModel
    @Inject
    constructor(
        private val checkServer: CheckServerUseCase,
        private val signIn: SignInUseCase,
        private val observeLastServerUrl: ObserveLastServerUrlUseCase,
        private val serverUrlValidator: ServerUrlValidator,
        private val snackbar: SnackbarController,
        private val localNetworkAccess: LocalNetworkAccess,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(AuthUiState())
        val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()
        private val actions = InFlightActions<Work>(viewModelScope)
        private var checkJob: Job? = null
        private val localNetworkAsk = LocalNetworkAsk(localNetworkAccess, viewModelScope)

        /** Each ask for Android's local network dialog, which the server's check waits on. */
        val localNetworkDialogs: Flow<Unit> = localNetworkAsk.dialogs

        /** Each time the app's settings open on their own: Android turned the ask down without its dialog. */
        val appSettingsRequests: Flow<Unit> = localNetworkAsk.settingsRequests

        init {
            viewModelScope.launch {
                val lastServerUrl = observeLastServerUrl().first()
                if (lastServerUrl.isNullOrBlank() || _uiState.value.baseUrl.isNotBlank()) return@launch
                onBaseUrlChange(lastServerUrl)
            }
        }

        fun onProtocolChange(value: String) = changeUrl(value, _uiState.value.baseUrl)

        /** A protocol typed or pasted with the address picks that protocol. */
        fun onBaseUrlChange(value: String) {
            val address = value.trim()
            val protocol = PROTOCOLS.firstOrNull { address.startsWith(it, ignoreCase = true) }
            changeUrl(protocol ?: _uiState.value.protocol, address.drop(protocol.orEmpty().length))
        }

        /** A different URL stops a running check and hides the sign-in fields until that URL is checked. */
        private fun changeUrl(
            protocol: String,
            baseUrl: String,
        ) {
            val url = protocol + baseUrl
            val isSameUrl = url == enteredUrl()
            if (!isSameUrl) checkJob?.cancel()
            _uiState.update {
                it.copy(
                    protocol = protocol,
                    baseUrl = baseUrl,
                    isBaseUrlValid = serverUrlValidator.isValidServerUrl(url),
                    server = if (isSameUrl) it.server else ServerStep.NotChecked,
                )
            }
        }

        private fun enteredUrl(): String = _uiState.value.protocol + _uiState.value.baseUrl

        fun onUsernameChange(value: String) {
            _uiState.update { it.copy(username = value) }
        }

        fun onPasswordChange(value: String) {
            _uiState.update { it.copy(password = value) }
        }

        fun checkLoginSetup() {
            val baseUrl = enteredUrl()
            if (_uiState.value.baseUrl.isBlank()) {
                failCheck(R.string.error_server_url_required, "URL_REQUIRED")
                return
            }
            if (!serverUrlValidator.isValidServerUrl(baseUrl)) {
                failCheck(R.string.error_invalid_base_url, "INVALID_URL")
                return
            }
            checkJob?.cancel()
            checkJob =
                viewModelScope.launch {
                    setServer(ServerStep.Checking)
                    var result = checkServer(baseUrl)
                    // held back for the want of local network access: once that's granted, the check carries on
                    if (result is ServerCheckResult.Failure && result.error == ServerError.LOCAL_NETWORK_ACCESS) {
                        if (!getLocalNetworkAccess()) return@launch
                        result = checkServer(baseUrl)
                    }
                    when (result) {
                        is ServerCheckResult.Success -> {
                            setServer(ServerStep.Checked(baseUrl, result.data))
                        }

                        is ServerCheckResult.Failure -> {
                            failCheck(
                                messageOf(result.error),
                                kindOf(result.error, result.code),
                            )
                        }
                    }
                }
        }

        /** Asks Android for local network access; without it, the screen says why the check stopped. */
        private suspend fun getLocalNetworkAccess(): Boolean {
            // Android won't show its dialog again: only the app's settings grant access
            if (localNetworkAccess.androidWontAsk.first()) {
                denyLocalNetwork(androidWillAsk = false)
                return false
            }
            val answer = localNetworkAsk.ask()
            if (answer.granted) return true
            denyLocalNetwork(answer.willAskAgain)
            // Android turned the ask down itself: its settings, on that same tap
            if (answer.answeredWithoutDialog) localNetworkAsk.openSettings()
            return false
        }

        private fun denyLocalNetwork(androidWillAsk: Boolean) {
            ShownErrors.warning(ServerError.LOCAL_NETWORK_ACCESS.name, CHECK)
            setServer(ServerStep.LocalNetworkDenied(androidWillAsk))
        }

        fun onLocalNetworkAnswer(answer: LocalNetworkAnswer) = localNetworkAsk.onAnswer(answer)

        /** The screen is back: access granted meanwhile, in the app's settings, carries on with the check it held back. */
        fun onResumed(androidWouldAsk: Boolean = false) {
            localNetworkAsk.onResumed(androidWouldAsk)
            val wasDenied = _uiState.value.server is ServerStep.LocalNetworkDenied
            if (wasDenied && localNetworkAccess.granted.value) checkLoginSetup()
        }

        fun login() {
            val state = _uiState.value
            if (state.username.isBlank()) {
                failSignIn(R.string.error_username_required, "USERNAME_REQUIRED")
                return
            }
            if (state.password.isBlank()) {
                failSignIn(R.string.error_password_required, "PASSWORD_REQUIRED")
                return
            }
            // the URL the server check passed for, never one typed since
            val server = state.server as? ServerStep.Checked ?: return
            // a second sign-in would replace the first's session while its catalog loads
            actions.launch(Work.SIGN_IN) {
                setServer(server.copy(isSigningIn = true))
                when (val result = signIn(server.baseUrl, state.username, state.password)) {
                    // the progress stays until the app leaves this screen
                    SignInResult.SignedIn -> {
                        Unit
                    }

                    SignInResult.NoToken -> {
                        failSignIn(R.string.error_login_failed, "NO_TOKEN")
                    }

                    is SignInResult.Failed -> {
                        failSignIn(messageOf(result.error), kindOf(result.error, result.code))
                    }

                    is SignInResult.AccountDataNotCleared -> {
                        result.failures.forEach {
                            Timber.w(it.cause, "Removing the last account's data failed: %s", it.step)
                        }
                        failSignIn(R.string.error_previous_account_data_not_cleared, "ACCOUNT_DATA_NOT_CLEARED")
                    }
                }
            }
        }

        fun clearServerState() {
            // the server can't change under a sign-in, even from a tap in Log in's own frame
            if (Work.SIGN_IN in actions.running.value) return
            setServer(ServerStep.NotChecked)
        }

        private fun setServer(server: ServerStep) = _uiState.update { it.copy(server = server) }

        private fun failCheck(
            messageResId: Int,
            kind: String,
        ) {
            setServer(ServerStep.NotChecked)
            ShownErrors.error(kind, CHECK)
            snackbar.error(messageResId)
        }

        private fun failSignIn(
            messageResId: Int,
            kind: String,
        ) {
            val server = _uiState.value.server
            if (server is ServerStep.Checked) setServer(server.copy(isSigningIn = false))
            ShownErrors.error(kind, "Sign in")
            snackbar.error(messageResId)
        }

        private fun kindOf(
            error: Enum<*>,
            code: Int?,
        ): String = if (code == null) error.name else "${error.name} $code"

        private fun messageOf(error: ServerError): Int =
            when (error) {
                ServerError.INVALID_BASE_URL -> R.string.error_invalid_base_url
                ServerError.NETWORK -> R.string.error_network
                ServerError.SERVER_UNREACHABLE -> R.string.error_server_unreachable
                ServerError.LOCAL_NETWORK_ACCESS -> R.string.local_network_needed
                ServerError.SERVER_NOT_FOUND -> R.string.error_server_not_found
                ServerError.HTTP -> R.string.error_http
                ServerError.PING_FAILED -> R.string.error_ping_failed
                ServerError.HEALTHCHECK_FAILED -> R.string.error_healthcheck_failed
                ServerError.HEALTHCHECK_UNEXPECTED -> R.string.error_healthcheck_unexpected
                ServerError.UNKNOWN -> R.string.error_unknown
            }

        private fun messageOf(error: AuthError): Int =
            when (error) {
                AuthError.INVALID_BASE_URL -> R.string.error_invalid_base_url
                AuthError.NETWORK -> R.string.error_network
                AuthError.SERVER_UNREACHABLE -> R.string.error_server_unreachable
                AuthError.HTTP -> R.string.error_login_failed
                AuthError.UNEXPECTED -> R.string.error_unknown
            }

        private enum class Work {
            SIGN_IN,
        }

        private companion object {
            val PROTOCOLS = listOf("https://", "http://")

            /** The server check in the breadcrumbs. */
            const val CHECK = "Server check"
        }
    }
