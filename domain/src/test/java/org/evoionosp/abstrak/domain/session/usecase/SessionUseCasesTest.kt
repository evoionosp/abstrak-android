package org.evoionosp.abstrak.domain.session.usecase
import app.cash.turbine.test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.testing.FakeBookmarkRepository
import org.evoionosp.abstrak.domain.testing.FakeBookmarkSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakePendingProgressStore
import org.evoionosp.abstrak.domain.testing.FakeProgressSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionUseCasesTest {
    private val session =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
        )

    @Test
    fun `signing in as another account clears the last one's data first`() =
        runTest {
            val store = FakeSessionStore(session)
            var cleared = 0
            store.clearSession() // the server ended it
            testSaveSessionUseCase(store, catalogCleaner = { cleared++ })(session.copy(userId = "someone-else", accessToken = "t2"))
            assertEquals(1, cleared)
        }

    @Test
    fun `the same account signing back in after its session expired keeps its data`() =
        runTest {
            val store = FakeSessionStore(session)
            var cleared = 0
            store.clearSession()
            testSaveSessionUseCase(
                store,
                catalogCleaner = { cleared++ },
            )(session.copy(accessToken = "fresh-token", refreshToken = "fresh-refresh"))
            assertEquals(0, cleared)
        }

    @Test
    fun `a sign-in over another account's data that couldn't be removed installs nothing, and the next one tries again`() =
        runTest {
            val store = FakeSessionStore(session)
            store.clearSession() // the server ended it
            val someoneElse = session.copy(userId = "someone-else", accessToken = "t2")
            var failing = true
            var cleared = 0
            val save =
                testSaveSessionUseCase(store, catalogCleaner = {
                    if (failing) throw IllegalStateException("disk full")
                    cleared++
                })
            assertNull(save(someoneElse))
            assertNull(store.session.first())
            // the data is still the last account's, so it is removed before anyone else signs in
            assertEquals(session.accountKey, store.dataOwner())
            failing = false
            assertEquals(someoneElse.accessToken, save(someoneElse)?.accessToken)
            assertEquals(1, cleared)
            assertEquals(someoneElse.accountKey, store.dataOwner())
        }

    @Test
    fun `signing back in sends the progress and bookmarks kept through the expired session at once`() =
        runTest {
            val store = FakeSessionStore(session)
            store.clearSession()
            val queue = FakePendingProgressStore().apply { put("lib", "book", PlaybackProgress(60.0, 300.0, false, 5L)) }
            val progressScheduler = FakeProgressSyncScheduler()
            val bookmarks = FakeBookmarkRepository().apply { pendingChanges = true }
            val bookmarkScheduler = FakeBookmarkSyncScheduler()
            testSaveSessionUseCase(
                store,
                pendingProgressStore = queue,
                progressSyncScheduler = progressScheduler,
                bookmarkRepository = bookmarks,
                bookmarkSyncScheduler = bookmarkScheduler,
            )(session.copy(accessToken = "fresh-token"))
            assertEquals(1, progressScheduler.scheduleNowCount)
            assertEquals(1, bookmarkScheduler.scheduledNow)
        }

    @Test
    fun `a sign-in refused over uncleared data schedules nothing`() =
        runTest {
            val store = FakeSessionStore(session)
            store.clearSession()
            val progressScheduler = FakeProgressSyncScheduler()
            val queue = FakePendingProgressStore().apply { put("lib", "book", PlaybackProgress(60.0, 300.0, false, 5L)) }
            testSaveSessionUseCase(
                store,
                catalogCleaner = { throw IllegalStateException("disk full") },
                pendingProgressStore = queue,
                progressSyncScheduler = progressScheduler,
            )(session.copy(userId = "someone-else"))
            assertEquals(0, progressScheduler.scheduleNowCount + progressScheduler.scheduleCount)
        }

    @Test
    fun `after a logout the next sign-in starts clean, whoever it is`() =
        runTest {
            val store = FakeSessionStore(session)
            logoutUseCase(store)()
            assertEquals(null, store.dataOwner())
        }

    @Test
    fun `a logout whose wipe failed leaves the data the account's, so another account must remove it first`() =
        runTest {
            val store = FakeSessionStore(session)
            LogoutUserUseCase(
                playerLogoutHandler = PlayerLogoutHandler { },
                sessionStore = store,
                pendingBookmarksFlusher = PendingBookmarksFlusher { },
                clearAccountData =
                    ClearAccountDataUseCase(
                        DownloadStore { },
                        CoverArtCache { },
                        LocalCatalogCleaner { throw IllegalStateException("disk full") },
                        AccountDataLock(),
                    ),
            )()
            assertNull(store.session.first())
            assertEquals(session.accountKey, store.dataOwner())
            var cleared = 0
            testSaveSessionUseCase(store, catalogCleaner = { cleared++ })(session.copy(userId = "someone-else"))
            assertEquals(1, cleared)
        }

    @Test
    fun `the wipe waits for a progress write already under way`() =
        runTest {
            val lock = AccountDataLock()
            val writing = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val events = mutableListOf<String>()
            val write =
                launch {
                    lock.withLock {
                        writing.complete(Unit)
                        finish.await()
                        events += "write"
                    }
                }
            writing.await()
            val wipe =
                launch { ClearAccountDataUseCase(DownloadStore { }, CoverArtCache { }, LocalCatalogCleaner { events += "wipe" }, lock)() }
            advanceUntilIdle()
            assertEquals(emptyList<String>(), events)
            finish.complete(Unit)
            write.join()
            wipe.join()
            assertEquals(listOf("write", "wipe"), events)
        }

    @Test
    fun `save and observe round-trip the stored session`() =
        runTest {
            val store = FakeSessionStore(null)
            val stored = testSaveSessionUseCase(store)(session)
            assertEquals(session, stored?.copy(signInId = ""))
            ObserveSessionUseCase(store)().test {
                assertEquals(stored, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(stored, GetCurrentSessionUseCase(store)())
        }

    @Test
    fun `every sign-in is its own, even to the same account`() =
        runTest {
            val store = FakeSessionStore(null)
            val save = testSaveSessionUseCase(store)
            val first = save(session)!!
            store.clearSession()
            val second = save(session)!!
            assertTrue(first.signInId.isNotEmpty())
            assertNotEquals(first.signInKey, second.signInKey)
            assertEquals(first.accountKey, second.accountKey)
        }

    @Test
    fun `get current session returns null when signed out`() =
        runTest {
            assertNull(GetCurrentSessionUseCase(FakeSessionStore(null))())
        }

    @Test
    fun `logout ends the stored session but keeps the last server url`() =
        runTest {
            val store = FakeSessionStore(session)
            logoutUseCase(store)()
            assertNull(store.session.first())
            assertEquals("https://example.com", store.lastServerUrl.first())
        }

    @Test
    fun `observe last server url emits the most recent server`() =
        runTest {
            val store = FakeSessionStore(session)
            ObserveLastServerUrlUseCase(store)().test {
                assertEquals("https://example.com", awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun logoutUseCase(sessionStore: SessionStore) =
        LogoutUserUseCase(
            playerLogoutHandler = PlayerLogoutHandler { },
            sessionStore = sessionStore,
            pendingBookmarksFlusher = PendingBookmarksFlusher { },
            clearAccountData = ClearAccountDataUseCase(DownloadStore { }, CoverArtCache { }, LocalCatalogCleaner { }, AccountDataLock()),
        )
}
