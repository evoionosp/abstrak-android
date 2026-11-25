package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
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
@Config(sdk = [34], qualifiers = "h1600dp")
class PreferencesScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<PreferencesAction>()

    @Test
    fun `the now playing section sits between the pages and search, with its four settings`() {
        show(PreferencesUiState())
        val nowPlaying = topOf(string(R.string.preferences_now_playing))
        assertTrue(topOf(string(R.string.preferences_storage_downloads)) < nowPlaying)
        assertTrue(nowPlaying < topOf(string(R.string.preferences_search)))
        val rows =
            listOf(
                R.string.preferences_now_playing_book_progress,
                R.string.preferences_now_playing_wavy_seek_bar,
                R.string.preferences_now_playing_skip_backward,
                R.string.preferences_now_playing_skip_forward,
            ).map { topOf(string(it)) }
        assertEquals(rows.sorted(), rows)
        assertTrue(rows.first() > nowPlaying && rows.last() < topOf(string(R.string.preferences_search)))
    }

    @Test
    fun `the switches show the stored choices and flip them`() {
        show(PreferencesUiState(showNowPlayingBookProgress = false, useWavySeekBar = true))
        switch(R.string.preferences_now_playing_book_progress).assertIsOff().performClick()
        switch(R.string.preferences_now_playing_wavy_seek_bar).assertIsOn().performClick()
        assertEquals(
            listOf(PreferencesAction.NowPlayingBookProgressChange(true), PreferencesAction.WavySeekBarChange(false)),
            actions,
        )
    }

    @Test
    fun `each skip row shows its length, and its menu offers 5 to 45 seconds with it checked`() {
        show(PreferencesUiState(skipBackwardSeconds = 15, skipForwardSeconds = 30))
        composeRule.onNode(hasContentDescription(seconds(15)), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasContentDescription(seconds(30)), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).performClick()
        composeRule.waitForIdle()
        listOf(5, 10, 15, 30, 45).forEach { option ->
            val item = composeRule.onNode(isSelectable() and hasText(string(R.string.preferences_skip_seconds, option)))
            if (option == 15) item.assertIsSelected() else item.assertIsNotSelected()
        }
    }

    @Test
    fun `picking a length from a skip row's menu saves it and closes the menu`() {
        show(PreferencesUiState())
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_forward)).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(isSelectable() and hasText(string(R.string.preferences_skip_seconds, 45))).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(PreferencesAction.SkipForwardChange(45)), actions)
        composeRule.onNode(isSelectable() and hasText(string(R.string.preferences_skip_seconds, 45))).assertDoesNotExist()
    }

    @Test
    fun `picking the length already chosen just closes the menu`() {
        show(PreferencesUiState(skipBackwardSeconds = 10))
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(isSelectable() and hasText(string(R.string.preferences_skip_seconds, 10))).performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<PreferencesAction>(), actions)
    }

    @Test
    fun `the rows that open pages ask for those pages`() {
        show(PreferencesUiState())
        composeRule.onNodeWithText(string(R.string.preferences_appearance)).performClick()
        composeRule.onNodeWithText(string(R.string.preferences_server_connection)).performClick()
        composeRule.onNodeWithText(string(R.string.preferences_storage_downloads)).performClick()
        assertEquals(
            listOf(
                PreferencesAction.OpenAppearance,
                PreferencesAction.OpenServerConnection,
                PreferencesAction.OpenStorageDownloads,
            ),
            actions,
        )
    }

    @Test
    fun `until the settings load, only the pages show`() {
        show(null)
        composeRule.onNodeWithText(string(R.string.preferences_appearance)).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_search)).assertDoesNotExist()
    }

    private fun show(state: PreferencesUiState?) {
        composeRule.setContent {
            PreferencesScreen(state = state, onBackClick = {}, onAction = { actions += it })
        }
        composeRule.waitForIdle()
    }

    private fun switch(label: Int): SemanticsNodeInteraction = composeRule.onNode(hasText(string(label)) and isToggleable())

    private fun topOf(text: String): Float =
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun seconds(count: Int): String =
        composeRule.activity.resources.getQuantityString(R.plurals.preferences_skip_seconds_desc, count, count)

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(id, *args)
}
