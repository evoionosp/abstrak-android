package org.evoionosp.abstrak.domain.session.usecase
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            val clear = ClearAccountDataUseCase(DownloadStore { cleared++ }, CoverArtCache { }, LocalCatalogCleaner { })
            store.clearSession() // the server ended it
            SaveSessionUseCase(store, clear)(session.copy(userId = "someone-else", accessToken = "t2"))
            assertEquals(1, cleared)
        }

    @Test
    fun `the same account signing back in after its session expired keeps its data`() =
        runTest {
            val store = FakeSessionStore(session)
            var cleared = 0
            val clear = ClearAccountDataUseCase(DownloadStore { cleared++ }, CoverArtCache { }, LocalCatalogCleaner { })
            store.clearSession()
            SaveSessionUseCase(store, clear)(session.copy(accessToken = "fresh-token", refreshToken = "fresh-refresh"))
            assertEquals(0, cleared)
        }

    @Test
    fun `after a logout the next sign-in starts clean, whoever it is`() =
        runTest {
            val store = FakeSessionStore(session)
            logoutUseCase(store)()
            assertEquals(null, store.dataOwner())
        }

    @Test
    fun `save and observe round-trip the stored session`() =
        runTest {
            val store = FakeSessionStore(null)
            val stored =
                SaveSessionUseCase(store, ClearAccountDataUseCase(DownloadStore { }, CoverArtCache { }, LocalCatalogCleaner { }))(session)
            assertEquals(session, stored)
            ObserveSessionUseCase(store)().test {
                assertEquals(session, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(session, GetCurrentSessionUseCase(store)())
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
            clearAccountData = ClearAccountDataUseCase(DownloadStore { }, CoverArtCache { }, LocalCatalogCleaner { }),
        )
}
