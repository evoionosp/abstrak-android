package org.evoionosp.abstrak.domain.session.usecase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.bookmark.sync.PendingBookmarksFlusher
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.DownloadStore
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.LogoutStep
import org.evoionosp.abstrak.domain.session.LogoutStepFailure
import org.evoionosp.abstrak.domain.session.PlayerLogoutHandler
import org.evoionosp.abstrak.domain.session.SessionChangeLock
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.stats.sync.PendingListeningFlusher
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogoutUserUseCaseTest {
    private val invocations = mutableListOf<LogoutStep>()
    private val playerLogoutHandler =
        object : PlayerLogoutHandler {
            var failWith: Exception? = null

            override suspend fun onLogout() {
                invocations += LogoutStep.STOP_PLAYBACK
                failWith?.let { throw it }
            }
        }
    private val sessionStore =
        object : SessionStore {
            private val sessionState = MutableStateFlow<LoginSession?>(signedInSession())
            override val session: Flow<LoginSession?> = sessionState
            override val lastServerUrl: Flow<String?> = MutableStateFlow("https://example.com")

            override suspend fun saveSession(session: LoginSession): LoginSession {
                sessionState.value = session
                return session
            }

            override suspend fun clearSession() {
                invocations += LogoutStep.CLEAR_SESSION
                sessionState.value = null
            }

            var forgetFailsWith: Exception? = null

            override suspend fun clearDataOwner() {
                invocations += LogoutStep.FORGET_DATA_OWNER
                forgetFailsWith?.let { throw it }
            }
        }
    private val downloadStore =
        object : DownloadStore {
            override suspend fun deleteAll() {
                invocations += LogoutStep.DELETE_DOWNLOADS
            }
        }
    private val coverArtCache =
        object : CoverArtCache {
            var failWith: Exception? = null

            override suspend fun clear() {
                invocations += LogoutStep.CLEAR_COVER_ART_CACHE
                failWith?.let { throw it }
            }
        }
    private val localCatalogCleaner =
        object : LocalCatalogCleaner {
            override suspend fun clear() {
                invocations += LogoutStep.CLEAR_CATALOG_CACHE
            }
        }
    private val lastBookStore =
        object : LastBookStore by FakeLastBookStore() {
            override suspend fun clear() {
                invocations += LogoutStep.FORGET_LAST_BOOK
            }
        }
    private val pendingBookmarksFlusher =
        PendingBookmarksFlusher { invocations += LogoutStep.SEND_BOOKMARKS }
    private val pendingListeningFlusher =
        PendingListeningFlusher { invocations += LogoutStep.SEND_LISTENING }
    private val useCase =
        LogoutUserUseCase(
            playerLogoutHandler = playerLogoutHandler,
            sessionStore = sessionStore,
            pendingBookmarksFlusher = pendingBookmarksFlusher,
            pendingListeningFlusher = pendingListeningFlusher,
            sessionChangeLock = SessionChangeLock(),
            clearAccountData =
                ClearAccountDataUseCase(downloadStore, coverArtCache, localCatalogCleaner, AccountDataLock(), lastBookStore),
        )

    @Test
    fun `runs logout steps in order`() =
        runTest {
            val result = useCase()
            assertEquals(
                listOf(
                    LogoutStep.STOP_PLAYBACK,
                    LogoutStep.SEND_BOOKMARKS,
                    LogoutStep.SEND_LISTENING,
                    LogoutStep.CLEAR_SESSION,
                    LogoutStep.DELETE_DOWNLOADS,
                    LogoutStep.CLEAR_COVER_ART_CACHE,
                    LogoutStep.CLEAR_CATALOG_CACHE,
                    LogoutStep.FORGET_LAST_BOOK,
                    LogoutStep.FORGET_DATA_OWNER,
                ),
                invocations,
            )
            assertTrue(result.isFullyClean)
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `runs remaining steps and reports failures when a step throws`() =
        runTest {
            playerLogoutHandler.failWith = RuntimeException("player boom")
            coverArtCache.failWith = RuntimeException("cache boom")
            val result = useCase()
            // the data wasn't all removed, so it stays the account's: its owner isn't forgotten
            assertEquals(LogoutStep.values().toList() - LogoutStep.FORGET_DATA_OWNER, invocations)
            assertEquals(
                listOf(LogoutStep.STOP_PLAYBACK, LogoutStep.CLEAR_COVER_ART_CACHE),
                result.failedSteps,
            )
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `each failed step comes back with what it threw, for the caller to log`() =
        runTest {
            val playerBoom = RuntimeException("player boom")
            val cacheBoom = RuntimeException("cache boom")
            playerLogoutHandler.failWith = playerBoom
            coverArtCache.failWith = cacheBoom
            assertEquals(
                listOf(
                    LogoutStepFailure(LogoutStep.STOP_PLAYBACK, playerBoom),
                    LogoutStepFailure(LogoutStep.CLEAR_COVER_ART_CACHE, cacheBoom),
                ),
                useCase().failures,
            )
        }

    @Test
    fun `failing to forget the data owner is reported as that, not as clearing the session`() =
        runTest {
            sessionStore.forgetFailsWith = IllegalStateException("disk full")
            val result = useCase()
            assertEquals(listOf(LogoutStep.FORGET_DATA_OWNER), result.failedSteps)
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `propagates cancellation instead of recording it`() =
        runTest {
            playerLogoutHandler.failWith = CancellationException("cancelled")
            try {
                useCase()
                fail("expected CancellationException")
            } catch (_: CancellationException) {
            }
        }

    private fun signedInSession() =
        LoginSession(
            accessToken = "access",
            refreshToken = "refresh",
            userId = "user-1",
            username = "abstrak",
            baseUrl = "https://example.com",
            accessTokenExpiresAtEpochSeconds = null,
        )
}
