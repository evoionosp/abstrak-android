package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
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
@Config(sdk = [34])
class ProfileSheetTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the account row shows the username over the server address and opens the profile`() {
        val opened = mutableListOf<String>()
        show(onOpenProfile = { opened += "profile" }, onOpenPreferences = { opened += "preferences" })
        val username = composeRule.onNodeWithText("demo", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val server = composeRule.onNodeWithText("https://audiobooks.dev", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue(username.bottom <= server.top)
        composeRule.onNodeWithText("demo").performClick()
        assertEquals(listOf("profile"), opened)
    }

    @Test
    fun `the preferences row comes after the account row and opens preferences`() {
        val opened = mutableListOf<String>()
        show(onOpenProfile = { opened += "profile" }, onOpenPreferences = { opened += "preferences" })
        val preferences = composeRule.activity.getString(R.string.preferences_title)
        val server = composeRule.onNodeWithText("https://audiobooks.dev").fetchSemanticsNode().boundsInRoot
        assertTrue(
            server.bottom <=
                composeRule
                    .onNodeWithText(preferences)
                    .fetchSemanticsNode()
                    .boundsInRoot.top,
        )
        composeRule.onNodeWithText(preferences).performClick()
        assertEquals(listOf("preferences"), opened)
    }

    private fun show(
        onOpenProfile: () -> Unit,
        onOpenPreferences: () -> Unit,
    ) {
        composeRule.setContent {
            ProfileSheet(
                state = ProfileUiState(username = "demo", serverUrl = "https://audiobooks.dev"),
                onDismiss = {},
                onOpenProfile = onOpenProfile,
                onOpenPreferences = onOpenPreferences,
            )
        }
        composeRule.waitForIdle()
    }
}
