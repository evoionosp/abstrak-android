package org.evoionosp.abstrak.domain.auth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRefreshCoordinatorTest {
    private class GatedAuthRepository : AuthRepository {
        val answer = CompletableDeferred<LoginResult>()
        var refreshCallCount = 0
            private set

        override suspend fun login(
            baseUrl: String,
            username: String,
            password: String,
        ): LoginResult = answer.await()

        override suspend fun refreshSession(
            baseUrl: String,
            refreshToken: String,
        ): LoginResult {
            refreshCallCount++
            return answer.await()
        }
    }

    private val rotated = LoginResult.Success(LoginData(accessToken = "access-2", refreshToken = "refresh-2", userId = "user-1"))
    private val otherAccount =
        LoginSession(
            accessToken = "other-access",
            refreshToken = "other-refresh",
            userId = "user-9",
            username = "kim",
            baseUrl = "https://abs.example",
        )

    @Test
    fun `a user waiting on token renewal does not wait out a background renewal`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val auth = GatedAuthRepository()
            val coordinator = SessionRefreshCoordinator(store, auth, reachability = { true })
            val background = async { coordinator.refresh(staleAccessToken = "access-1") }
            val user = async { AskedByUser.run { coordinator.refresh(staleAccessToken = "access-1") } }
            testScheduler.advanceTimeBy(5_001)
            assertTrue(user.isCompleted)
            assertEquals(TokenRefreshResult.Unreachable, user.await())
            assertEquals("access-1", store.session.first()?.accessToken)
            assertEquals(1, auth.refreshCallCount)
            auth.answer.complete(rotated)
            assertEquals("access-2", (background.await() as TokenRefreshResult.Refreshed).session.accessToken)
        }

    @Test
    fun `a refresh answered after a logout doesn't sign the old session back in`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val auth = GatedAuthRepository()
            val result = async { SessionRefreshCoordinator(store, auth).refresh() }
            store.clearSession()
            auth.answer.complete(rotated)
            assertEquals(TokenRefreshResult.LoggedOut, result.await())
            assertNull(store.session.first())
        }

    @Test
    fun `a refresh answered after another sign-in leaves the new session alone`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val auth = GatedAuthRepository()
            val result = async { SessionRefreshCoordinator(store, auth).refresh() }
            store.saveSession(otherAccount)
            auth.answer.complete(rotated)
            assertEquals(TokenRefreshResult.Superseded, result.await())
            assertEquals(otherAccount, store.session.first())
        }

    @Test
    fun `a rejection answered after another sign-in doesn't sign the new session out`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val auth = GatedAuthRepository()
            val result = async { SessionRefreshCoordinator(store, auth).refresh() }
            store.saveSession(otherAccount)
            auth.answer.complete(LoginResult.Failure(AuthError.HTTP, code = 401))
            assertEquals(TokenRefreshResult.Superseded, result.await())
            assertEquals(otherAccount, store.session.first())
        }

    @Test
    fun `a request made by a replaced session is never retried as the new account`() =
        runTest {
            val store = FakeSessionStore(otherAccount)
            val auth = FakeAuthRepository(rotated)
            val result = SessionRefreshCoordinator(store, auth).refresh(staleAccessToken = "access-1")
            assertEquals(TokenRefreshResult.Superseded, result)
            assertEquals(0, auth.refreshCallCount)
        }

    @Test
    fun `a request made before this account's own refresh retries with the new token`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val auth = FakeAuthRepository(rotated)
            val coordinator = SessionRefreshCoordinator(store, auth)
            coordinator.refresh(staleAccessToken = "access-1")
            val second = coordinator.refresh(staleAccessToken = "access-1")
            assertEquals("access-2", (second as TokenRefreshResult.Refreshed).session.accessToken)
            assertEquals(1, auth.refreshCallCount)
        }

    @Test
    fun `a token speaks for the session while it's current or rotated from it, never once signed out or for another account`() =
        runTest(UnconfinedTestDispatcher()) {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val auth = GatedAuthRepository().apply { answer.complete(rotated) }
            val coordinator = SessionRefreshCoordinator(store, auth)
            assertTrue(coordinator.isCurrent("access-1"))
            coordinator.refresh()
            // a request still out with the token it rotated away from speaks for the same account
            assertTrue(coordinator.isCurrent("access-1"))
            assertTrue(coordinator.isCurrent("access-2"))
            assertFalse(coordinator.isCurrent("never-issued"))
            store.saveSession(otherAccount)
            assertFalse(coordinator.isCurrent("access-1"))
            assertFalse(coordinator.isCurrent("access-2"))
            assertTrue(coordinator.isCurrent("other-access"))
            store.clearSession()
            assertFalse(coordinator.isCurrent("other-access"))
        }

    @Test
    fun `after a logout and a new sign-in to the same account, a token of the last sign-in neither speaks for it nor retries as it`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1").copy(signInId = "first"))
            val auth = FakeAuthRepository(rotated)
            val coordinator = SessionRefreshCoordinator(store, auth)
            coordinator.refresh(staleAccessToken = "access-1")
            assertTrue(coordinator.isCurrent("access-1"))
            store.clearSession()
            store.saveSession(session(refreshToken = "refresh-3").copy(accessToken = "access-3", signInId = "second"))
            assertFalse(coordinator.isCurrent("access-1"))
            assertFalse(coordinator.isCurrent("access-2"))
            assertTrue(coordinator.isCurrent("access-3"))
            assertEquals(TokenRefreshResult.Superseded, coordinator.refresh(staleAccessToken = "access-1"))
            assertEquals(TokenRefreshResult.Superseded, coordinator.refresh(staleAccessToken = "access-2"))
            assertEquals(1, auth.refreshCallCount)
        }

    @Test
    fun `a refresh keeps its sign-in and returns the session it put in, whatever replaced it since`() =
        runTest {
            val store =
                object : SessionStore by FakeSessionStore(session(refreshToken = "refresh-1").copy(signInId = "first")) {
                    var stored: LoginSession? = null

                    override suspend fun replaceSessionIfCurrent(
                        expected: LoginSession,
                        session: LoginSession,
                    ): Boolean {
                        if (this.session.first() != expected) return false
                        saveSession(session)
                        stored = session
                        // another sign-in lands right after the refresh's compare-and-set
                        saveSession(otherAccount)
                        return true
                    }
                }
            val result = SessionRefreshCoordinator(store, FakeAuthRepository(rotated)).refresh()
            val refreshed = (result as TokenRefreshResult.Refreshed).session
            assertEquals("access-2", refreshed.accessToken)
            assertEquals("first", refreshed.signInId)
            assertEquals(store.stored, refreshed)
        }

    @Test
    fun `rotates the access token and persists the new session`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(
                        LoginData(
                            accessToken = "new-access",
                            refreshToken = "refresh-2",
                            userId = "user-1",
                        ),
                    ),
                )
            val result = SessionRefreshCoordinator(store, authRepository).refresh()
            assertTrue(result is TokenRefreshResult.Refreshed)
            assertEquals("new-access", (result as TokenRefreshResult.Refreshed).session.accessToken)
            assertEquals("new-access", store.session.first()?.accessToken)
            assertEquals("refresh-2", store.session.first()?.refreshToken)
        }

    @Test
    fun `keeps the existing refresh token when the server does not rotate it`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(
                        LoginData(accessToken = "new-access", refreshToken = null, userId = null),
                    ),
                )
            SessionRefreshCoordinator(store, authRepository).refresh()
            assertEquals("refresh-1", store.session.first()?.refreshToken)
        }

    @Test
    fun `logs out and clears the session when there is no refresh token`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = null))
            val authRepository = FakeAuthRepository(LoginResult.Success(LoginData("x", "y", "z")))
            val result = SessionRefreshCoordinator(store, authRepository).refresh()
            assertEquals(TokenRefreshResult.LoggedOut, result)
            assertNull(store.session.first())
            assertEquals(0, authRepository.refreshCallCount)
        }

    @Test
    fun `logs out and clears the session when the server rejects the refresh token`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "expired"))
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.HTTP, code = 401))
            val result = SessionRefreshCoordinator(store, authRepository).refresh()
            assertEquals(TokenRefreshResult.LoggedOut, result)
            assertNull(store.session.first())
        }

    @Test
    fun `keeps the session when the refresh cannot reach the server`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.NETWORK))
            val result = SessionRefreshCoordinator(store, authRepository).refresh()
            assertEquals(TokenRefreshResult.Retryable, result)
            assertEquals("access-1", store.session.first()?.accessToken)
        }

    @Test
    fun `keeps the session when the server fails with a non-auth error`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.HTTP, code = 503))
            val result = SessionRefreshCoordinator(store, authRepository).refresh()
            assertEquals(TokenRefreshResult.Retryable, result)
            assertEquals("access-1", store.session.first()?.accessToken)
        }

    @Test
    fun `does not refresh again when another caller already rotated the token`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")),
                )
            val coordinator = SessionRefreshCoordinator(store, authRepository)
            coordinator.refresh(staleAccessToken = "access-1")
            val result = coordinator.refresh(staleAccessToken = "access-1")
            assertEquals(1, authRepository.refreshCallCount)
            assertEquals("new-access", (result as TokenRefreshResult.Refreshed).session.accessToken)
        }

    @Test
    fun `logs out when the refreshed session comes back without an access token`() =
        runTest {
            val store = FakeSessionStore(session(refreshToken = "refresh-1"))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(
                        LoginData(accessToken = "  ", refreshToken = null, userId = null),
                    ),
                )
            val result = SessionRefreshCoordinator(store, authRepository).refresh()
            assertEquals(TokenRefreshResult.LoggedOut, result)
            assertNull(store.session.first())
        }

    private fun session(refreshToken: String?): LoginSession =
        LoginSession(
            accessToken = "access-1",
            refreshToken = refreshToken,
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
        )
}
