package org.evoionosp.abstrak.presentation.bookdetails
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.usecase.ObserveBookmarksUseCase
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeDownloadRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookDetailsSnapshotTest {
    private val book = Audiobook("book-1", "lib-1", "Dune", "Frank Herbert", "", null, 300L)
    private val catalog = FakeAudiobookRepository()
    private val bookmarks = FakeBookmarkRepository()
    private val downloads = FakeDownloadRepository()

    private fun snapshot(details: ObserveAudiobookDetailUseCase = ObserveAudiobookDetailUseCase(catalog)) =
        BookDetailsSnapshot(
            ObserveAudiobookUseCase(catalog),
            details,
            ObserveBookProgressUseCase(catalog),
            ObserveBookmarksUseCase(bookmarks),
            ObserveBookDownloadsUseCase(downloads),
        )

    @Test
    fun `the page opening on a book takes what the device has of it, once`() =
        runTest {
            val detail =
                AudiobookDetail(book, "A desert planet.", listOf(AudiobookChapter("One", 0, 300)), emptyList(), 0L)
            val place = PlaybackProgress(120.0, 300.0, isFinished = false, lastUpdateMillis = 5L)
            val mark = Bookmark("book-1", 60.0, "Spice", createdAtMillis = 1L)
            val track = TrackDownload("book-1", 0, DownloadStatus.COMPLETED, 10L, 10L, null)
            catalog.setAudiobooks("lib-1", listOf(book.copy(progressSeconds = 120.0)))
            catalog.setDetail("lib-1", "book-1", detail)
            catalog.deviceProgress.value = mapOf("book-1" to place)
            bookmarks.bookmarks.value = listOf(mark)
            downloads.setTracks("book-1", listOf(track))
            val snapshot = snapshot()
            snapshot.read(book)
            val read = snapshot.take("lib-1", "book-1")!!
            assertTrue(read.isRead)
            // the catalog's copy, as the page's own read gives it, rather than the card's
            assertEquals(120.0, read.audiobook.progressSeconds)
            assertEquals(detail, read.detail)
            assertEquals(place, read.progress)
            assertEquals(listOf(mark), read.bookmarks)
            assertEquals(listOf(track), read.downloads)
            assertNull(snapshot.take("lib-1", "book-1"))
        }

    @Test
    fun `another book's page takes nothing`() =
        runTest {
            val snapshot = snapshot()
            snapshot.read(book)
            assertNull(snapshot.take("lib-1", "book-2"))
            assertNull(snapshot.take("lib-2", "book-1"))
            assertEquals(book, snapshot.take("lib-1", "book-1")?.audiobook)
        }

    @Test
    fun `until the device answers, the page opens on the copy it was opened from`() =
        runTest {
            val snapshot = snapshot(details = ObserveAudiobookDetailUseCase(NeverAnsweringDetails(catalog)))
            val reading = launch { snapshot.read(book) }
            runCurrent()
            val opened = snapshot.take("lib-1", "book-1")!!
            assertFalse(opened.isRead)
            assertEquals(book, opened.audiobook)
            assertNull(opened.detail)
            reading.cancel()
        }

    @Test
    fun `a book the catalog no longer has keeps the copy it was opened from`() =
        runTest {
            val snapshot = snapshot()
            snapshot.read(book)
            val read = snapshot.take("lib-1", "book-1")!!
            assertTrue(read.isRead)
            assertEquals(book, read.audiobook)
        }

    @Test
    fun `a book opened while another was still read is the one its page takes`() =
        runTest {
            val slow = snapshot(details = ObserveAudiobookDetailUseCase(NeverAnsweringDetails(catalog, "book-1")))
            val first = launch { slow.read(book) }
            runCurrent()
            val other = book.copy(id = "book-2", title = "Children of Dune")
            slow.read(other)
            first.cancel()
            assertNull(slow.take("lib-1", "book-1"))
            assertEquals(other, slow.take("lib-1", "book-2")?.audiobook)
        }
}

/** The device's catalog, whose details of [audiobookId] (of every book, when null) never come off the disk. */
private class NeverAnsweringDetails(
    private val inner: FakeAudiobookRepository,
    private val audiobookId: String? = null,
) : AudiobookRepository by inner {
    override fun observeAudiobookDetail(
        libraryId: String,
        audiobookId: String,
    ): Flow<AudiobookDetail?> =
        if (this.audiobookId == null || this.audiobookId == audiobookId) {
            flow { awaitCancellation() }
        } else {
            inner.observeAudiobookDetail(libraryId, audiobookId)
        }
}
