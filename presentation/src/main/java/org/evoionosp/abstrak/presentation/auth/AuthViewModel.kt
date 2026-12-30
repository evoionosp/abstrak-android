package org.evoionosp.abstrak.presentation.auth
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.usecase.LoginUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.usecase.ServerHealthCheckUseCase
import org.evoionosp.abstrak.domain.server.usecase.ServerPingUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionResult
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAnswer
import org.evoionosp.abstrak.presentation.ui.localnetwork.forgetStaleWontAsk
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import timber.log.Timber

@HiltViewModel
class AuthViewModel
    @Inject
    constructor(
        private val serverPingUseCase: ServerPingUseCase,
        private val serverHealthCheckUseCase: ServerHealthCheckUseCase,
        private val loginUseCase: LoginUseCase,
        private val saveSessionUseCase: SaveSessionUseCase,
        private val observeLastServerUrlUseCase: ObserveLastServerUrlUseCase,
        private val serverUrlValidator: ServerUrlValidator,
        private val snackbar: SnackbarController,
        private val localNetworkAccess: LocalNetworkAccess,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(AuthUiState())
        val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()
        private val actions = InFlightActions<Work>(viewModelScope)
        private val _localNetworkDialogs = Channel<Unit>(Channel.BUFFERED)

        /** Each ask for Android's local network dialog, which the server's check waits on. */
        val localNetworkDialogs: Flow<Unit> = _localNetworkDialogs.receiveAsFlow()
        private val _appSettingsRequests = Channel<Unit>(Channel.CONFLATED)

        /** Each time the app's settings open on their own: Android turned the ask down without its dialog. */
        val appSettingsRequests: Flow<Unit> = _appSettingsRequests.receiveAsFlow()
        private var pendingLocalNetworkAnswer: CompletableDeferred<LocalNetworkAnswer>? = null

        init {
            viewModelScope.launch {
                val lastServerUrl = observeLastServerUrlUseCase().first()
                if (lastServerUrl.isNullOrBlank()) return@launch
                val (protocol, host) = splitProtocol(lastServerUrl)
                _uiState.update { state ->
                    if (state.baseUrl.isNotBlank()) {
                        state
                    } else {
                        state.copy(protocol = protocol, baseUrl = host).withUrlValidity()
                    }
                }
            }
        }

        fun onProtocolChange(value: String) {
            changeUrl { it.copy(protocol = value) }
        }

        fun onBaseUrlChange(value: String) {
            val trimmedValue = value.trim()
            val (newProtocol, newBaseUrl) =
                when {
                    trimmedValue.startsWith("https://", ignoreCase = true) ||
                        trimmedValue.startsWith(
                            "http://",
                            ignoreCase = true,
                        ) -> splitProtocol(trimmedValue)

                    else -> _uiState.value.protocol to trimmedValue
                }
            changeUrl { it.copy(protocol = newProtocol, baseUrl = newBaseUrl) }
        }

        /** A different URL stops a running check and hides the sign-in fields until that URL is checked. */
        private fun changeUrl(change: (AuthUiState) -> AuthUiState) {
            var urlChanged = false
            _uiState.update { before ->
                val after = change(before).withUrlValidity()
                // update may run this more than once, so it only computes; the check stops below
                urlChanged = after.protocol + after.baseUrl != before.protocol + before.baseUrl
                if (urlChanged) {
                    after.copy(
                        isChecking = false,
                        showLoginFields = false,
                        serverStatus = null,
                        verifiedBaseUrl = null,
                        localNetworkDenial = null,
                    )
                } else {
                    after
                }
            }
            if (urlChanged) checkJob?.cancel()
        }

        private fun AuthUiState.withUrlValidity(): AuthUiState =
            copy(isBaseUrlValid = serverUrlValidator.isValidServerUrl(protocol + baseUrl))

        private fun splitProtocol(url: String): Pair<String, String> {
            val trimmed = url.trim()
            return when {
                trimmed.startsWith(HTTPS_PROTOCOL, ignoreCase = true) -> {
                    HTTPS_PROTOCOL to trimmed.drop(HTTPS_PROTOCOL.length)
                }

                trimmed.startsWith(HTTP_PROTOCOL, ignoreCase = true) -> {
                    HTTP_PROTOCOL to trimmed.drop(HTTP_PROTOCOL.length)
                }

                else -> {
                    _uiState.value.protocol to trimmed
                }
            }
        }

        fun onUsernameChange(value: String) {
            _uiState.update { it.copy(username = value) }
        }

        fun onPasswordChange(value: String) {
            _uiState.update { it.copy(password = value) }
        }

        private var checkJob: Job? = null

        private fun getBaseUrl(): String = (_uiState.value.protocol + _uiState.value.baseUrl).trim()

        fun checkLoginSetup() {
            val baseUrl = getBaseUrl()
            if (_uiState.value.baseUrl.isBlank()) {
                setLoginSetupError(R.string.error_server_url_required, "URL_REQUIRED")
                return
            }
            if (!serverUrlValidator.isValidServerUrl(baseUrl)) {
                setLoginSetupError(R.string.error_invalid_base_url, "INVALID_URL")
                return
            }
            checkJob?.cancel()
            checkJob =
                viewModelScope.launch {
                    _uiState.update { it.copy(isChecking = true, localNetworkDenial = null) }
                    checkServer(baseUrl, mayAsk = true)
                }
        }

        /**
         * Pings the server and checks its health. When Android holds the check back for the want of local network
         * access, asks with its dialog first ([mayAsk]), and carries on at once if it's granted.
         */
        private suspend fun checkServer(
            baseUrl: String,
            mayAsk: Boolean,
        ) {
            when (val checkResult = serverPingUseCase(baseUrl)) {
                is ServerCheckResult.Failure -> {
                    onCheckFailed(checkResult, baseUrl, mayAsk)
                }

                is ServerCheckResult.Success -> {
                    when (val healthResult = serverHealthCheckUseCase(baseUrl)) {
                        is ServerCheckResult.Failure -> {
                            onCheckFailed(healthResult, baseUrl, mayAsk)
                        }

                        is ServerCheckResult.Success -> {
                            if (healthResult.data) {
                                _uiState.update {
                                    it.copy(
                                        isChecking = false,
                                        showLoginFields = true,
                                        serverStatus = checkResult.data,
                                        verifiedBaseUrl = baseUrl,
                                    )
                                }
                            } else {
                                setLoginSetupError(R.string.error_healthcheck_failed, "HEALTHCHECK_FAILED")
                            }
                        }
                    }
                }
            }
        }

        private suspend fun onCheckFailed(
            failure: ServerCheckResult.Failure,
            baseUrl: String,
            mayAsk: Boolean,
        ) {
            if (failure.error != ServerError.LOCAL_NETWORK_ACCESS || !mayAsk) {
                setLoginSetupError(toLoginCheckErrorRes(failure.error), failure.kind())
                return
            }
            // Android won't show its dialog again: only the app's settings grant access
            if (localNetworkAccess.androidWontAsk.first()) {
                showLocalNetworkDenial(failure, androidWillAsk = false)
                return
            }
            val answer = askForLocalNetworkAccess()
            if (answer.granted) {
                checkServer(baseUrl, mayAsk = false)
                return
            }
            localNetworkAccess.setAndroidWontAsk(!answer.willAskAgain)
            showLocalNetworkDenial(failure, answer.willAskAgain)
            // Android turned the ask down itself: its settings, on that same tap
            if (answer.answeredWithoutDialog) _appSettingsRequests.send(Unit)
        }

        private fun showLocalNetworkDenial(
            failure: ServerCheckResult.Failure,
            androidWillAsk: Boolean,
        ) {
            ShownErrors.warning(failure.kind(), "Server check")
            _uiState.update {
                it.copy(isChecking = false, localNetworkDenial = LocalNetworkDenial(androidWillAsk = androidWillAsk))
            }
        }

        /** Asks Android for local network access, one dialog at a time, and waits for its answer. */
        private suspend fun askForLocalNetworkAccess(): LocalNetworkAnswer {
            pendingLocalNetworkAnswer?.let { return it.await() }
            val answer = CompletableDeferred<LocalNetworkAnswer>().also { pendingLocalNetworkAnswer = it }
            actions.launch(Work.LOCAL_NETWORK_ACCESS) {
                _localNetworkDialogs.send(Unit)
                answer.await()
            }
            return answer.await()
        }

        /** Android answered its local network dialog. */
        fun onLocalNetworkAnswer(answer: LocalNetworkAnswer) {
            localNetworkAccess.recheck()
            pendingLocalNetworkAnswer?.complete(answer)
            pendingLocalNetworkAnswer = null
        }

        /**
         * The screen is back: access granted meanwhile, in the app's settings, carries on with the check it held back,
         * and a "won't ask" kept from before is forgotten once [androidWouldAsk] again.
         */
        fun onResumed(androidWouldAsk: Boolean = false) {
            localNetworkAccess.recheck()
            if (androidWouldAsk) viewModelScope.launch { localNetworkAccess.forgetStaleWontAsk() }
            if (_uiState.value.localNetworkDenial != null && localNetworkAccess.granted.value) checkLoginSetup()
        }

        fun login() {
            val currentState = _uiState.value
            if (currentState.username.isBlank()) {
                setLoginError(R.string.error_username_required, "USERNAME_REQUIRED")
                return
            }
            if (currentState.password.isBlank()) {
                setLoginError(R.string.error_password_required, "PASSWORD_REQUIRED")
                return
            }
            // the URL the server check passed for, never one typed since
            val baseUrl = currentState.verifiedBaseUrl ?: return
            // a second sign-in would replace the first's session while its catalog loads
            actions.launch(Work.SIGN_IN) {
                _uiState.update { it.copy(isLoggingIn = true) }
                when (
                    val result =
                        loginUseCase(
                            baseUrl = baseUrl,
                            username = currentState.username.trim(),
                            password = currentState.password,
                        )
                ) {
                    is LoginResult.Success -> {
                        val accessToken =
                            result.data.accessToken
                                ?.trim()
                                .orEmpty()
                        if (accessToken.isBlank()) {
                            setLoginError(R.string.error_login_failed, "NO_TOKEN")
                            return@launch
                        }
                        val saved =
                            saveSessionUseCase(
                                LoginSession(
                                    accessToken = accessToken,
                                    refreshToken = result.data.refreshToken?.trim(),
                                    userId = result.data.userId?.trim(),
                                    username = currentState.username.trim(),
                                    baseUrl = baseUrl,
                                ),
                            )
                        // the last account's data is still on the device: this one can't open over it
                        if (saved is SaveSessionResult.AccountDataNotCleared) {
                            saved.failures.forEach {
                                Timber.w(it.cause, "Removing the last account's data failed: %s", it.step)
                            }
                            setLoginError(R.string.error_previous_account_data_not_cleared, "ACCOUNT_DATA_NOT_CLEARED")
                        }
                    }

                    is LoginResult.Failure -> {
                        setLoginError(toAuthErrorRes(result.error), kindOf(result.error.name, result.code))
                    }
                }
            }
        }

        fun clearServerState() {
            // the server can't change under a sign-in, even from a tap in Log in's own frame
            if (Work.SIGN_IN in actions.running.value) return
            _uiState.update {
                it.copy(
                    isChecking = false,
                    isLoggingIn = false,
                    showLoginFields = false,
                    serverStatus = null,
                    verifiedBaseUrl = null,
                )
            }
        }

        private fun setLoginSetupError(
            messageResId: Int,
            kind: String,
        ) {
            _uiState.update {
                it.copy(
                    isChecking = false,
                    isLoggingIn = false,
                    showLoginFields = false,
                )
            }
            ShownErrors.error(kind, "Server check")
            emitMessage(messageResId)
        }

        private fun setLoginError(
            messageResId: Int,
            kind: String,
        ) {
            _uiState.update {
                it.copy(
                    isChecking = false,
                    isLoggingIn = false,
                )
            }
            ShownErrors.error(kind, "Sign in")
            emitMessage(messageResId)
        }

        private fun ServerCheckResult.Failure.kind(): String = kindOf(error.name, code)

        private fun kindOf(
            error: String,
            code: Int?,
        ): String = if (code == null) error else "$error $code"

        private fun emitMessage(messageResId: Int) {
            snackbar.error(messageResId)
        }

        private fun toLoginCheckErrorRes(error: ServerError): Int =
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

        private fun toAuthErrorRes(error: AuthError): Int =
            when (error) {
                AuthError.INVALID_BASE_URL -> R.string.error_invalid_base_url
                AuthError.NETWORK -> R.string.error_network
                AuthError.SERVER_UNREACHABLE -> R.string.error_server_unreachable
                AuthError.HTTP -> R.string.error_login_failed
                AuthError.UNEXPECTED -> R.string.error_unknown
            }

        private enum class Work {
            SIGN_IN,
            LOCAL_NETWORK_ACCESS,
        }

        companion object {
            const val HTTPS_PROTOCOL = "https://"
            const val HTTP_PROTOCOL = "http://"
        }
    }
