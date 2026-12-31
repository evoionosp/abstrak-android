package org.evoionosp.abstrak.playback

import android.util.Log
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkUseCase
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackBookmarksTest {
    private val book = testAudiobook(id = "book-1").copy(title = "Dune")
    private val repository = FakeBookmarkRepository()
    private val scheduler = FakeBookmarkSyncScheduler()

    private fun bookmarks(
        state: PlaybackState,
        playerPositionSeconds: Double?,
    ): PlaybackBookmarks {
        val connection = mockk<PlaybackConnection>()
        every { connection.playbackState } returns MutableStateFlow(state)
        every { connection.currentBookPositionSeconds() } returns playerPositionSeconds
        val observe = mockk<ObserveAudiobookDetailUseCase>()
        every { observe("lib-1", "book-1") } returns
            flowOf(
                AudiobookDetail(
                    audiobook = book,
                    description = null,
                    chapters = listOf(AudiobookChapter(title = "Chapter 1", startInSeconds = 0, endInSeconds = 600)),
                    tracks = emptyList(),
                    refreshedAtMillis = 0L,
                ),
            )
        return PlaybackBookmarks(
            context = ApplicationProvider.getApplicationContext(),
            playbackConnection = connection,
            observeAudiobookDetail = observe,
            addBookmark = AddBookmarkUseCase(repository, scheduler, WallClock { 7L }, EnglishNames),
        )
    }

    @Test
    fun `the notification's button bookmarks the second the player is at and says so`() =
        runTest {
            val result =
                bookmarks(PlaybackState(audiobook = book, currentBookPositionSeconds = 100.0), playerPositionSeconds = 252.6)
                    .addAtPlaybackPosition()
            val added = Bookmark("book-1", 252.0, "Chapter 1 · 4:12", 7L)
            assertEquals(AddBookmarkResult.Added(added), result)
            assertEquals(listOf(added), repository.bookmarks.value)
            assertEquals(1, scheduler.scheduled)
            assertEquals("Bookmarked: Chapter 1 · 4:12", ShadowToast.getTextOfLatestToast())
        }

    @Test
    fun `without the player's reading, the last known position stands in`() =
        runTest {
            bookmarks(PlaybackState(audiobook = book, currentBookPositionSeconds = 65.4), playerPositionSeconds = null)
                .addAtPlaybackPosition()
            assertEquals(
                65.0,
                repository.bookmarks.value
                    .single()
                    .timeSeconds,
                0.0,
            )
        }

    @Test
    fun `a second already bookmarked is left alone, with a toast saying so`() =
        runTest {
            repository.bookmarks.value = listOf(Bookmark("book-1", 252.0, "Mine", 1L))
            val result = bookmarks(PlaybackState(audiobook = book), playerPositionSeconds = 252.9).addAtPlaybackPosition()
            assertEquals(AddBookmarkResult.AlreadyBookmarked(Bookmark("book-1", 252.0, "Mine", 1L)), result)
            assertEquals("This moment is already bookmarked", ShadowToast.getTextOfLatestToast())
        }

    @Test
    fun `a bookmark the device couldn't store says so, and its cause is logged`() =
        runTest {
            val diskFull = IllegalStateException("disk full")
            repository.addFailsWith = diskFull
            val logged = CapturingTree().also(Timber::plant)
            try {
                val result = bookmarks(PlaybackState(audiobook = book), playerPositionSeconds = 252.6).addAtPlaybackPosition()
                assertTrue(result is AddBookmarkResult.Failed)
                val entry = logged.entries.single { it.priority >= Log.WARN }
                assertEquals(Log.WARN, entry.priority)
                assertEquals("Adding a bookmark to book-1 failed", entry.message.lines().first())
                assertSame(diskFull, entry.throwable)
                assertEquals(
                    listOf("Showed error NOT_SAVED on Add bookmark"),
                    logged.entries.filter { it.priority == Log.INFO }.map { it.message },
                )
            } finally {
                Timber.uproot(logged)
            }
            assertEquals("Couldn't save the bookmark on this device", ShadowToast.getTextOfLatestToast())
        }

    @Test
    fun `while the next book loads, it bookmarks nothing and says the book is still loading`() =
        runTest {
            val loading = PlaybackState(audiobook = book, status = PlaybackStatus.PREPARING, currentBookPositionSeconds = 30.0)
            assertNull(bookmarks(loading, playerPositionSeconds = null).addAtPlaybackPosition())
            assertEquals(emptyList<Bookmark>(), repository.bookmarks.value)
            assertEquals("The book is still loading. Bookmark it once it plays.", ShadowToast.getTextOfLatestToast())
        }

    @Test
    fun `with no book loaded, nothing happens`() =
        runTest {
            assertNull(bookmarks(PlaybackState(), playerPositionSeconds = null).addAtPlaybackPosition())
            assertEquals(emptyList<Bookmark>(), repository.bookmarks.value)
            assertNull(ShadowToast.getLatestToast())
        }
}
