package org.evoionosp.abstrak.domain.audiobook.usecase
import app.cash.turbine.test
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testChapter
import org.evoionosp.abstrak.domain.testing.testDetail
import org.evoionosp.abstrak.domain.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreLastBookUseCaseTest {
    private val session =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
            signInId = "sign-in-1",
        )
    private val book = testAudiobook()
    private val detail =
        testDetail(
            audiobook = book,
            tracks = listOf(testTrack(0, 0, 100), testTrack(1, 100, 200)),
            chapters = listOf(testChapter("One", 0, 150), testChapter("Two", 150, null)),
        )
    private val repository =
        FakeAudiobookRepository().apply {
            setAudiobooks("lib-1", listOf(book))
            setDetail("lib-1", "book-1", detail)
        }
    private val sessionStore = FakeSessionStore(session)
    private val lastBook = FakeLastBookStore(lastBookAt(120.0))
    private val restore = RestoreLastBookUseCase(lastBook, sessionStore, repository)

    private fun lastBookAt(
        seconds: Double,
        isFinished: Boolean = false,
        updatedAt: Long = 1_000L,
        accountKey: String = session.accountKey,
    ) = LastBook(accountKey, "lib-1", "book-1", PlaybackProgress(seconds, 300.0, isFinished, lastUpdateMillis = updatedAt))

    @Test
    fun `brings back the signed-in account's last book where the device had it, from the device alone`() =
        runTest {
            val restored = restore()!!
            assertEquals(book, restored.audiobook)
            assertEquals(detail, restored.detail)
            assertEquals(120.0, restored.positionSeconds, 0.0)
            assertEquals(1_000L, restored.placeUpdatedAtMillis)
            assertTrue(restored.canStartAtOnce)
            assertTrue(repository.fetchedProgressBooks.isEmpty())
            assertTrue(repository.refreshedDetails.isEmpty())
        }

    @Test
    fun `a book reset to the start comes back at its start`() =
        runTest {
            lastBook.lastBook = lastBookAt(0.0)
            assertEquals(0.0, restore()!!.positionSeconds, 0.0)
        }

    @Test
    fun `a finished book doesn't come back`() =
        runTest {
            lastBook.lastBook = lastBookAt(300.0, isFinished = true)
            assertNull(restore())
        }

    @Test
    fun `the same account signed in again, after its session expired, gets its last book back`() =
        runTest {
            // a sign-in of its own, to the same account
            sessionStore.saveSession(session.copy(accessToken = "access-2", signInId = "sign-in-2"))
            assertEquals(book, restore()!!.audiobook)
            assertEquals(lastBookAt(120.0), lastBook.lastBook)
        }

    @Test
    fun `another account's book never comes back, and is forgotten`() =
        runTest {
            lastBook.lastBook = lastBookAt(120.0, accountKey = session.copy(userId = "user-2").accountKey)
            assertNull(restore())
            assertNull(lastBook.lastBook)
        }

    @Test
    fun `nothing comes back with no one signed in`() =
        runTest {
            sessionStore.clearSession()
            assertNull(restore())
        }

    @Test
    fun `a book gone from the catalog doesn't come back, and is forgotten`() =
        runTest {
            repository.setAudiobooks("lib-1", emptyList())
            assertNull(restore())
            assertNull(lastBook.lastBook)
        }

    @Test
    fun `a book the device's record has finished since, on another device, doesn't come back`() =
        runTest {
            repository.deviceProgress.value =
                mapOf("book-1" to PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 2_000L))
            assertNull(restore())
        }

    @Test
    fun `a finish older than the last book's place doesn't keep it from coming back`() =
        runTest {
            repository.deviceProgress.value =
                mapOf("book-1" to PlaybackProgress(300.0, 300.0, isFinished = true, lastUpdateMillis = 500L))
            assertEquals(120.0, restore()!!.positionSeconds, 0.0)
        }

    @Test
    fun `the book's newer record, from another device, wins over the last book's place`() =
        runTest {
            repository.deviceProgress.value = mapOf("book-1" to PlaybackProgress(200.0, null, false, lastUpdateMillis = 2_000L))
            val restored = restore()!!
            assertEquals(200.0, restored.positionSeconds, 0.0)
            assertEquals(2_000L, restored.placeUpdatedAtMillis)
        }

    @Test
    fun `an older record of the book doesn't`() =
        runTest {
            repository.deviceProgress.value = mapOf("book-1" to PlaybackProgress(60.0, null, false, lastUpdateMillis = 500L))
            assertEquals(120.0, restore()!!.positionSeconds, 0.0)
        }

    @Test
    fun `a book the device knows no tracks of comes back, but can't start at once`() =
        runTest {
            repository.setDetail("lib-1", "book-1", null)
            val restored = restore()!!
            assertNull(restored.detail)
            assertFalse(restored.canStartAtOnce)
        }

    @Test
    fun `follows the device's record of the book`() =
        runTest {
            val restored = restore()!!
            restore.observeShelfPlace(restored).test {
                val newer = PlaybackProgress(250.0, null, false, lastUpdateMillis = 3_000L)
                repository.deviceProgress.value = mapOf("book-1" to newer)
                assertEquals(newer, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `waits until the book leaves the catalog, then forgets it`() =
        runTest {
            val restored = restore()!!
            val gone = async { restore.awaitGone(restored) }
            runCurrent()
            assertFalse(gone.isCompleted)
            repository.setAudiobooks("lib-1", emptyList())
            gone.await()
            assertNull(lastBook.lastBook)
        }
}
