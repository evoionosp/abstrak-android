package org.evoionosp.abstrak.data.session
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.session.LoginSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LastBookDataStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The session's own file: what keeps the last book out of backups, as the session is. */
    private val preferences: SharedPreferences = SessionPreferences.create(context)

    private fun TestScope.newStore(preferences: SharedPreferences = this@LastBookDataStoreTest.preferences) =
        LastBookDataStore(preferences, UnconfinedTestDispatcher(testScheduler))

    private val book =
        LastBook(
            accountKey = "https://example.com|user-1",
            libraryId = "lib-1",
            audiobookId = "book-1",
            place = PlaybackProgress(4_321.25, 36_000.0, isFinished = false, lastUpdateMillis = 1_700_000_000_123L),
        )

    @After
    fun tearDown() {
        preferences.edit().clear().commit()
    }

    @Test
    fun `the last book outlasts the process, exactly`() =
        runTest {
            newStore().put(book)
            assertEquals(book, newStore().get())
        }

    @Test
    fun `a place is recorded only while it's the last book's`() =
        runTest {
            val store = newStore()
            store.put(book)
            val later = PlaybackProgress(5_000.0, null, isFinished = true, lastUpdateMillis = 1_700_000_100_000L)
            store.recordPlace("book-2", later)
            assertEquals(book, store.get())
            store.recordPlace("book-1", later)
            assertEquals(book.copy(place = later), newStore().get())
        }

    @Test
    fun `forgetting a book that isn't the last book any more leaves the newer one`() =
        runTest {
            val store = newStore()
            store.put(book)
            store.forget("book-2")
            assertEquals(book, store.get())
            store.forget("book-1")
            assertNull(newStore().get())
        }

    @Test
    fun `it shares the session's file without touching the session`() =
        runTest {
            val sessions = SessionDataStore(preferences, UnconfinedTestDispatcher(testScheduler))
            val session = LoginSession("access", "refresh", "user-1", "demo", "https://example.com", signInId = "sign-in-1")
            sessions.saveSession(session)
            val store = newStore()
            store.put(book)
            // ending the session isn't a logout: the logout forgets the last book in its own step
            sessions.clearSession()
            assertEquals(book, store.get())
            sessions.saveSession(session)
            store.clear()
            assertNull(store.get())
            assertEquals("sign-in-1", SessionDataStore(preferences, UnconfinedTestDispatcher(testScheduler)).session.first()?.signInId)
        }

    @Test
    fun `a write that fails leaves a warning, and a clear that fails throws for the logout to report`() =
        runTest {
            val editor = mockk<SharedPreferences.Editor>(relaxed = true)
            every { editor.commit() } returns false
            val failing = mockk<SharedPreferences>()
            every { failing.edit() } returns editor
            every { failing.getString(any(), any()) } returns null
            val logged = CapturingTree().also(Timber::plant)
            try {
                newStore(failing).put(book)
                assertTrue(logged.entries.single().priority == Log.WARN)
                try {
                    newStore(failing).clear()
                    fail("a failed clear should throw")
                } catch (_: IOException) {
                }
            } finally {
                Timber.uproot(logged)
            }
        }
}
