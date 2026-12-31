package org.evoionosp.abstrak.presentation.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.auth.usecase.SignInUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
import org.evoionosp.abstrak.domain.server.usecase.CheckServerUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelPrefillTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `prefills the last used https server`() =
        runTest(dispatcher) {
            val viewModel = viewModel(lastServerUrl = "https://books.example.com")
            advanceUntilIdle()
            assertEquals("https://", viewModel.uiState.value.protocol)
            assertEquals("books.example.com", viewModel.uiState.value.baseUrl)
        }

    @Test
    fun `a prefilled server can be connected to straight away`() =
        runTest(dispatcher) {
            val viewModel = viewModel(lastServerUrl = "https://books.example.com")
            advanceUntilIdle()
            assertEquals(true, viewModel.uiState.value.isConnectEnabled)
        }

    @Test
    fun `prefills the protocol that was used last`() =
        runTest(dispatcher) {
            val viewModel = viewModel(lastServerUrl = "http://192.168.1.10:13378")
            advanceUntilIdle()
            assertEquals("http://", viewModel.uiState.value.protocol)
            assertEquals("192.168.1.10:13378", viewModel.uiState.value.baseUrl)
        }

    @Test
    fun `leaves the form empty when no server has been used yet`() =
        runTest(dispatcher) {
            val viewModel = viewModel(lastServerUrl = null)
            advanceUntilIdle()
            assertEquals("https://", viewModel.uiState.value.protocol)
            assertEquals("", viewModel.uiState.value.baseUrl)
        }

    @Test
    fun `does not overwrite a url the user already typed`() =
        runTest(dispatcher) {
            val viewModel = viewModel(lastServerUrl = "https://books.example.com")
            viewModel.onBaseUrlChange("other.example.com")
            advanceUntilIdle()
            assertEquals("other.example.com", viewModel.uiState.value.baseUrl)
        }

    @Test
    fun `splits a pasted protocol regardless of case`() =
        runTest(dispatcher) {
            val viewModel = viewModel(lastServerUrl = null)
            advanceUntilIdle()
            viewModel.onBaseUrlChange("HTTP://books.example.com")
            assertEquals("http://", viewModel.uiState.value.protocol)
            assertEquals("books.example.com", viewModel.uiState.value.baseUrl)
        }

    private fun viewModel(lastServerUrl: String?): AuthViewModel {
        val sessionStore = FakeSessionStore(initialSession = null, lastServerUrl)
        val serverRepository = UnusedServerRepository()
        val authRepository = UnusedAuthRepository()
        return AuthViewModel(
            checkServer = CheckServerUseCase(serverRepository),
            signIn = SignInUseCase(authRepository, testSaveSessionUseCase(sessionStore)),
            observeLastServerUrl = ObserveLastServerUrlUseCase(sessionStore),
            serverUrlValidator = ServerUrlValidator { it == "https://books.example.com" },
            snackbar = SnackbarController(),
            localNetworkAccess = FakeLocalNetworkAccess(),
        )
    }
}

private class UnusedServerRepository : ServerRepository {
    override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> = ServerCheckResult.Failure(ServerError.UNKNOWN)

    override suspend fun getStatus(baseUrl: String): ServerCheckResult<ServerStatus> = ServerCheckResult.Failure(ServerError.UNKNOWN)

    override suspend fun healthCheck(baseUrl: String): ServerCheckResult<Boolean> = ServerCheckResult.Failure(ServerError.UNKNOWN)
}

private class UnusedAuthRepository : AuthRepository {
    override suspend fun login(
        baseUrl: String,
        username: String,
        password: String,
    ): LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)

    override suspend fun refreshSession(
        baseUrl: String,
        refreshToken: String,
    ): LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)
}
