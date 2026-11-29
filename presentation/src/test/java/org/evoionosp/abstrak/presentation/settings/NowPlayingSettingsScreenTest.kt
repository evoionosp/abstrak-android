package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.presentation.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1200dp")
class NowPlayingSettingsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<NowPlayingSettingsAction>()

    @Test
    fun `the page holds the skip buttons, backward then forward, and how now playing looks lives under appearance`() {
        show(NowPlayingSettingsUiState())
        val skip = topOf(string(R.string.now_playing_settings_skip))
        val backward = topOf(string(R.string.preferences_now_playing_skip_backward))
        val forward = topOf(string(R.string.preferences_now_playing_skip_forward))
        assertEquals(listOf(skip, backward, forward).sorted(), listOf(skip, backward, forward))
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_book_progress)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_wavy_seek_bar)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.book_cover_theme)).assertDoesNotExist()
    }

    @Test
    fun `the page is titled Playback, as its row in Preferences reads`() {
        show(NowPlayingSettingsUiState())
        composeRule.onAllNodesWithText(string(R.string.preferences_playback)).onFirst().assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing)).assertDoesNotExist()
    }

    @Test
    fun `each skip row shows its length, and its menu offers 5 to 45 seconds with it checked`() {
        show(NowPlayingSettingsUiState(skipBackwardSeconds = 15, skipForwardSeconds = 30))
        composeRule.onNode(hasContentDescription(seconds(15)), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasContentDescription(seconds(30)), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).performClick()
        composeRule.waitForIdle()
        listOf(5, 10, 15, 30, 45).forEach { option ->
            val item = menuItem(option)
            if (option == 15) item.assertIsSelected() else item.assertIsNotSelected()
        }
    }

    @Test
    fun `picking a length from a skip row's menu saves it and closes the menu`() {
        show(NowPlayingSettingsUiState())
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_forward)).performClick()
        composeRule.waitForIdle()
        menuItem(45).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(NowPlayingSettingsAction.SkipForwardChange(45)), actions)
        menuItem(45).assertDoesNotExist()
    }

    @Test
    fun `picking the length already chosen just closes the menu`() {
        show(NowPlayingSettingsUiState(skipBackwardSeconds = 10))
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).performClick()
        composeRule.waitForIdle()
        menuItem(10).performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<NowPlayingSettingsAction>(), actions)
    }

    @Test
    fun `until the settings load, the page is empty`() {
        show(null)
        composeRule.onNodeWithText(string(R.string.now_playing_settings_skip)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).assertDoesNotExist()
    }

    private fun show(state: NowPlayingSettingsUiState?) {
        composeRule.setContent {
            NowPlayingSettingsScreen(state = state, onBackClick = {}, onAction = { actions += it })
        }
        composeRule.waitForIdle()
    }

    private fun menuItem(seconds: Int): SemanticsNodeInteraction =
        composeRule.onNode(isSelectable() and hasText(composeRule.activity.getString(R.string.preferences_skip_seconds, seconds)))

    private fun topOf(text: String): Float =
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun seconds(count: Int): String =
        composeRule.activity.resources.getQuantityString(R.plurals.preferences_skip_seconds_desc, count, count)

    private fun string(id: Int): String = composeRule.activity.getString(id)
}
