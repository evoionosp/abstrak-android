package org.evoionosp.abstrak.presentation.settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ProfileSheetTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private var state by mutableStateOf(
        ProfileSheetUiState(
            account = ProfileUiState(username = "demo", serverUrl = "https://audiobooks.dev"),
            syncIndicator = SyncIndicator.Known(SyncStatus.Success(lastSyncedAtMillis = NOW - 3 * HOUR_MILLIS)),
        ),
    )
    private var isOnline by mutableStateOf(true)

    @Test
    fun `it has the account, the preferences, the library's last sync and offline mode, in that order`() {
        show()
        val rows =
            listOf(
                hasText("demo") and hasText("https://audiobooks.dev"),
                hasText(string(R.string.preferences_title)),
                hasText("Synced 3 hours ago") and hasText("Last synced", substring = true),
                hasText(string(R.string.library_sync_offline_mode)),
            )
        val tops =
            rows.map {
                composeRule
                    .onNode(it)
                    .fetchSemanticsNode()
                    .boundsInRoot.top
            }
        assertEquals(tops.sorted().distinct(), tops)
    }

    @Test
    fun `the account opens the profile, and the preferences theirs`() {
        val opened = mutableListOf<String>()
        show(onOpenProfile = { opened += "profile" }, onOpenPreferences = { opened += "preferences" })
        composeRule.onNodeWithText("demo").performClick()
        composeRule.onNodeWithText(string(R.string.preferences_title)).performClick()
        assertEquals(listOf("profile", "preferences"), opened)
    }

    @Test
    fun `its switch turns offline mode on, and the sync says so once it is`() {
        val changes = mutableListOf<Boolean>()
        show(onOfflineModeChange = { changes += it })
        composeRule.onNodeWithText(string(R.string.library_sync_offline_mode)).assertIsOff().performClick()
        assertEquals(listOf(true), changes)
        state = state.copy(isOfflineMode = true)
        isOnline = false
        composeRule.onNodeWithText(string(R.string.library_sync_offline_mode)).assertIsOn()
        composeRule.onNodeWithText("Offline · Synced 3 hours ago").assertExists()
    }

    @Test
    fun `with no library to speak of, offline mode is still there, without a sync`() {
        state = state.copy(syncIndicator = SyncIndicator.Unknown)
        show()
        composeRule.onNodeWithText(string(R.string.library_sync_offline_mode)).assertExists()
        composeRule.onNodeWithText("synced", substring = true, ignoreCase = true).assertDoesNotExist()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun show(
        onOpenProfile: () -> Unit = {},
        onOpenPreferences: () -> Unit = {},
        onOfflineModeChange: (Boolean) -> Unit = {},
    ) {
        composeRule.setContent {
            CompositionLocalProvider(LocalCatalogAvailability provides CatalogAvailability(isOnline = isOnline)) {
                ProfileSheet(
                    state = state,
                    nowMillis = NOW,
                    onDismiss = {},
                    onOpenProfile = onOpenProfile,
                    onOpenPreferences = onOpenPreferences,
                    onOfflineModeChange = onOfflineModeChange,
                )
            }
        }
        composeRule.waitForIdle()
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val HOUR_MILLIS = 3_600_000L
    }
}
