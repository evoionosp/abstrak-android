package org.evoionosp.abstrak.presentation.ui.download

import android.util.Log
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.testing.CapturingTree
import org.evoionosp.abstrak.presentation.ui.action.InFlightActions
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
class ChapterDownloadsTest {
    private val download = mockk<DownloadChapterUseCase>()
    private val cancel = mockk<CancelChapterDownloadUseCase>()
    private val delete = mockk<DeleteChapterDownloadUseCase>()
    private val downloads =
        ChapterDownloads(mockk(), download, cancel, delete, DownloadScopeCalculator()).also {
            coEvery { download(any(), any(), any()) } returns DownloadChapterResult.Enqueued(1)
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
            coVerify { download("lib", "book", 0) }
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
    fun `what the device can't do, as on a full disk, is logged and said, and the button works again`() =
        runTest(UnconfinedTestDispatcher()) {
            val logged = CapturingTree().also(Timber::plant)
            ShownErrors.forgetAll()
            val fullDisk = IllegalStateException("database or disk is full")
            coEvery { download(any(), any(), any()) } throws fullDisk
            coEvery { cancel(any(), any(), any()) } throws fullDisk
            coEvery { delete(any(), any(), any(), any()) } throws fullDisk
            val actions = InFlightActions<Any>(this)
            try {
                downloads.messages.test {
                    downloads.onAction(actions, "lib", "book", ChapterDownloadAction.Download(0), book)
                    assertEquals(SnackbarMessage(UiText.Resource(R.string.downloads_status_failed), SnackbarType.ERROR), awaitItem())
                    downloads.onAction(actions, "lib", "book", ChapterDownloadAction.Cancel(1), book)
                    assertEquals(SnackbarMessage(UiText.Resource(R.string.error_unknown), SnackbarType.ERROR), awaitItem())
                    downloads.delete("lib", "book", 1)
                    assertEquals(SnackbarMessage(UiText.Plural(R.plurals.downloads_delete_failed, 1), SnackbarType.ERROR), awaitItem())
                }
                advanceUntilIdle()
                assertEquals(emptySet<Any>(), actions.running.value)
                val warnings = logged.entries.filter { it.priority == Log.WARN }
                assertEquals(listOf<Throwable?>(fullDisk, fullDisk, fullDisk), warnings.map { it.throwable })
                assertTrue(warnings.all { "book" in it.message })
                assertEquals(3, logged.entries.count { it.message.startsWith("Showed error") })
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `there's nothing to delete for a chapter the book doesn't have`() =
        runTest(UnconfinedTestDispatcher()) {
            assertNull(downloads.onAction(InFlightActions(this), "lib", "book", ChapterDownloadAction.Delete(5), book))
        }
}
