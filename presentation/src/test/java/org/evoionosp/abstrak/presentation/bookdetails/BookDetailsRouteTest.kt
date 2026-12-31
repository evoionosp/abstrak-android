package org.evoionosp.abstrak.presentation.bookdetails

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What each button of the page asks of its view model. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class BookDetailsRouteTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val chapters = listOf(AudiobookChapter("Arrakis", 0L, 600L), AudiobookChapter("Caladan", 600L, 1_200L))
    private val bookmark = Bookmark("dune", 700.0, "The litany", createdAtMillis = 1L)
    private val state =
        MutableStateFlow(
            BookDetailsUiState(
                audiobook = Audiobook("dune", "lib-1", "Dune", "Frank Herbert", "", null, durationInSeconds = 1_200L),
                chapters = chapters,
                bookmarks = listOf(bookmark),
                progressSeconds = 100.0,
                currentChapterIndex = 0,
                totalSeconds = 1_200.0,
                chapterDownloads = chapters.map { DownloadUiState() },
                details = DetailsState.LOADED,
            ),
        )
    private val events = MutableSharedFlow<BookDetailsUiEvent>(extraBufferCapacity = 1)
    private val viewModel = mockk<BookDetailsViewModel>(relaxed = true)
    private var playerOpened = 0

    @Before
    fun setUp() {
        every { viewModel.uiState } returns state
        every { viewModel.events } returns events
        every { viewModel.bookmarkMessages } returns emptyFlow()
        every { viewModel.chapterDownloadMessages } returns emptyFlow()
        composeRule.setContent {
            CompositionLocalProvider(LocalSnackbarController provides SnackbarController()) {
                AbstrakTheme {
                    BookDetailsRoute(
                        onBackClick = {},
                        onOpenPlayer = { playerOpened++ },
                        themeFromCover = false,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }

    @Test
    fun `Continue plays the book, and turns into Pause while it plays`() {
        composeRule.onNodeWithText(text(R.string.book_details_continue_from, "1:40")).performClick()
        verify(exactly = 1) { viewModel.playBook() }
        state.value = state.value.copy(isPlayingBook = true, isPlaying = true)
        composeRule.onNodeWithText(text(R.string.now_playing_pause)).performClick()
        verify(exactly = 1) { viewModel.pause() }
        verify(exactly = 1) { viewModel.playBook() }
    }

    @Test
    fun `the button beside it downloads the book, stops its download, or asks to delete it`() {
        composeRule.onNodeWithContentDescription(text(R.string.book_details_download_book)).performClick()
        verify(exactly = 1) { viewModel.downloadBook() }
        state.value = state.value.copy(bookDownload = DownloadUiState(DownloadButtonStatus.DOWNLOADING))
        composeRule.onNodeWithContentDescription(text(R.string.cancel_download)).performClick()
        verify(exactly = 1) { viewModel.cancelBookDownload() }
        state.value = state.value.copy(bookDownload = DownloadUiState(DownloadButtonStatus.DOWNLOADED))
        composeRule.onNodeWithContentDescription(text(R.string.downloaded_delete_action)).performClick()
        verify(exactly = 1) { viewModel.requestDeleteBook() }
    }

    @Test
    fun `Mark finished finishes the book, and Reset puts it back at its start`() {
        composeRule.onNodeWithText(text(R.string.book_details_mark_finished)).performClick()
        verify(exactly = 1) { viewModel.markFinished() }
        verify(exactly = 0) { viewModel.resetProgress() }
        composeRule.onNodeWithText(text(R.string.book_details_reset_progress)).performClick()
        verify(exactly = 1) { viewModel.resetProgress() }
        verify(exactly = 1) { viewModel.markFinished() }
    }

    @Test
    fun `a chapter tapped in its sheet plays from there, and the sheet goes as the player opens`() {
        openSheet(R.plurals.book_details_chapters_count, 2)
        composeRule.onNodeWithText("Caladan").performClick()
        verify(exactly = 1) { viewModel.playChapter(chapters[1]) }
        events.tryEmit(BookDetailsUiEvent.OpenPlayer)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Caladan").assertDoesNotExist()
        assertEquals(1, playerOpened)
    }

    @Test
    fun `the bookmarks sheet reads new ones as it opens, and plays, renames or deletes one`() {
        openSheet(R.plurals.book_details_bookmarks_chip, 1)
        verify(exactly = 1) { viewModel.refreshBookmarks() }
        composeRule.onNodeWithText("The litany").performClick()
        verify(exactly = 1) { viewModel.playBookmark(bookmark) }
        val options = text(R.string.bookmark_options_desc, bookmark.title)
        composeRule.onNodeWithContentDescription(options).performClick()
        composeRule.onNodeWithText(text(R.string.bookmark_rename)).performClick()
        verify(exactly = 1) { viewModel.requestRenameBookmark(bookmark) }
        composeRule.onNodeWithContentDescription(options).performClick()
        composeRule.onNodeWithText(text(R.string.bookmark_delete)).performClick()
        verify(exactly = 1) { viewModel.deleteBookmark(bookmark) }
    }

    @Test
    fun `details that couldn't load are asked for again`() {
        state.value = state.value.copy(chapters = emptyList(), details = DetailsState.UNAVAILABLE)
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text(R.string.retry)))
        composeRule.onNodeWithText(text(R.string.retry)).performClick()
        verify(exactly = 1) { viewModel.retry() }
    }

    private fun openSheet(
        chip: Int,
        count: Int,
    ) {
        composeRule.onNodeWithText(composeRule.activity.resources.getQuantityString(chip, count, count)).performClick()
        composeRule.waitForIdle()
    }

    private fun text(
        id: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(id, *args)
}
