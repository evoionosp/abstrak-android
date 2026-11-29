package org.evoionosp.abstrak.presentation.auth
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.usecase.LoginUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.usecase.ServerHealthCheckUseCase
import org.evoionosp.abstrak.domain.server.usecase.ServerPingUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController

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
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(AuthUiState())
        val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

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

        /**
         * Applies [change] to the server URL. A check made for another URL doesn't vouch for this one:
         * a different URL stops a check still running and hides the sign-in fields until it's checked.
         */
        private fun changeUrl(change: (AuthUiState) -> AuthUiState) {
            var urlChanged = false
            _uiState.update { before ->
                val after = change(before).withUrlValidity()
                // update may run this more than once, so it only computes; the check stops below
                urlChanged = after.protocol + after.baseUrl != before.protocol + before.baseUrl
                if (urlChanged) {
                    after.copy(isChecking = false, showLoginFields = false, serverStatus = null, verifiedBaseUrl = null)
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
                setLoginSetupError(R.string.error_server_url_required)
                return
            }
            if (!serverUrlValidator.isValidServerUrl(baseUrl)) {
                setLoginSetupError(R.string.error_invalid_base_url)
                return
            }
            checkJob?.cancel()
            checkJob =
                viewModelScope.launch {
                    _uiState.update { it.copy(isChecking = true) }
                    when (val checkResult = serverPingUseCase(baseUrl)) {
                        is ServerCheckResult.Failure -> {
                            setLoginSetupError(toLoginCheckErrorRes(checkResult.error))
                        }

                        is ServerCheckResult.Success -> {
                            when (val healthResult = serverHealthCheckUseCase(baseUrl)) {
                                is ServerCheckResult.Failure -> {
                                    setLoginSetupError(toLoginCheckErrorRes(healthResult.error))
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
                                        setLoginSetupError(R.string.error_healthcheck_failed)
                                    }
                                }
                            }
                        }
                    }
                }
        }

        fun login() {
            val currentState = _uiState.value
            if (currentState.username.isBlank()) {
                setLoginError(R.string.error_username_required)
                return
            }
            if (currentState.password.isBlank()) {
                setLoginError(R.string.error_password_required)
                return
            }
            // the URL the server check passed for, never one typed since
            val baseUrl = currentState.verifiedBaseUrl ?: return
            viewModelScope.launch {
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
                            setLoginError(R.string.error_login_failed)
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
                        if (saved == null) setLoginError(R.string.error_previous_account_data_not_cleared)
                    }

                    is LoginResult.Failure -> {
                        setLoginError(toAuthErrorRes(result.error))
                    }
                }
            }
        }

        fun clearServerState() {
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

        private fun setLoginSetupError(messageResId: Int) {
            _uiState.update {
                it.copy(
                    isChecking = false,
                    isLoggingIn = false,
                    showLoginFields = false,
                )
            }
            emitMessage(messageResId)
        }

        private fun setLoginError(messageResId: Int) {
            _uiState.update {
                it.copy(
                    isChecking = false,
                    isLoggingIn = false,
                )
            }
            emitMessage(messageResId)
        }

        private fun emitMessage(messageResId: Int) {
            snackbar.error(messageResId)
        }

        private fun toLoginCheckErrorRes(error: ServerError): Int =
            when (error) {
                ServerError.INVALID_BASE_URL -> R.string.error_invalid_base_url
                ServerError.NETWORK -> R.string.error_network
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
                AuthError.HTTP -> R.string.error_login_failed
                AuthError.UNEXPECTED -> R.string.error_unknown
            }

        companion object {
            const val HTTPS_PROTOCOL = "https://"
            const val HTTP_PROTOCOL = "http://"
        }
    }
