package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.settings.AppSettingsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1200dp")
class PreferencesScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<PreferencesAction>()

    @Test
    fun `playback is a page of its own, listed after appearance`() {
        show(PreferencesUiState())
        val rows =
            listOf(
                R.string.preferences_appearance,
                R.string.preferences_playback,
                R.string.preferences_server_connection,
                R.string.preferences_storage_downloads,
            ).map { topOf(string(it)) }
        assertEquals(rows.sorted(), rows)
        assertEquals("Playback", string(R.string.preferences_playback))
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_summary)).assertExists()
        // Now Playing is Appearance's group, for how Now Playing looks
        composeRule.onNodeWithText(string(R.string.preferences_now_playing)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_book_progress)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_now_playing_skip_backward)).assertDoesNotExist()
    }

    @Test
    fun `the rows that open pages ask for those pages`() {
        show(PreferencesUiState())
        listOf(
            R.string.preferences_appearance,
            R.string.preferences_playback,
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
    fun `report a bug opens its page, from the top of the about group above the version`() {
        val activity = composeRule.activity
        shadowOf(activity.packageManager).getInternalMutablePackageInfo(activity.packageName).versionName = "1.0.0-foss-release"
        show(PreferencesUiState())
        val about = topOf(string(R.string.preferences_about))
        val reportBug = topOf(string(R.string.preferences_report_bug))
        assertTrue(reportBug > about)
        assertTrue(topOf("Abstrak 1.0.0-foss-release") > reportBug)
        composeRule.onNodeWithText(string(R.string.preferences_report_bug_summary)).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_report_bug)).performClick()
        assertEquals(listOf(PreferencesAction.OpenReportBug), actions)
    }

    @Test
    fun `the route takes the report a bug row to the page`() {
        var opened = 0
        val store = FakeAppSettingsStore()
        val viewModel = PreferencesViewModel(store, AppSettingsSnapshot(store, CoroutineScope(Dispatchers.Unconfined)))
        composeRule.setContent {
            CompositionLocalProvider(LocalSnackbarController provides SnackbarController()) {
                PreferencesRoute(
                    onBackClick = {},
                    onOpenAppearance = {},
                    onOpenNowPlaying = {},
                    onOpenServerConnection = {},
                    onOpenStorageDownloads = {},
                    onOpenReportBug = { opened++ },
                    viewModel = viewModel,
                )
            }
        }
        composeRule.onNodeWithText(string(R.string.preferences_report_bug)).performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `the privacy policy sits between report a bug and the version, and asks to be opened`() {
        val activity = composeRule.activity
        shadowOf(activity.packageManager).getInternalMutablePackageInfo(activity.packageName).versionName = "1.0.0-play-release"
        show(PreferencesUiState())
        val privacyPolicy = topOf(string(R.string.preferences_privacy_policy))
        assertTrue(privacyPolicy > topOf(string(R.string.preferences_report_bug)))
        assertTrue(topOf("Abstrak 1.0.0-play-release") > privacyPolicy)
        composeRule.onNodeWithText(string(R.string.preferences_privacy_policy_summary)).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_privacy_policy)).performClick()
        assertEquals(listOf(PreferencesAction.OpenPrivacyPolicy), actions)
    }

    @Test
    fun `the route opens the privacy policy's page in the browser`() {
        val opened = mutableListOf<String>()
        val store = FakeAppSettingsStore()
        val viewModel = PreferencesViewModel(store, AppSettingsSnapshot(store, CoroutineScope(Dispatchers.Unconfined)))
        val browser =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        composeRule.setContent {
            CompositionLocalProvider(LocalSnackbarController provides SnackbarController(), LocalUriHandler provides browser) {
                PreferencesRoute(
                    onBackClick = {},
                    onOpenAppearance = {},
                    onOpenNowPlaying = {},
                    onOpenServerConnection = {},
                    onOpenStorageDownloads = {},
                    onOpenReportBug = {},
                    viewModel = viewModel,
                )
            }
        }
        composeRule.onNodeWithText(string(R.string.preferences_privacy_policy)).performClick()
        assertEquals(listOf("https://github.com/evoionosp/abstrak-android/blob/master/PRIVACY.md"), opened)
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
        composeRule.onNodeWithText(string(R.string.preferences_playback)).assertExists()
        composeRule.onNodeWithText(string(R.string.preferences_search)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.preferences_about)).assertDoesNotExist()
    }

    @Test
    fun `the page ends with an about row after the Search group, the app's version over its copyright`() {
        val activity = composeRule.activity
        shadowOf(activity.packageManager).getInternalMutablePackageInfo(activity.packageName).versionName = "1.0.0-foss-release"
        show(PreferencesUiState())
        val version = "Abstrak 1.0.0-foss-release"
        val search = topOf(string(R.string.preferences_search_all_libraries))
        val about = topOf(string(R.string.preferences_about))
        assertTrue(about > search)
        assertTrue(topOf(version) > about)
        composeRule.onNodeWithText(string(R.string.preferences_about_copyright)).assertExists()
        // both with an icon before them
        assertEquals(startOf(string(R.string.preferences_report_bug)), startOf(version), 0f)
    }

    private fun show(state: PreferencesUiState?) {
        composeRule.setContent {
            CompositionLocalProvider(LocalSnackbarController provides SnackbarController()) {
                PreferencesScreen(state = state, onBackClick = {}, onAction = { actions += it })
            }
        }
        composeRule.waitForIdle()
    }

    private fun topOf(text: String): Float =
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .boundsInRoot.top

    /** Where the text itself starts, not its row. */
    private fun startOf(text: String): Float =
        composeRule
            .onNodeWithText(text, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot.left

    private fun string(id: Int): String = composeRule.activity.getString(id)
}
