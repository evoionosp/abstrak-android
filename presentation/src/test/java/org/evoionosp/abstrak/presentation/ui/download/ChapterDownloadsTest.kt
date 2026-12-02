package org.evoionosp.abstrak.presentation.ui.download

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterResult
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChapterDownloadsTest {
    private val download = mockk<DownloadChapterUseCase>()
    private val cancel = mockk<CancelChapterDownloadUseCase>()
    private val delete = mockk<DeleteChapterDownloadUseCase>()
    private val downloads =
        ChapterDownloads(mockk(), download, cancel, delete, DownloadScopeCalculator()).also {
            coEvery { download(any(), any(), any(), any()) } returns DownloadChapterResult.Enqueued(1)
            coEvery { cancel(any(), any(), any()) } returns CancelChapterDownloadResult.Cancelled(1)
            coEvery { delete(any(), any(), any()) } returns DeleteChapterDownloadResult.Deleted(1)
        }
    private val chapters = listOf(AudiobookChapter("One", 0, 60), AudiobookChapter("Two", 60, 120))
    private val states = listOf(DownloadUiState(), DownloadUiState(DownloadButtonStatus.DOWNLOADED, downloadedBytes = 900L))
    private val tracks =
        listOf(
            AudiobookTrack(0, 0, 60, "One", "https://example.com/0.mp3", "audio/mpeg"),
            AudiobookTrack(1, 60, 60, "Two", "https://example.com/1.mp3", "audio/mpeg"),
        )
    private val book = ChapterDownloadBook(chapters, tracks, 120.0, states)

    @Test
    fun `a download or a cancel starts right away, and asks nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(downloads.onAction(InFlightActions(this), "lib", "book", ChapterDownloadAction.Download(0), book))
            assertNull(downloads.onAction(InFlightActions(this), "lib", "book", ChapterDownloadAction.Cancel(1), book))
            coVerify { download("lib", "book", 0, false) }
            coVerify { cancel("lib", "book", 1) }
        }

    @Test
    fun `a delete only says what it would remove, and deletes once confirmed`() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(
                DeleteDownloadTarget.Chapter(1, "Two", 900L),
                downloads.onAction(InFlightActions(this), "lib", "book", ChapterDownloadAction.Delete(1), book),
            )
            coVerify(exactly = 0) { delete(any(), any(), any()) }
            downloads.delete("lib", "book", 1)
            coVerify { delete("lib", "book", 1) }
        }

    @Test
    fun `deleting a chapter whose file holds the whole book says so`() =
        runTest(UnconfinedTestDispatcher()) {
            val singleFile = listOf(AudiobookTrack(0, 0, 120, "Book", "https://example.com/book.m4b", "audio/mp4"))
            val target =
                downloads.onAction(
                    InFlightActions(this),
                    "lib",
                    "book",
                    ChapterDownloadAction.Delete(1),
                    ChapterDownloadBook(chapters, singleFile, 120.0, states),
                )
            assertEquals(DeleteDownloadTarget.Chapter(1, "Two", 900L, sharedWith = 1, removesWholeBook = true), target)
        }

    @Test
    fun `there's nothing to delete for a chapter the book doesn't have`() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(downloads.onAction(InFlightActions(this), "lib", "book", ChapterDownloadAction.Delete(5), book))
        }
}
