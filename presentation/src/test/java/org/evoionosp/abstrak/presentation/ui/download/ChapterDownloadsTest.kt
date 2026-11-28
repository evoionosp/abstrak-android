package org.evoionosp.abstrak.presentation.ui.download

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.download.DownloadScopeCalculator
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.CancelChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteChapterDownloadUseCase
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterResult
import org.evoionosp.abstrak.domain.download.usecase.DownloadChapterUseCase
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

    @Test
    fun `a download or a cancel starts right away, and asks nothing`() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(downloads.onAction(this, "lib", "book", ChapterDownloadAction.Download(0), chapters, states))
            assertNull(downloads.onAction(this, "lib", "book", ChapterDownloadAction.Cancel(1), chapters, states))
            coVerify { download("lib", "book", 0, false) }
            coVerify { cancel("lib", "book", 1) }
        }

    @Test
    fun `a delete only says what it would remove, and deletes once confirmed`() =
        runTest(UnconfinedTestDispatcher()) {
            assertEquals(
                DeleteDownloadTarget.Chapter(1, "Two", 900L),
                downloads.onAction(this, "lib", "book", ChapterDownloadAction.Delete(1), chapters, states),
            )
            coVerify(exactly = 0) { delete(any(), any(), any()) }
            downloads.delete("lib", "book", 1)
            coVerify { delete("lib", "book", 1) }
        }

    @Test
    fun `there's nothing to delete for a chapter the book doesn't have`() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(downloads.onAction(this, "lib", "book", ChapterDownloadAction.Delete(5), chapters, states))
        }
}
