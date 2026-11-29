package org.evoionosp.abstrak.presentation.home
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a long name keeps the greeting on one ellipsized line`() {
        val name = "Maximilian".repeat(6)
        composeRule.setContent {
            HomeScreen(
                state = HomeUiState(username = name),
                bottomBarPadding = 0.dp,
                nowMillis = NOW,
                onRefresh = {},
                onOfflineModeChange = {},
                onOpenProfile = {},
                onOpenAudiobook = {},
                onPlayAudiobook = {},
            )
        }
        val greeting = textLayoutResult("Hi, $name")
        assertEquals(1, greeting.lineCount)
        assertTrue(greeting.isLineEllipsized(0))
    }

    @Test
    fun `the sync status icon follows the greeting and opens the sync sheet`() {
        val offlineModeChanges = mutableListOf<Boolean>()
        showHome(syncedHoursAgo(3), onOfflineModeChange = { offlineModeChanges += it })
        val status = plural(R.plurals.library_sync_hours_ago, 3)
        val icon = composeRule.onNodeWithContentDescription(string(R.string.library_sync_status_desc, status))
        val greeting = composeRule.onNodeWithText("Hi, demo").getUnclippedBoundsInRoot()
        val iconBounds = icon.getUnclippedBoundsInRoot()
        assertTrue(iconBounds.left >= greeting.right - 1.dp && iconBounds.left <= greeting.right + 16.dp)
        icon.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(string(R.string.library_sync_offline_mode)).performClick()
        assertEquals(listOf(true), offlineModeChanges)
    }

    @Test
    fun `offline the sync status icon says so`() {
        showHome(syncedHoursAgo(3), availability = CatalogAvailability(isOnline = false))
        val offline = string(R.string.library_sync_offline_label, plural(R.plurals.library_sync_hours_ago, 3))
        composeRule.onNodeWithContentDescription(string(R.string.library_sync_status_desc, offline)).assertExists()
    }

    @Test
    fun `without a library there is no sync status icon`() {
        showHome(HomeUiState(username = "demo"))
        composeRule.onNodeWithText("Hi, demo").assertExists()
        composeRule
            .onNodeWithContentDescription(string(R.string.library_sync_status_desc, string(R.string.library_sync_never)))
            .assertDoesNotExist()
    }

    private fun showHome(
        state: HomeUiState,
        onOfflineModeChange: (Boolean) -> Unit = {},
        availability: CatalogAvailability = CatalogAvailability(),
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "",
                LocalCatalogAvailability provides availability,
            ) {
                HomeScreen(
                    state = state,
                    bottomBarPadding = 0.dp,
                    nowMillis = NOW,
                    onRefresh = {},
                    onOfflineModeChange = onOfflineModeChange,
                    onOpenProfile = {},
                    onOpenAudiobook = {},
                    onPlayAudiobook = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun syncedHoursAgo(hours: Int) =
        HomeUiState(
            username = "demo",
            libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
            syncStatus = SyncStatus.Success(lastSyncedAtMillis = NOW - hours * 3_600_000L),
        )

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(id, *args)

    private fun plural(
        id: Int,
        count: Int,
    ): String = composeRule.activity.resources.getQuantityString(id, count, count)

    @Test
    fun `a Continue Listening book plays and opens the full player`() {
        val book = continueListeningBook(title = "Dune Messiah")
        val viewModel = mockk<HomeViewModel>(relaxed = true)
        every { viewModel.uiState } returns
            MutableStateFlow(
                HomeUiState(
                    libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
                    continueListening = listOf(book),
                ),
            )
        every { viewModel.events } returns MutableSharedFlow()
        var playerOpened = 0
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides SnackbarController(),
                LocalAccessToken provides "",
            ) {
                HomeRoute(
                    onOpenProfile = {},
                    onSessionExpired = {},
                    onOpenAudiobook = {},
                    onOpenPlayer = { playerOpened++ },
                    bottomBarPadding = 0.dp,
                    viewModel = viewModel,
                )
            }
        }
        composeRule.onNodeWithText("Dune Messiah").performClick()
        verify { viewModel.playAudiobook(book) }
        assertEquals(1, playerOpened)
    }

    private fun continueListeningBook(title: String) =
        AudiobookUiModel(
            id = "book-1",
            libraryId = "lib-1",
            title = title,
            author = "Frank Herbert",
            authorNames = listOf("Frank Herbert"),
            coverUrl = "",
            durationInSeconds = 3_600L,
            durationLabel = "1h",
            progressSeconds = 600.0,
            timeLeftLabel = "50m left",
        )

    private fun textLayoutResult(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.first()
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}
