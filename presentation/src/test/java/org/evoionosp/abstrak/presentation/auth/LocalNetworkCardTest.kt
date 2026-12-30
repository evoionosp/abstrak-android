package org.evoionosp.abstrak.presentation.auth
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.usecase.LoginUseCase
import org.evoionosp.abstrak.domain.server.ServerUrlValidator
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerError
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
import org.evoionosp.abstrak.domain.server.usecase.ServerHealthCheckUseCase
import org.evoionosp.abstrak.domain.server.usecase.ServerPingUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveLastServerUrlUseCase
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The sign-in screen once Android turned down local network access for the server being checked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class LocalNetworkCardTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<AuthAction>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun show(denial: LocalNetworkDenial) {
        val state =
            AuthUiState(protocol = "http://", baseUrl = "192.168.1.10:13378", isBaseUrlValid = true, localNetworkDenial = denial)
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                AuthScreen(state = state, onAction = { actions += it }, onOpenSettings = {}, onOpenServerConnection = {})
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `while Android would ask again, the screen says why it's needed and Ask again checks again`() {
        show(LocalNetworkDenial(androidWillAsk = true))
        composeRule.onNode(hasText(string(R.string.local_network_needed))).assertExists()
        composeRule.onNode(hasText(string(R.string.local_network_settings_hint))).assertDoesNotExist()
        composeRule.onNode(hasText(string(R.string.auth_server_hint))).assertDoesNotExist()
        composeRule.onNode(hasText(string(R.string.local_network_ask_again)) and hasClickAction()).performClick()
        assertEquals(listOf<AuthAction>(AuthAction.AskForLocalNetworkAccess), actions)
    }

    @Test
    fun `once Android won't ask, the screen says where access is and opens the app's settings`() {
        show(LocalNetworkDenial(androidWillAsk = false))
        composeRule.onNode(hasText(string(R.string.local_network_needed))).assertExists()
        composeRule.onNode(hasText(string(R.string.local_network_settings_hint))).assertExists()
        composeRule.onNode(hasText(string(R.string.local_network_ask_again))).assertDoesNotExist()
        composeRule.onNode(hasText(string(R.string.local_network_open_settings)) and hasClickAction()).performClick()
        assertEquals(listOf<AuthAction>(AuthAction.OpenAppSettings), actions)
    }

    @Test
    fun `the settings button and the card's Open settings read differently to TalkBack`() {
        show(LocalNetworkDenial(androidWillAsk = false))
        val settings = string(R.string.auth_settings_icon_desc)
        val openSettings = string(R.string.local_network_open_settings)
        assertNotEquals(settings, openSettings)
        composeRule.onNode(hasContentDescription(settings) and hasClickAction()).assertExists()
        composeRule.onNode(hasText(openSettings) and hasClickAction()).assertExists()
        composeRule.onAllNodes(hasContentDescription(openSettings)).assertCountEquals(0)
    }

    @Test
    fun `after a restart in the permanently denied state, the card shows Open settings and its tap opens the app's settings`() {
        val sessionStore = FakeSessionStore(initialSession = null)
        val viewModel =
            AuthViewModel(
                serverPingUseCase = ServerPingUseCase(RefusedServerRepository),
                serverHealthCheckUseCase = ServerHealthCheckUseCase(RefusedServerRepository),
                loginUseCase = LoginUseCase(FakeAuthRepository(LoginResult.Failure(AuthError.UNEXPECTED))),
                saveSessionUseCase = testSaveSessionUseCase(sessionStore),
                observeLastServerUrlUseCase = ObserveLastServerUrlUseCase(sessionStore),
                serverUrlValidator = ServerUrlValidator { true },
                snackbar = SnackbarController(),
                localNetworkAccess = FakeLocalNetworkAccess(granted = false, androidWontAsk = true),
            )
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                AuthRoute(onOpenSettings = {}, onOpenServerConnection = {}, viewModel = viewModel)
            }
        }
        viewModel.onProtocolChange("http://")
        viewModel.onBaseUrlChange("192.168.1.10:13378")
        viewModel.checkLoginSetup()
        composeRule.waitForIdle()
        composeRule.onNode(hasText(string(R.string.local_network_settings_hint))).assertExists()
        composeRule.onNode(hasText(string(R.string.local_network_open_settings)) and hasClickAction()).performClick()
        val opened: Intent = shadowOf(composeRule.activity).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.action)
        assertEquals(Uri.fromParts("package", composeRule.activity.packageName, null), opened.data)
    }

    /** A server on the local network, which Android holds every request to back from. */
    private object RefusedServerRepository : ServerRepository {
        override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> = ServerCheckResult.Failure(ServerError.LOCAL_NETWORK_ACCESS)

        override suspend fun getStatus(baseUrl: String): ServerCheckResult<ServerStatus> =
            ServerCheckResult.Failure(ServerError.LOCAL_NETWORK_ACCESS)

        override suspend fun healthCheck(baseUrl: String): ServerCheckResult<Boolean> =
            ServerCheckResult.Failure(ServerError.LOCAL_NETWORK_ACCESS)
    }
}
