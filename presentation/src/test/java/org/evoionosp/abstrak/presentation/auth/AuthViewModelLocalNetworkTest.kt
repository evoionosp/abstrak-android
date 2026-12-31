package org.evoionosp.abstrak.presentation.auth
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.usecase.SignInUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
import org.evoionosp.abstrak.domain.server.usecase.CheckServerUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAnswer
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import timber.log.Timber

/**
 * The server check against a server on the local network, on Android 17, without local network access: it asks Android
 * first, carries on at once when allowed, and says why when not.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelLocalNetworkTest {
    private val dispatcher = StandardTestDispatcher()
    private val snackbar = SnackbarController()
    private val access = FakeLocalNetworkAccess(granted = false)
    private val server = LocalNetworkServerRepository(access)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `checking a server on the local network asks Android first, and shows no error`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            assertEquals(1, screen.dialogs.size)
            assertTrue(screen.viewModel.uiState.value.isChecking)
            assertFalse(screen.viewModel.uiState.value.server is ServerStep.Checked)
            assertFalse(screen.viewModel.uiState.value.server is ServerStep.LocalNetworkDenied)
            assertEquals(emptyList<SnackbarMessage>(), screen.messages)
        }

    @Test
    fun `allowed, the check carries on at once and the sign-in fields show`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            access.permission = true
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = true, wouldAskBefore = false, willAskAgain = false))
            advanceUntilIdle()
            val state = screen.viewModel.uiState.value
            assertTrue(state.server is ServerStep.Checked)
            assertEquals(LOCAL_URL, (state.server as ServerStep.Checked).baseUrl)
            assertFalse(state.isChecking)
            assertTrue(access.granted.value)
            assertEquals(1, screen.dialogs.size)
            assertEquals(emptyList<SnackbarMessage>(), screen.messages)
        }

    @Test
    fun `denied, the screen says why and Ask again asks Android again`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = true))
            advanceUntilIdle()
            val state = screen.viewModel.uiState.value
            assertEquals(ServerStep.LocalNetworkDenied(androidWillAsk = true), state.server)
            assertFalse(state.isChecking)
            assertFalse(state.server is ServerStep.Checked)
            assertEquals(emptyList<SnackbarMessage>(), screen.messages)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            assertEquals(2, screen.dialogs.size)
            assertFalse(screen.viewModel.uiState.value.server is ServerStep.LocalNetworkDenied)
        }

    @Test
    fun `denied for good, the screen offers the app's settings, and access granted there carries on`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = true, willAskAgain = false))
            advanceUntilIdle()
            assertEquals(ServerStep.LocalNetworkDenied(androidWillAsk = false), screen.viewModel.uiState.value.server)
            // back from the settings, without access: the explanation stays
            screen.viewModel.onResumed()
            advanceUntilIdle()
            assertEquals(ServerStep.LocalNetworkDenied(androidWillAsk = false), screen.viewModel.uiState.value.server)
            access.permission = true
            screen.viewModel.onResumed()
            advanceUntilIdle()
            assertFalse(screen.viewModel.uiState.value.server is ServerStep.LocalNetworkDenied)
            assertTrue(screen.viewModel.uiState.value.server is ServerStep.Checked)
            assertEquals(1, screen.dialogs.size)
        }

    @Test
    fun `back on the sign-in screen, a won't-ask kept from before is forgotten once Android would ask again`() =
        runTest(dispatcher) {
            val screen = screen()
            access.setAndroidWontAsk(true)
            advanceUntilIdle()
            screen.viewModel.onResumed(androidWouldAsk = true)
            advanceUntilIdle()
            assertFalse(access.androidWontAsk.first())
        }

    @Test
    fun `a second no is kept, so after a restart the check offers the app's settings without asking`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = true, willAskAgain = false))
            advanceUntilIdle()
            assertTrue(access.androidWontAsk.first())
            val afterRestart = screen()
            afterRestart.viewModel.onBaseUrlChange(LOCAL_URL)
            afterRestart.viewModel.checkLoginSetup()
            advanceUntilIdle()
            assertEquals(0, afterRestart.dialogs.size)
            assertEquals(ServerStep.LocalNetworkDenied(androidWillAsk = false), afterRestart.viewModel.uiState.value.server)
            assertFalse(afterRestart.viewModel.uiState.value.isChecking)
        }

    @Test
    fun `in the permanently denied state, the check shows Open settings at once, and access granted there carries on`() =
        runTest(dispatcher) {
            access.setAndroidWontAsk(true)
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            assertEquals(0, screen.dialogs.size)
            assertEquals(ServerStep.LocalNetworkDenied(androidWillAsk = false), screen.viewModel.uiState.value.server)
            access.permission = true
            screen.viewModel.onResumed()
            advanceUntilIdle()
            assertTrue(screen.viewModel.uiState.value.server is ServerStep.Checked)
            assertFalse(access.androidWontAsk.first())
        }

    @Test
    fun `Android turning the ask down without its dialog opens the app's settings on that same tap`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.onLocalNetworkAnswer(
                LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = false, answeredWithoutDialog = true),
            )
            advanceUntilIdle()
            assertEquals(1, screen.appSettingsRequests.size)
            assertEquals(ServerStep.LocalNetworkDenied(androidWillAsk = false), screen.viewModel.uiState.value.server)
            assertTrue(access.androidWontAsk.first())
        }

    @Test
    fun `a server that isn't on the local network never asks`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(PUBLIC_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            assertEquals(0, screen.dialogs.size)
            assertTrue(screen.viewModel.uiState.value.server is ServerStep.Checked)
        }

    @Test
    fun `a check asked for again while Android's dialog is up asks no second time`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            assertEquals(1, screen.dialogs.size)
            access.permission = true
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = true, wouldAskBefore = false, willAskAgain = false))
            advanceUntilIdle()
            assertTrue(screen.viewModel.uiState.value.server is ServerStep.Checked)
        }

    @Test
    fun `another server address puts the explanation away`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = true))
            advanceUntilIdle()
            screen.viewModel.onBaseUrlChange(PUBLIC_URL)
            assertFalse(screen.viewModel.uiState.value.server is ServerStep.LocalNetworkDenied)
        }

    @Test
    fun `a no for good is kept though the server address changed while Android's dialog was up`() =
        runTest(dispatcher) {
            val screen = screen()
            screen.viewModel.onBaseUrlChange(LOCAL_URL)
            screen.viewModel.checkLoginSetup()
            advanceUntilIdle()
            screen.viewModel.onBaseUrlChange(PUBLIC_URL)
            screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = true, willAskAgain = false))
            advanceUntilIdle()
            assertTrue(access.androidWontAsk.first())
            assertEquals(ServerStep.NotChecked, screen.viewModel.uiState.value.server)
        }

    @Test
    fun `a denial leaves a breadcrumb of what the screen said`() =
        runTest(dispatcher) {
            ShownErrors.forgetAll()
            val logged = CapturingTree().also(Timber::plant)
            try {
                val screen = screen()
                screen.viewModel.onBaseUrlChange(LOCAL_URL)
                screen.viewModel.checkLoginSetup()
                advanceUntilIdle()
                screen.viewModel.onLocalNetworkAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = true))
                advanceUntilIdle()
                assertEquals(
                    listOf("Showed warning LOCAL_NETWORK_ACCESS on Server check"),
                    logged.entries.filter { it.priority == Log.INFO }.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
        }

    private class Screen(
        val viewModel: AuthViewModel,
        val dialogs: List<Unit>,
        val appSettingsRequests: List<Unit>,
        val messages: List<SnackbarMessage>,
    )

    private fun TestScope.screen(): Screen {
        val sessionStore = FakeSessionStore(initialSession = null)
        val viewModel =
            AuthViewModel(
                checkServer = CheckServerUseCase(server),
                signIn = SignInUseCase(FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED)), testSaveSessionUseCase(sessionStore)),
                observeLastServerUrl = ObserveLastServerUrlUseCase(sessionStore),
                serverUrlValidator = ServerUrlValidator { it == LOCAL_URL || it == PUBLIC_URL },
                snackbar = snackbar,
                localNetworkAccess = access,
            )
        val dialogs = mutableListOf<Unit>()
        val appSettingsRequests = mutableListOf<Unit>()
        val messages = mutableListOf<SnackbarMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.localNetworkDialogs.collect { dialogs += it } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.appSettingsRequests.collect { appSettingsRequests += it }
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { snackbar.messages.collect { messages += it } }
        return Screen(viewModel, dialogs, appSettingsRequests, messages)
    }
}

/**
 * The server check as the clients answer it on Android 17: a request to the server on the local network is turned away
 * while the app lacks local network access, [FakeLocalNetworkAccess.permission].
 */
private class LocalNetworkServerRepository(
    private val access: FakeLocalNetworkAccess,
) : ServerRepository {
    override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> = answer(baseUrl, true)

    override suspend fun getStatus(baseUrl: String): ServerCheckResult<ServerStatus> = answer(baseUrl, STATUS)

    override suspend fun healthCheck(baseUrl: String): ServerCheckResult<Boolean> = answer(baseUrl, true)

    private fun <T> answer(
        baseUrl: String,
        data: T,
    ): ServerCheckResult<T> =
        if (baseUrl == LOCAL_URL && !access.permission) {
            ServerCheckResult.Failure(ServerError.LOCAL_NETWORK_ACCESS)
        } else {
            ServerCheckResult.Success(data)
        }
}

private const val LOCAL_URL = "http://192.168.1.10:13378"
private const val PUBLIC_URL = "https://audiobooks.evoionosp.com"

private val STATUS =
    ServerStatus(
        app = "audiobookshelf",
        serverVersion = "2.38.0",
        language = "en-us",
        authLoginCustomMessage = "",
    )
