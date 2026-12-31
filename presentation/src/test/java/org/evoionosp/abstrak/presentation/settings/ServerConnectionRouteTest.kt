package org.evoionosp.abstrak.presentation.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.presentation.R
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1200dp")
class ServerConnectionRouteTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val state = MutableStateFlow(ConnectionSettingsUiState(userAgent = "Abstrak/1.0"))
    private val viewModel = mockk<ConnectionSettingsViewModel>(relaxed = true)

    @Before
    fun setUp() {
        every { viewModel.uiState } returns state
        composeRule.setContent { ServerConnectionRoute(onBackClick = {}, viewModel = viewModel) }
    }

    @Test
    fun `certificate checks are skipped only once the user confirms, and are back at one tap`() {
        tapInsecureConnections()
        composeRule.onNodeWithText(text(R.string.server_connection_bypass_ssl_confirm_message)).assertExists()
        composeRule.onNodeWithText(text(R.string.cancel)).performClick()
        composeRule.onNodeWithText(text(R.string.server_connection_bypass_ssl_confirm_message)).assertDoesNotExist()
        verify(exactly = 0) { viewModel.setBypassSsl(any()) }
        tapInsecureConnections()
        composeRule.onNodeWithText(text(R.string.server_connection_bypass_ssl_confirm)).performClick()
        verify(exactly = 1) { viewModel.setBypassSsl(true) }
        state.value = state.value.copy(bypassSsl = true)
        tapInsecureConnections()
        verify(exactly = 1) { viewModel.setBypassSsl(false) }
        composeRule.onNodeWithText(text(R.string.server_connection_bypass_ssl_confirm_message)).assertDoesNotExist()
    }

    private fun tapInsecureConnections() {
        composeRule.onNode(isToggleable() and hasText(text(R.string.server_connection_bypass_ssl))).performClick()
        composeRule.waitForIdle()
    }

    private fun text(id: Int): String = composeRule.activity.getString(id)
}
