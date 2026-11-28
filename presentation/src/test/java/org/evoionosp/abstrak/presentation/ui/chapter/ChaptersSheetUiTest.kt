package org.evoionosp.abstrak.presentation.ui.chapter

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1000dp")
class ChaptersSheetUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<Any>()
    private val chapters =
        listOf(
            AudiobookChapter("The Cock and The Jewel", 0, 100),
            AudiobookChapter("The Wolf and The Shepherd", 100, 200),
            AudiobookChapter("The Farmer and The Stork", 200, 300),
        )

    private fun show(
        currentChapterIndex: Int = 1,
        chapterList: List<AudiobookChapter> = chapters,
        downloads: List<DownloadUiState> =
            listOf(
                DownloadUiState(),
                DownloadUiState(DownloadButtonStatus.DOWNLOADING, 0.4f),
                DownloadUiState(DownloadButtonStatus.DOWNLOADED, downloadedBytes = 10L),
            ),
    ) {
        composeRule.setContent {
            ChaptersSheet(
                chapters = chapterList,
                currentChapterIndex = currentChapterIndex,
                positionSeconds = 150.0,
                totalSeconds = 300.0,
                isPlaying = true,
                chapterDownloads = downloads,
                onChapterClick = { events += it },
                onDownloadAction = { events += it },
                onDismiss = {},
            )
        }
        composeRule.waitForIdle()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    @Test
    fun `the listener's chapter says how far into it they are, and picking a chapter calls back`() {
        show()
        composeRule.onNodeWithText("1:40 · 0:50\u202F/\u202F1:40").assertIsDisplayed()
        composeRule.onNodeWithText("The Farmer and The Stork").performClick()
        assertEquals(listOf<Any>(chapters[2]), events)
    }

    @Test
    fun `a book not started has no chapter of the listener's`() {
        show(currentChapterIndex = -1)
        composeRule.onNodeWithText("1:40 · 0:50\u202F/\u202F1:40").assertDoesNotExist()
        // every chapter shows where it starts instead
        composeRule.onNodeWithText("1:40").assertIsDisplayed()
    }

    @Test
    fun `each chapter's download button downloads, cancels or deletes that chapter`() {
        show()
        composeRule.onNodeWithContentDescription(string(R.string.download_action)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.cancel_download)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.downloaded_delete_action)).performClick()
        assertEquals(
            listOf<Any>(ChapterDownloadAction.Download(0), ChapterDownloadAction.Cancel(1), ChapterDownloadAction.Delete(2)),
            events,
        )
    }

    @Test
    fun `chapters without a known download state offer a download`() {
        show(downloads = emptyList())
        assertEquals(3, composeRule.onAllNodesWithContentDescription(string(R.string.download_action)).fetchSemanticsNodes().size)
    }

    @Test
    fun `it opens scrolled to the listener's chapter, the one before it on top`() {
        val many = (0 until 40).map { AudiobookChapter("Fable number $it", it * 100L, (it + 1) * 100L) }
        show(currentChapterIndex = 30, chapterList = many, downloads = emptyList())
        composeRule.onNodeWithText("Fable number 29").assertIsDisplayed()
        composeRule.onNodeWithText("Fable number 0").assertDoesNotExist()
    }

    @Test
    fun `a book without chapters says so`() {
        show(chapterList = emptyList(), downloads = emptyList())
        composeRule.onNodeWithText(string(R.string.now_playing_chapters_empty)).assertIsDisplayed()
    }
}
