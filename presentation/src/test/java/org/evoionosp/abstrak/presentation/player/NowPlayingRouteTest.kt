package org.evoionosp.abstrak.presentation.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What each button of the player asks of its view model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class NowPlayingRouteTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val book = Audiobook("dune", "lib-1", "Dune", "Frank Herbert", "", null, durationInSeconds = 1_200L)
    private val chapters = listOf(AudiobookChapter("Arrakis", 0L, 600L), AudiobookChapter("Caladan", 600L, 1_200L))
    private val bookmark = Bookmark("dune", 700.0, "The litany", createdAtMillis = 1L)
    private val viewModel = mockk<NowPlayingViewModel>(relaxed = true)
    private var isOpen by mutableStateOf(true)

    @Before
    fun setUp() {
        val state =
            nowPlayingUiState(
                PlaybackState(audiobook = book, currentBookPositionSeconds = 100.0),
                totalSeconds = 1_200.0,
                chapters = chapters,
                positionCalculator = PlaybackPositionCalculator(),
            ).copy(bookmarks = listOf(bookmark), chapterDownloads = chapters.map { DownloadUiState() }, isLoaded = true)
        every { viewModel.uiState } returns MutableStateFlow(state)
        every { viewModel.sleepTimerMinutes } returns MutableStateFlow(15)
        every { viewModel.bookmarkMessages } returns emptyFlow()
        every { viewModel.chapterDownloadMessages } returns emptyFlow()
        composeRule.setContent {
            CompositionLocalProvider(LocalSnackbarController provides SnackbarController()) {
                AbstrakTheme {
                    if (isOpen) NowPlayingRoute(audiobook = book, onMinimize = {}, onOpenBookDetails = {}, viewModel = viewModel)
                }
            }
        }
    }

    @Test
    fun `the transport's buttons play, skip and change chapter`() {
        tapIcon(R.string.now_playing_play)
        verify(exactly = 1) { viewModel.togglePlayPause() }
        tapIcon(R.string.now_playing_previous_chapter)
        verify(exactly = 1) { viewModel.previousChapter() }
        tapIcon(R.string.now_playing_next_chapter)
        verify(exactly = 1) { viewModel.nextChapter() }
        tapSkip(R.plurals.now_playing_seek_backward, AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS)
        verify(exactly = 1) { viewModel.seekBackward() }
        verify(exactly = 0) { viewModel.seekForward() }
        tapSkip(R.plurals.now_playing_seek_forward, AppSettings.DEFAULT_SKIP_FORWARD_SECONDS)
        verify(exactly = 1) { viewModel.seekForward() }
    }

    @Test
    fun `a speed picked in its sheet is set`() {
        openSheet(R.string.now_playing_speed)
        composeRule.onNodeWithText("1.25x").performClick()
        verify(exactly = 1) { viewModel.setPlaybackSpeed(1.25f) }
    }

    @Test
    fun `a chapter picked in its sheet is asked for with the book it's in`() {
        openSheet(R.string.now_playing_chapters)
        composeRule.onNodeWithText("Caladan").performClick()
        verify(exactly = 1) { viewModel.playChapter("dune", chapters[1]) }
    }

    @Test
    fun `the bookmarks sheet reads new ones as it opens, adds one here, and opens, renames or deletes one`() {
        openSheet(R.string.now_playing_bookmarks)
        verify(exactly = 1) { viewModel.refreshBookmarks() }
        composeRule.onNodeWithText(text(R.string.bookmarks_add, "1:40")).performClick()
        verify(exactly = 1) { viewModel.addBookmark() }
        composeRule.onNodeWithText("The litany").performClick()
        verify(exactly = 1) { viewModel.openBookmark(bookmark) }
        val options = text(R.string.bookmark_options_desc, bookmark.title)
        composeRule.onNodeWithContentDescription(options).performClick()
        composeRule.onNodeWithText(text(R.string.bookmark_rename)).performClick()
        verify(exactly = 1) { viewModel.requestRenameBookmark(bookmark) }
        composeRule.onNodeWithContentDescription(options).performClick()
        composeRule.onNodeWithText(text(R.string.bookmark_delete)).performClick()
        verify(exactly = 1) { viewModel.deleteBookmark(bookmark) }
    }

    @Test
    fun `closing the player drops a rename asked for, so it doesn't pop up when it opens again`() {
        composeRule.waitForIdle()
        verify(exactly = 0) { viewModel.requestRenameBookmark(null) }
        isOpen = false
        composeRule.waitForIdle()
        verify(exactly = 1) { viewModel.requestRenameBookmark(null) }
    }

    private fun tapIcon(description: Int) = composeRule.onNodeWithContentDescription(text(description)).performClick()

    private fun tapSkip(
        description: Int,
        seconds: Int,
    ) = composeRule
        .onNodeWithContentDescription(composeRule.activity.resources.getQuantityString(description, seconds, seconds))
        .performClick()

    private fun openSheet(label: Int) {
        composeRule.onNodeWithText(text(label)).performClick()
        composeRule.waitForIdle()
    }

    private fun text(
        id: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(id, *args)
}
