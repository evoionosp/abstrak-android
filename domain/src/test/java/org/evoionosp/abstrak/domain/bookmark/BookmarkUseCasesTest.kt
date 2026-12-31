package org.evoionosp.abstrak.domain.bookmark

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.repository.BookmarkSyncResult
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.DeleteBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RefreshBookmarksUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RenameBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.RestoreBookmarkUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SchedulePendingBookmarkSyncUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.SendPendingBookmarksBeforeSignOut
import org.evoionosp.abstrak.domain.bookmark.usecase.SyncBookmarksUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkUseCasesTest {
    private val repository = FakeBookmarkRepository()
    private val scheduler = FakeBookmarkSyncScheduler()
    private val clock = WallClock { 1_700_000_000_000L }
    private val chapters = listOf(AudiobookChapter("Chapter 1", startInSeconds = 0, endInSeconds = 600))
    private val session =
        LoginSession(accessToken = "token", refreshToken = null, userId = "u", username = "demo", baseUrl = "https://abs.example")

    private fun getValidSession(signedIn: Boolean = true): GetValidSessionUseCase =
        mockk { coEvery { this@mockk.invoke() } returns if (signedIn) session else null }

    @Test
    fun `adding bookmarks the whole second, titled after the chapter, and queues it for the server`() =
        runTest {
            val result = AddBookmarkUseCase(repository, scheduler, clock, EnglishNames)("book", "Dune", chapters, positionSeconds = 252.8)
            val expected = Bookmark("book", 252.0, "Chapter 1 · 4:12", 1_700_000_000_000L)
            assertEquals(AddBookmarkResult.Added(expected), result)
            assertEquals(listOf(expected), repository.observeBookmarks("book").first())
            assertEquals(1, scheduler.scheduled)
        }

    @Test
    fun `where the server has no title, a bookmark is named as the app names the chapter, or the book`() =
        runTest {
            val chapters =
                listOf(
                    AudiobookChapter("Opening", startInSeconds = 0, endInSeconds = 30),
                    AudiobookChapter(title = null, startInSeconds = 30, endInSeconds = 4_000),
                )
            val add = AddBookmarkUseCase(repository, scheduler, clock, EnglishNames)
            assertEquals("Chapter 2 · 4:12", add("book", "Dune", chapters, positionSeconds = 282.0).bookmark.title)
            assertEquals("Untitled · 0:05", add("book", null, emptyList(), positionSeconds = 5.0).bookmark.title)
        }

    @Test
    fun `adding where a bookmark already has that second adds nothing`() =
        runTest {
            val existing = Bookmark("book", 252.0, "Mine", 1L)
            repository.bookmarks.value = listOf(existing)
            val result = AddBookmarkUseCase(repository, scheduler, clock, EnglishNames)("book", "Dune", chapters, positionSeconds = 252.4)
            assertEquals(AddBookmarkResult.AlreadyBookmarked(existing), result)
            assertEquals(listOf(existing), repository.bookmarks.value)
            assertEquals(0, scheduler.scheduled)
        }

    @Test
    fun `a bookmark the device can't store comes back failed, with the cause for the caller to log`() =
        runTest {
            val diskFull = IllegalStateException("disk full")
            repository.addFailsWith = diskFull
            val result = AddBookmarkUseCase(repository, scheduler, clock, EnglishNames)("book", "Dune", chapters, positionSeconds = 252.8)
            assertEquals(AddBookmarkResult.Failed(Bookmark("book", 252.0, "Chapter 1 · 4:12", 1_700_000_000_000L), diskFull), result)
            assertEquals(0, scheduler.scheduled)
        }

    @Test
    fun `a position before the start bookmarks the start`() =
        runTest {
            val result = AddBookmarkUseCase(repository, scheduler, clock, EnglishNames)("book", "Dune", chapters, positionSeconds = -2.0)
            assertEquals(0.0, result.bookmark.timeSeconds, 0.0)
        }

    @Test
    fun `renaming trims the title and ignores a blank or unchanged one`() =
        runTest {
            val bookmark = Bookmark("book", 10.0, "Old", 1L)
            repository.bookmarks.value = listOf(bookmark)
            val rename = RenameBookmarkUseCase(repository, scheduler)
            rename(bookmark, "   ")
            rename(bookmark, " Old ")
            assertEquals(0, scheduler.scheduled)
            rename(bookmark, "  The duel  ")
            assertEquals(
                "The duel",
                repository.bookmarks.value
                    .single()
                    .title,
            )
            assertEquals(1, scheduler.scheduled)
        }

    @Test
    fun `deleting and undoing both queue the change`() =
        runTest {
            val bookmark = Bookmark("book", 10.0, "Mark", 1L)
            repository.bookmarks.value = listOf(bookmark)
            DeleteBookmarkUseCase(repository, scheduler)(bookmark)
            assertEquals(emptyList<Bookmark>(), repository.bookmarks.value)
            RestoreBookmarkUseCase(repository, scheduler)(bookmark)
            assertEquals(listOf(bookmark), repository.bookmarks.value)
            assertEquals(2, scheduler.scheduled)
        }

    @Test
    fun `syncing with nothing to send and nothing to read does not need a session`() =
        runTest {
            val result = SyncBookmarksUseCase(repository, getValidSession(signedIn = false))(pull = false)
            assertEquals(BookmarkSyncResult.DONE, result)
            assertTrue(repository.syncCalls.isEmpty())
        }

    @Test
    fun `syncing sends through the signed-in session, and reports a signed-out one`() =
        runTest {
            repository.pendingChanges = true
            assertEquals(BookmarkSyncResult.SIGNED_OUT, SyncBookmarksUseCase(repository, getValidSession(signedIn = false))(pull = true))
            assertEquals(BookmarkSyncResult.DONE, SyncBookmarksUseCase(repository, getValidSession())(pull = true))
            assertEquals(listOf(FakeBookmarkRepository.SyncCall("https://abs.example", "token", pull = true)), repository.syncCalls)
        }

    @Test
    fun `a run that ends signed out while a session is still there tries again`() =
        runTest {
            repository.pendingChanges = true
            repository.syncResult = BookmarkSyncResult.SIGNED_OUT
            // a 401 the authenticator couldn't fix for now: the session is still there
            assertEquals(BookmarkSyncResult.RETRY, SyncBookmarksUseCase(repository, getValidSession())(pull = false))
            val endsSignedOut = mockk<GetValidSessionUseCase> { coEvery { this@mockk.invoke() } returnsMany listOf(session, null) }
            assertEquals(BookmarkSyncResult.SIGNED_OUT, SyncBookmarksUseCase(repository, endsSignedOut)(pull = false))
        }

    @Test
    fun `a refresh that can't reach the server leaves the queued changes to the background sync`() =
        runTest {
            repository.pendingChanges = true
            repository.syncResult = BookmarkSyncResult.RETRY
            val refresh =
                RefreshBookmarksUseCase(
                    SyncBookmarksUseCase(repository, getValidSession()),
                    SchedulePendingBookmarkSyncUseCase(repository, scheduler),
                    GetCurrentSessionUseCase(FakeSessionStore(session)),
                )
            assertEquals(BookmarkSyncResult.RETRY, refresh())
            assertEquals(1, scheduler.scheduled)
        }

    @Test
    fun `refreshing reads the server's bookmarks at most every half minute, and always sends`() =
        runTest {
            var now = 1_000_000L
            val refresh =
                RefreshBookmarksUseCase(
                    SyncBookmarksUseCase(repository, getValidSession()),
                    SchedulePendingBookmarkSyncUseCase(repository, scheduler),
                    GetCurrentSessionUseCase(FakeSessionStore(session)),
                    clock = WallClock { now },
                )
            refresh()
            now += 10_000L
            repository.pendingChanges = true
            refresh()
            now += 30_000L
            refresh()
            assertEquals(listOf(true, false, true), repository.syncCalls.map { it.pull })
        }

    @Test
    fun `a new sign-in reads its bookmarks at once, however recently the last one did`() =
        runTest {
            val sessions = FakeSessionStore(session.copy(signInId = "a"))
            val refresh =
                RefreshBookmarksUseCase(
                    SyncBookmarksUseCase(repository, getValidSession()),
                    SchedulePendingBookmarkSyncUseCase(repository, scheduler),
                    GetCurrentSessionUseCase(sessions),
                    clock = WallClock { 1_000_000L },
                )
            refresh()
            // signed out, and someone signed in again a moment later: their table was just emptied
            sessions.clearSession()
            sessions.saveSession(session.copy(accessToken = "theirs", userId = "user-9", signInId = "b"))
            refresh()
            assertEquals(listOf(true, true), repository.syncCalls.map { it.pull })
        }

    @Test
    fun `scheduling only happens with changes queued, right away when asked`() =
        runTest {
            val schedule = SchedulePendingBookmarkSyncUseCase(repository, scheduler)
            schedule(immediately = true)
            assertEquals(0, scheduler.scheduledNow)
            repository.pendingChanges = true
            schedule(immediately = true)
            schedule()
            assertEquals(1, scheduler.scheduledNow)
            assertEquals(1, scheduler.scheduled)
        }

    @Test
    fun `signing out first sends the queued changes`() =
        runTest {
            repository.pendingChanges = true
            SendPendingBookmarksBeforeSignOut(SyncBookmarksUseCase(repository, getValidSession())).flush()
            assertEquals(listOf(FakeBookmarkRepository.SyncCall("https://abs.example", "token", pull = false)), repository.syncCalls)
        }
}
