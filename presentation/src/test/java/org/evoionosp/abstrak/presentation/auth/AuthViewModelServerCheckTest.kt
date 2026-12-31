package org.evoionosp.abstrak.presentation.auth
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.auth.usecase.SignInUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
import org.evoionosp.abstrak.domain.server.usecase.CheckServerUseCase
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelServerCheckTest {
    private val dispatcher = StandardTestDispatcher()
    private val snackbar = SnackbarController()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a server that refuses or doesn't answer, the phone online, says it couldn't reach the server`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.SERVER_UNREACHABLE))
            advanceUntilIdle()
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.onBaseUrlChange("audiobooks.evoionosp.com")
            viewModel.checkLoginSetup()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(
                listOf(SnackbarMessage(UiText.Resource(R.string.error_server_unreachable), SnackbarType.ERROR)),
                messages,
            )
        }

    @Test
    fun `unresolvable server url shows the server not found error`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.SERVER_NOT_FOUND))
            advanceUntilIdle()
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.onBaseUrlChange("audiobooks.evoionosp.com")
            viewModel.checkLoginSetup()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(
                listOf(SnackbarMessage(UiText.Resource(R.string.error_server_not_found), SnackbarType.ERROR)),
                messages,
            )
        }

    @Test
    fun `whatever the server check finds wrong is said in its own words, and leaves no server checked`() =
        runTest(dispatcher) {
            val texts =
                mapOf(
                    ServerError.INVALID_BASE_URL to R.string.error_invalid_base_url,
                    ServerError.NETWORK to R.string.error_network,
                    ServerError.HTTP to R.string.error_http,
                    ServerError.PING_FAILED to R.string.error_ping_failed,
                    ServerError.HEALTHCHECK_FAILED to R.string.error_healthcheck_failed,
                    ServerError.HEALTHCHECK_UNEXPECTED to R.string.error_healthcheck_unexpected,
                    ServerError.UNKNOWN to R.string.error_unknown,
                )
            for ((error, text) in texts) {
                val viewModel = viewModel(pingResult = ServerCheckResult.Failure(error))
                advanceUntilIdle()
                viewModel.onBaseUrlChange(CHECKED_URL)
                assertEquals(error.name, listOf(errorMessage(text)), messagesOf { viewModel.checkLoginSetup() })
                assertEquals(ServerStep.NotChecked, viewModel.uiState.value.server)
            }
        }

    @Test
    fun `whatever turns a sign-in down is said in its own words, and the button comes back`() =
        runTest(dispatcher) {
            val texts =
                mapOf(
                    AuthError.INVALID_BASE_URL to R.string.error_invalid_base_url,
                    AuthError.HTTP to R.string.error_login_failed,
                    AuthError.UNEXPECTED to R.string.error_unknown,
                )
            for ((error, text) in texts) {
                val viewModel = viewModel(pingResult = ServerCheckResult.Success(true), loginResult = LoginResult.Failure(error))
                passServerCheck(viewModel)
                viewModel.onUsernameChange("user")
                viewModel.onPasswordChange("secret")
                assertEquals(error.name, listOf(errorMessage(text)), messagesOf { viewModel.login() })
                assertEquals(ServerStep.Checked(CHECKED_URL, TEST_STATUS), viewModel.uiState.value.server)
            }
        }

    @Test
    fun `a sign-in without a username or a password asks for it, and sends nothing`() =
        runTest(dispatcher) {
            val auth = RecordingAuthRepository()
            val server = ServerCheckFakeServerRepository(ServerCheckResult.Success(true), ServerCheckResult.Success(true))
            val viewModel = viewModel(server, authRepository = auth)
            passServerCheck(viewModel)
            viewModel.onUsernameChange(" ")
            viewModel.onPasswordChange("secret")
            assertEquals(listOf(errorMessage(R.string.error_username_required)), messagesOf { viewModel.login() })
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("")
            assertEquals(listOf(errorMessage(R.string.error_password_required)), messagesOf { viewModel.login() })
            assertEquals(emptyList<String>(), auth.loginUrls)
        }

    private fun errorMessage(text: Int) = SnackbarMessage(UiText.Resource(text), SnackbarType.ERROR)

    /** What the snackbar shows while [action] runs. */
    private fun TestScope.messagesOf(action: () -> Unit): List<SnackbarMessage> {
        val messages = mutableListOf<SnackbarMessage>()
        val collection = launch { snackbar.messages.collect { messages.add(it) } }
        action()
        advanceUntilIdle()
        collection.cancel()
        advanceUntilIdle()
        return messages
    }

    @Test
    fun `connect stays disabled while the server url is empty`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.UNKNOWN))
            advanceUntilIdle()
            assertEquals(false, viewModel.uiState.value.isConnectEnabled)
            viewModel.onBaseUrlChange("")
            assertEquals(false, viewModel.uiState.value.isConnectEnabled)
            viewModel.onBaseUrlChange("   ")
            assertEquals(false, viewModel.uiState.value.isConnectEnabled)
        }

    @Test
    fun `connect enables for an ip address, a host, and a full url`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.UNKNOWN))
            advanceUntilIdle()
            viewModel.onBaseUrlChange("192.168.1.10:13378")
            assertEquals(true, viewModel.uiState.value.isConnectEnabled)
            viewModel.onBaseUrlChange("audiobooks.evoionosp.com:13378")
            assertEquals(true, viewModel.uiState.value.isConnectEnabled)
            viewModel.onBaseUrlChange("http://192.168.1.10:13378")
            assertEquals(true, viewModel.uiState.value.isConnectEnabled)
            assertEquals("http://", viewModel.uiState.value.protocol)
            assertEquals("192.168.1.10:13378", viewModel.uiState.value.baseUrl)
        }

    @Test
    fun `a malformed server url disables connect and says why under the field`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.UNKNOWN))
            advanceUntilIdle()
            viewModel.onBaseUrlChange("example.com:99999")
            assertEquals(false, viewModel.uiState.value.isConnectEnabled)
            assertEquals(true, viewModel.uiState.value.showInvalidBaseUrl)
        }

    @Test
    fun `an empty server url says nothing under the field`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.UNKNOWN))
            advanceUntilIdle()
            assertEquals(false, viewModel.uiState.value.showInvalidBaseUrl)
            viewModel.onBaseUrlChange("   ")
            assertEquals(false, viewModel.uiState.value.showInvalidBaseUrl)
        }

    @Test
    fun `a server url pasted with surrounding spaces is trimmed and can connect`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.UNKNOWN))
            advanceUntilIdle()
            viewModel.onBaseUrlChange(" audiobooks.evoionosp.com ")
            assertEquals("audiobooks.evoionosp.com", viewModel.uiState.value.baseUrl)
            assertEquals(true, viewModel.uiState.value.isConnectEnabled)
            assertEquals(false, viewModel.uiState.value.showInvalidBaseUrl)
        }

    @Test
    fun `changing the protocol checks the server url again`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Failure(ServerError.UNKNOWN))
            advanceUntilIdle()
            viewModel.onBaseUrlChange("audiobooks.evoionosp.com")
            assertEquals(true, viewModel.uiState.value.isConnectEnabled)
            viewModel.onProtocolChange("http://")
            assertEquals(false, viewModel.uiState.value.isConnectEnabled)
        }

    @Test
    fun `checking with an empty url shows the required error without pinging`() =
        runTest(dispatcher) {
            val serverRepository = ServerCheckFakeServerRepository(ServerCheckResult.Failure(ServerError.UNKNOWN))
            val viewModel = viewModel(serverRepository)
            advanceUntilIdle()
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.checkLoginSetup()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(
                listOf(SnackbarMessage(UiText.Resource(R.string.error_server_url_required), SnackbarType.ERROR)),
                messages,
            )
            assertEquals(0, serverRepository.pingCalls)
        }

    @Test
    fun `checking with a malformed url shows the invalid url error without pinging`() =
        runTest(dispatcher) {
            val serverRepository = ServerCheckFakeServerRepository(ServerCheckResult.Failure(ServerError.UNKNOWN))
            val viewModel = viewModel(serverRepository)
            advanceUntilIdle()
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.onBaseUrlChange("example.com:99999")
            viewModel.checkLoginSetup()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(
                listOf(SnackbarMessage(UiText.Resource(R.string.error_invalid_base_url), SnackbarType.ERROR)),
                messages,
            )
            assertEquals(0, serverRepository.pingCalls)
        }

    @Test
    fun `successful login keeps progress visible and shows no message`() =
        runTest(dispatcher) {
            val viewModel =
                viewModel(
                    pingResult = ServerCheckResult.Success(true),
                    loginResult =
                        LoginResult.Success(
                            LoginData(accessToken = "token", refreshToken = null, userId = "u1"),
                        ),
                )
            passServerCheck(viewModel)
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("pass")
            viewModel.login()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(emptyList<SnackbarMessage>(), messages)
            assertEquals(ServerStep.Checked(CHECKED_URL, TEST_STATUS, isSigningIn = true), viewModel.uiState.value.server)
        }

    @Test
    fun `a sign-in over the last account's data that couldn't be removed stays on sign-in and says why`() =
        runTest(dispatcher) {
            val viewModel =
                viewModel(
                    pingResult = ServerCheckResult.Success(true),
                    loginResult = LoginResult.Success(LoginData(accessToken = "token", refreshToken = null, userId = "u2")),
                    catalogCleaner = { throw IllegalStateException("disk full") },
                )
            passServerCheck(viewModel)
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("pass")
            viewModel.login()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(
                listOf(SnackbarMessage(UiText.Resource(R.string.error_previous_account_data_not_cleared), SnackbarType.ERROR)),
                messages,
            )
            assertEquals(ServerStep.Checked(CHECKED_URL, TEST_STATUS), viewModel.uiState.value.server)
        }

    @Test
    fun `why the last account's data couldn't be removed is logged as a warning`() =
        runTest(dispatcher) {
            val diskFull = IllegalStateException("disk full")
            val viewModel =
                viewModel(
                    pingResult = ServerCheckResult.Success(true),
                    loginResult = LoginResult.Success(LoginData(accessToken = "token", refreshToken = null, userId = "u2")),
                    catalogCleaner = { throw diskFull },
                )
            passServerCheck(viewModel)
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("pass")
            val logged = CapturingTree().also(Timber::plant)
            try {
                viewModel.login()
                advanceUntilIdle()
                val entry = logged.entries.single { it.priority >= Log.WARN }
                assertEquals(Log.WARN, entry.priority)
                assertEquals("Removing the last account's data failed: CLEAR_CATALOG_CACHE", entry.message.lines().first())
                assertSame(diskFull, entry.throwable)
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `each error the server check or the sign-in shows leaves a breadcrumb of what it was`() =
        runTest(dispatcher) {
            ShownErrors.forgetAll()
            val logged = CapturingTree().also(Timber::plant)
            try {
                val unreachable = viewModel(pingResult = ServerCheckResult.Failure(ServerError.NETWORK))
                advanceUntilIdle()
                unreachable.onBaseUrlChange("audiobooks.evoionosp.com")
                unreachable.checkLoginSetup()
                advanceUntilIdle()
                val refused =
                    viewModel(
                        pingResult = ServerCheckResult.Success(true),
                        loginResult = LoginResult.Failure(AuthError.HTTP, code = 401),
                    )
                passServerCheck(refused)
                refused.onUsernameChange("user")
                refused.onPasswordChange("wrong")
                refused.login()
                advanceUntilIdle()
                assertEquals(
                    listOf("Showed error NETWORK on Server check", "Showed error HTTP 401 on Sign in"),
                    logged.entries.filter { it.priority == Log.INFO }.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `a sign-in the server doesn't answer says it couldn't reach the server online, and no connection offline`() =
        runTest(dispatcher) {
            val expected =
                mapOf(
                    AuthError.SERVER_UNREACHABLE to R.string.error_server_unreachable,
                    AuthError.NETWORK to R.string.error_network,
                )
            for ((error, text) in expected) {
                val viewModel = viewModel(pingResult = ServerCheckResult.Success(true), loginResult = LoginResult.Failure(error))
                passServerCheck(viewModel)
                val messages = mutableListOf<SnackbarMessage>()
                val collection = launch { snackbar.messages.collect { messages.add(it) } }
                viewModel.onUsernameChange("user")
                viewModel.onPasswordChange("secret")
                viewModel.login()
                advanceUntilIdle()
                collection.cancel()
                advanceUntilIdle()
                assertEquals(listOf(SnackbarMessage(UiText.Resource(text), SnackbarType.ERROR)), messages)
            }
        }

    @Test
    fun `failed login restores the button and shows the error`() =
        runTest(dispatcher) {
            val viewModel =
                viewModel(
                    pingResult = ServerCheckResult.Success(true),
                    loginResult = LoginResult.Failure(AuthError.HTTP),
                )
            passServerCheck(viewModel)
            val messages = mutableListOf<SnackbarMessage>()
            val collection = launch { snackbar.messages.collect { messages.add(it) } }
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("wrong")
            viewModel.login()
            advanceUntilIdle()
            collection.cancel()
            advanceUntilIdle()
            assertEquals(
                listOf(SnackbarMessage(UiText.Resource(R.string.error_login_failed), SnackbarType.ERROR)),
                messages,
            )
            assertEquals(ServerStep.Checked(CHECKED_URL, TEST_STATUS), viewModel.uiState.value.server)
        }

    private fun viewModel(
        pingResult: ServerCheckResult<Boolean>,
        loginResult: LoginResult = LoginResult.Failure(AuthError.UNEXPECTED),
        catalogCleaner: LocalCatalogCleaner = LocalCatalogCleaner { },
    ): AuthViewModel =
        viewModel(
            ServerCheckFakeServerRepository(pingResult, healthResult = ServerCheckResult.Success(true)),
            loginResult,
            catalogCleaner = catalogCleaner,
        )

    private fun TestScope.passServerCheck(viewModel: AuthViewModel) {
        advanceUntilIdle()
        viewModel.onBaseUrlChange(CHECKED_URL)
        viewModel.checkLoginSetup()
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.value.server is ServerStep.Checked)
    }

    @Test
    fun `editing the server url after it was checked hides sign-in until it's checked again`() =
        runTest(dispatcher) {
            val viewModel = viewModel(pingResult = ServerCheckResult.Success(true))
            passServerCheck(viewModel)
            viewModel.onBaseUrlChange("https://192.168.1.10:13378")
            assertEquals(ServerStep.NotChecked, viewModel.uiState.value.server)
        }

    @Test
    fun `signing in uses the url the check passed for`() =
        runTest(dispatcher) {
            val authRepository = RecordingAuthRepository()
            val viewModel =
                viewModel(
                    ServerCheckFakeServerRepository(ServerCheckResult.Success(true), ServerCheckResult.Success(true)),
                    authRepository = authRepository,
                )
            passServerCheck(viewModel)
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("pass")
            viewModel.login()
            advanceUntilIdle()
            assertEquals(listOf(CHECKED_URL), authRepository.loginUrls)
        }

    @Test
    fun `a second Log in, in the same frame or while signing in, sends no second sign-in`() =
        runTest(dispatcher) {
            val answer = CompletableDeferred<Unit>()
            val authRepository = RecordingAuthRepository(answer)
            val viewModel =
                viewModel(
                    ServerCheckFakeServerRepository(ServerCheckResult.Success(true), ServerCheckResult.Success(true)),
                    authRepository = authRepository,
                )
            passServerCheck(viewModel)
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("pass")
            viewModel.login()
            viewModel.login()
            runCurrent()
            assertEquals(ServerStep.Checked(CHECKED_URL, TEST_STATUS, isSigningIn = true), viewModel.uiState.value.server)
            viewModel.login()
            answer.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf(CHECKED_URL), authRepository.loginUrls)
        }

    @Test
    fun `changing the server, in Log in's frame or while signing in, does nothing until the sign-in ends`() =
        runTest(dispatcher) {
            val answer = CompletableDeferred<Unit>()
            val viewModel =
                viewModel(
                    ServerCheckFakeServerRepository(ServerCheckResult.Success(true), ServerCheckResult.Success(true)),
                    authRepository = RecordingAuthRepository(answer),
                )
            passServerCheck(viewModel)
            viewModel.onUsernameChange("user")
            viewModel.onPasswordChange("pass")
            viewModel.login()
            viewModel.clearServerState()
            runCurrent()
            viewModel.clearServerState()
            assertEquals(ServerStep.Checked(CHECKED_URL, TEST_STATUS, isSigningIn = true), viewModel.uiState.value.server)
            answer.complete(Unit)
            advanceUntilIdle()
            viewModel.clearServerState()
            assertEquals(ServerStep.NotChecked, viewModel.uiState.value.server)
            assertEquals("https://", viewModel.uiState.value.protocol)
            assertEquals("audiobooks.evoionosp.com", viewModel.uiState.value.baseUrl)
        }

    @Test
    fun `a check that finishes after the url changed doesn't vouch for the new one`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            val viewModel =
                viewModel(
                    ServerCheckFakeServerRepository(ServerCheckResult.Success(true), ServerCheckResult.Success(true), pingGate = gate),
                )
            advanceUntilIdle()
            viewModel.onBaseUrlChange(CHECKED_URL)
            viewModel.checkLoginSetup()
            advanceUntilIdle()
            viewModel.onBaseUrlChange("https://192.168.1.10:13378")
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(ServerStep.NotChecked, viewModel.uiState.value.server)
        }

    private fun viewModel(
        serverRepository: ServerRepository,
        loginResult: LoginResult = LoginResult.Failure(AuthError.UNEXPECTED),
        authRepository: AuthRepository = ServerCheckFakeAuthRepository(loginResult),
        catalogCleaner: LocalCatalogCleaner = LocalCatalogCleaner { },
    ): AuthViewModel {
        val sessionStore = FakeSessionStore(null)
        return AuthViewModel(
            checkServer = CheckServerUseCase(serverRepository),
            signIn = SignInUseCase(authRepository, testSaveSessionUseCase(sessionStore, catalogCleaner)),
            observeLastServerUrl = ObserveLastServerUrlUseCase(sessionStore),
            serverUrlValidator = ServerUrlValidator { it in VALID_URLS },
            snackbar = snackbar,
            localNetworkAccess = FakeLocalNetworkAccess(),
        )
    }
}

/** What the validator accepts in these tests; URL parsing itself is tested in the data layer. */
private val VALID_URLS =
    setOf(
        "https://audiobooks.evoionosp.com",
        "https://audiobooks.evoionosp.com:13378",
        "https://192.168.1.10:13378",
        "http://192.168.1.10:13378",
    )

private class ServerCheckFakeServerRepository(
    private val pingResult: ServerCheckResult<Boolean>,
    private val healthResult: ServerCheckResult<Boolean> = ServerCheckResult.Failure(ServerError.UNKNOWN),
    private val pingGate: CompletableDeferred<Unit>? = null,
) : ServerRepository {
    var pingCalls = 0

    override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> {
        pingCalls += 1
        pingGate?.await()
        return pingResult
    }

    override suspend fun getStatus(baseUrl: String): ServerCheckResult<ServerStatus> =
        if (pingResult ==
            ServerCheckResult.Success(true)
        ) {
            ServerCheckResult.Success(TEST_STATUS)
        } else {
            ServerCheckResult.Failure(ServerError.UNKNOWN)
        }

    override suspend fun healthCheck(baseUrl: String): ServerCheckResult<Boolean> = healthResult
}

private class ServerCheckFakeAuthRepository(
    private val loginResult: LoginResult,
) : AuthRepository {
    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult = loginResult

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)
}

private const val CHECKED_URL = "https://audiobooks.evoionosp.com"

private val TEST_STATUS =
    ServerStatus(
        app = "audiobookshelf",
        serverVersion = "2.20.0",
        language = "en-us",
        authLoginCustomMessage = "",
    )

/** Answers each sign-in once [answer] completes, if given; until then the request is out. */
private class RecordingAuthRepository(
    private val answer: CompletableDeferred<Unit>? = null,
) : AuthRepository {
    val loginUrls = mutableListOf<String>()

    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult {
        loginUrls += baseUrl
        answer?.await()
        return LoginResult.Failure(AuthError.HTTP)
    }

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)
}
