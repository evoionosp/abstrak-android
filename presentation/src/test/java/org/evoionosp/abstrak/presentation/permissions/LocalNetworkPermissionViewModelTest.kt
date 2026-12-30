package org.evoionosp.abstrak.presentation.permissions
import androidx.compose.material3.SnackbarDuration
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
import org.evoionosp.abstrak.domain.server.localnetwork.DeviceNetworks
import org.evoionosp.abstrak.domain.server.localnetwork.InterfaceAddress
import org.evoionosp.abstrak.domain.server.localnetwork.IpAddress
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkHosts
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkLaunchAsk
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkAnswer
import org.evoionosp.abstrak.presentation.ui.localnetwork.LocalNetworkPrompt
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Local network access across the app once signed in: the launch's own ask, and the prompt while requests are turned away. */
@OptIn(ExperimentalCoroutinesApi::class)
class LocalNetworkPermissionViewModelTest {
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
    fun `a launch signed in to a local server without access asks Android once, and the notification ask waits for the answer`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            val app = app(access)
            advanceUntilIdle()
            assertEquals(1, app.dialogs.size)
            assertTrue(access.askedAtLaunch)
            assertFalse(app.viewModel.launchAskSettled.value)
            app.viewModel.onAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = true))
            advanceUntilIdle()
            assertTrue(app.viewModel.launchAskSettled.value)
            // the next launch, still without access, asks no more
            val nextLaunch = app(access)
            advanceUntilIdle()
            assertEquals(0, nextLaunch.dialogs.size)
            assertTrue(nextLaunch.viewModel.launchAskSettled.value)
        }

    @Test
    fun `a launch signed in to a server elsewhere doesn't ask, and settles at once`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            val app = app(access, FakeSessionStore(session(PUBLIC_SERVER)))
            advanceUntilIdle()
            assertEquals(0, app.dialogs.size)
            assertFalse(access.askedAtLaunch)
            assertTrue(app.viewModel.launchAskSettled.value)
        }

    @Test
    fun `a fresh install doesn't ask at launch, as the sign-in check asks for itself`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            val app = app(access, FakeSessionStore(initialSession = null))
            advanceUntilIdle()
            assertEquals(0, app.dialogs.size)
            assertTrue(app.viewModel.launchAskSettled.value)
        }

    @Test
    fun `requests turned away show the prompt, whose Allow asks Android`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false)
            val app = app(access)
            advanceUntilIdle()
            access.refuse()
            advanceUntilIdle()
            assertEquals(listOf(prompt(R.string.local_network_allow)), app.messages.map { it.withoutAction() })
            app.messages
                .single()
                .action!!
                .onAction()
            advanceUntilIdle()
            assertEquals(1, app.dialogs.size)
            access.permission = true
            app.viewModel.onAnswer(LocalNetworkAnswer(granted = true, wouldAskBefore = false, willAskAgain = false))
            advanceUntilIdle()
            assertFalse(access.refusing.value)
            assertEquals(1, app.messages.size)
        }

    @Test
    fun `while the launch's own ask is up, refusals wait, and a no to it brings the prompt`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true)
            val app = app(access)
            advanceUntilIdle()
            access.refuse()
            advanceUntilIdle()
            assertEquals(emptyList<SnackbarMessage>(), app.messages)
            app.viewModel.onAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = true))
            advanceUntilIdle()
            assertEquals(listOf(prompt(R.string.local_network_allow)), app.messages.map { it.withoutAction() })
        }

    @Test
    fun `once Android won't ask again, the prompt opens the app's settings, and that holds for the next launch`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false)
            val app = app(access)
            advanceUntilIdle()
            access.refuse()
            advanceUntilIdle()
            app.messages
                .single()
                .action!!
                .onAction()
            advanceUntilIdle()
            // a second no at Android's dialog: it won't show it again
            app.viewModel.onAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = true, willAskAgain = false))
            advanceUntilIdle()
            assertTrue(access.androidWontAsk.first())
            app.prompt.show("Library refresh")
            advanceUntilIdle()
            assertEquals(prompt(R.string.local_network_open_settings), app.messages.last().withoutAction())
            app.messages
                .last()
                .action!!
                .onAction()
            advanceUntilIdle()
            assertEquals(1, app.settingsRequests.size)
            assertEquals(1, app.dialogs.size)
        }

    @Test
    fun `after a restart in the permanently denied state, the prompt shows Open settings at once and its tap opens settings`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false, mayAskAtLaunch = true, androidWontAsk = true)
            val app = app(access)
            advanceUntilIdle()
            // Android wouldn't show its dialog: the launch doesn't ask
            assertEquals(0, app.dialogs.size)
            access.refuse()
            advanceUntilIdle()
            assertEquals(listOf(prompt(R.string.local_network_open_settings)), app.messages.map { it.withoutAction() })
            app.messages
                .single()
                .action!!
                .onAction()
            advanceUntilIdle()
            assertEquals(1, app.settingsRequests.size)
            assertEquals(0, app.dialogs.size)
        }

    @Test
    fun `Android turning the prompt's Allow down itself opens the app's settings on that same tap`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false)
            val app = app(access)
            advanceUntilIdle()
            access.refuse()
            advanceUntilIdle()
            app.messages
                .single()
                .action!!
                .onAction()
            advanceUntilIdle()
            app.viewModel.onAnswer(
                LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = false, answeredWithoutDialog = true),
            )
            advanceUntilIdle()
            assertEquals(1, app.settingsRequests.size)
            assertTrue(access.androidWontAsk.first())
        }

    @Test
    fun `the dialog put away twice brings the prompt back, leading to the settings`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false)
            val app = app(access)
            advanceUntilIdle()
            access.refuse()
            advanceUntilIdle()
            app.messages
                .single()
                .action!!
                .onAction()
            advanceUntilIdle()
            app.viewModel.onAnswer(LocalNetworkAnswer(granted = false, wouldAskBefore = false, willAskAgain = false))
            advanceUntilIdle()
            assertEquals(
                listOf(prompt(R.string.local_network_allow), prompt(R.string.local_network_open_settings)),
                app.messages.map { it.withoutAction() },
            )
            assertEquals(0, app.settingsRequests.size)
        }

    @Test
    fun `signed out, refusals bring no prompt, as the sign-in screen asks for itself`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false)
            val app = app(access, FakeSessionStore(initialSession = null))
            advanceUntilIdle()
            access.refuse()
            advanceUntilIdle()
            assertEquals(emptyList<SnackbarMessage>(), app.messages)
        }

    @Test
    fun `a won't-ask answer kept from before is forgotten once Android would ask again, as the app comes back`() =
        runTest(dispatcher) {
            // access was granted and taken back in the settings while the app was away: Android asks again now
            val access = FakeLocalNetworkAccess(granted = false, androidWontAsk = true)
            val app = app(access)
            advanceUntilIdle()
            app.viewModel.onResumed(androidWouldAsk = false)
            advanceUntilIdle()
            assertTrue(access.androidWontAsk.first())
            app.viewModel.onResumed(androidWouldAsk = true)
            advanceUntilIdle()
            assertFalse(access.androidWontAsk.first())
        }

    @Test
    fun `back on screen, access is read again`() =
        runTest(dispatcher) {
            val access = FakeLocalNetworkAccess(granted = false)
            val app = app(access)
            advanceUntilIdle()
            access.permission = true
            app.viewModel.onResumed()
            assertTrue(access.granted.value)
        }

    private class App(
        val viewModel: LocalNetworkPermissionViewModel,
        val prompt: LocalNetworkPrompt,
        val dialogs: List<Unit>,
        val settingsRequests: List<Unit>,
        val messages: List<SnackbarMessage>,
    )

    private fun TestScope.app(
        access: FakeLocalNetworkAccess,
        sessions: FakeSessionStore = FakeSessionStore(session(LOCAL_SERVER)),
    ): App {
        val prompt = LocalNetworkPrompt(snackbar, access)
        // a phone on Wi-Fi at 192.168.1.23/24, beside the local server
        val hosts =
            LocalNetworkHosts(DeviceNetworks { listOf(InterfaceAddress(IpAddress.parse("192.168.1.23")!!, 24)) }) { emptyList() }
        val viewModel =
            LocalNetworkPermissionViewModel(access, LocalNetworkLaunchAsk(access, sessions, hosts), prompt, ObserveSessionUseCase(sessions))
        val dialogs = mutableListOf<Unit>()
        val settingsRequests = mutableListOf<Unit>()
        val messages = mutableListOf<SnackbarMessage>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.dialogs.collect { dialogs += it } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.settingsRequests.collect { settingsRequests += it } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { snackbar.messages.collect { messages += it } }
        return App(viewModel, prompt, dialogs, settingsRequests, messages)
    }

    private fun prompt(actionLabel: Int) =
        SnackbarMessage(UiText.Resource(R.string.local_network_needed), SnackbarType.WARNING, SnackbarDuration.Long) to
            UiText.Resource(actionLabel)

    private fun SnackbarMessage.withoutAction() = copy(action = null, withdrawn = null) to action?.label

    private companion object {
        const val LOCAL_SERVER = "http://192.168.1.10:13378"
        const val PUBLIC_SERVER = "https://203.0.113.7"

        fun session(baseUrl: String) =
            LoginSession(
                accessToken = "access",
                refreshToken = "refresh",
                userId = "user-1",
                username = "listener",
                baseUrl = baseUrl,
            )
    }
}
