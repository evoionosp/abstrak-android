package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.evoionosp.abstrak.presentation.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1200dp")
class ServerConnectionScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `until the stored settings are read, no default shows, so a switch that's on never flips`() {
        var state by mutableStateOf<ConnectionSettingsUiState?>(null)
        composeRule.setContent {
            ServerConnectionScreen(state = state, onBackClick = {}, onAction = {})
        }
        val activity = composeRule.activity
        composeRule.onNodeWithText(activity.getString(R.string.server_connection_intro)).assertExists()
        composeRule.onNodeWithText(activity.getString(R.string.server_connection_headers_empty)).assertDoesNotExist()
        composeRule.onNodeWithText(activity.getString(R.string.server_connection_bypass_ssl)).assertDoesNotExist()
        composeRule.onNodeWithText(activity.getString(R.string.server_connection_user_agent)).assertDoesNotExist()
        state = ConnectionSettingsUiState(bypassSsl = true, userAgent = "Abstrak/1.0")
        composeRule
            .onNode(isToggleable() and hasText(activity.getString(R.string.server_connection_bypass_ssl)))
            .assertIsOn()
        composeRule.onNodeWithText("Abstrak/1.0").assertExists()
    }
}
