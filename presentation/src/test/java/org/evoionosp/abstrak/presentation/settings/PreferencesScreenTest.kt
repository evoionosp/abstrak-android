package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
class PreferencesScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<PreferencesAction>()

    @Test
    fun `now playing is a page of its own, listed after appearance`() {
        show(PreferencesUiState())
        val rows =
            listOf(
                R.string.preferences_appearance,
                R.string.preferences_now_playing,
                R.string.preferences_server_connection,
                R.string.preferences_storage_downloads,
            ).map { topOf(string(it)) }
        assertEquals(rows.sorted(), rows)
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_summary)).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_book_progress)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).assertDoesNotExist()
    }

    @Test
    fun `the rows that open pages ask for those pages`() {
        show(PreferencesUiState())
        listOf(
            R.string.preferences_appearance,
            R.string.preferences_now_playing,
            R.string.preferences_server_connection,
            R.string.preferences_storage_downloads,
        ).forEach { composeRule.onNodeWithText(string(it)).performClick() }
        assertEquals(
            listOf(
                PreferencesAction.OpenAppearance,
                PreferencesAction.OpenNowPlaying,
                PreferencesAction.OpenServerConnection,
                PreferencesAction.OpenStorageDownloads,
            ),
            actions,
        )
    }

    @Test
    fun `the search switch shows the stored choice and flips it`() {
        show(PreferencesUiState(searchAllLibraries = false))
        composeRule
            .onNode(hasText(string(R.string.preferences_search_all_libraries)) and isToggleable())
            .assertIsOff()
            .performClick()
        assertEquals(listOf(PreferencesAction.SearchAllLibrariesChange(true)), actions)
    }

    @Test
    fun `until the settings load, only the pages show`() {
        show(null)
        composeRule.onNodeWithText(string(R.string.preferences_now_playing)).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_search)).assertDoesNotExist()
    }

    private fun show(state: PreferencesUiState?) {
        composeRule.setContent {
            PreferencesScreen(state = state, onBackClick = {}, onAction = { actions += it })
        }
        composeRule.waitForIdle()
    }

    private fun topOf(text: String): Float =
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun string(id: Int): String = composeRule.activity.getString(id)
}
