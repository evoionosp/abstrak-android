package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.presentation.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1000dp")
class ProfileScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val state = ProfileUiState(username = "demo", serverUrl = "https://audiobooks.dev")

    @Test
    fun `the account and its server read as text that does nothing when tapped`() {
        show()
        listOf(R.string.profile_username, R.string.profile_server_url).forEach {
            composeRule.onNodeWithText(string(it)).assertHasNoClickAction()
        }
        composeRule.onNodeWithText("demo").assertHasNoClickAction()
        composeRule.onNodeWithText("https://audiobooks.dev").assertHasNoClickAction()
    }

    @Test
    fun `the account comes first, then the server, then Log out`() {
        show()
        val account = topOf(string(R.string.profile_account))
        val username = topOf("demo")
        val server = topOf(string(R.string.profile_server))
        val serverUrl = topOf("https://audiobooks.dev")
        val logout = topOf(string(R.string.preferences_logout))
        assertTrue(account < username)
        assertTrue(username < server)
        assertTrue(server < serverUrl)
        assertTrue(serverUrl < logout)
    }

    @Test
    fun `log out asks first`() {
        var logoutClicks = 0
        show(onLogoutClick = { logoutClicks++ })
        composeRule.onNodeWithText(string(R.string.preferences_logout)).performClick()
        assertEquals(1, logoutClicks)
    }

    private fun show(onLogoutClick: () -> Unit = {}) {
        composeRule.setContent {
            ProfileScreen(state = state, onBackClick = {}, onLogoutClick = onLogoutClick)
        }
    }

    private fun topOf(text: String): Float =
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun string(id: Int): String = composeRule.activity.getString(id)
}
