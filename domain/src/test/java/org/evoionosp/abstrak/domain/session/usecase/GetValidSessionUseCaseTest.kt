package org.evoionosp.abstrak.domain.session.usecase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAuthRepository
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GetValidSessionUseCaseTest {
    @Test
    fun `returns the stored session untouched when the token has not expired`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = 3600))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")),
                )
            val result =
                GetValidSessionUseCase(
                    store,
                    SessionRefreshCoordinator(store, authRepository),
                )()
            assertEquals("access-1", result?.accessToken)
            assertEquals(0, authRepository.refreshCallCount)
        }

    @Test
    fun `refreshes up front when the stored token has already expired`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = -3600))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")),
                )
            val result =
                GetValidSessionUseCase(
                    store,
                    SessionRefreshCoordinator(store, authRepository),
                )()
            assertEquals("new-access", result?.accessToken)
            assertEquals(1, authRepository.refreshCallCount)
        }

    @Test
    fun `refreshes when the token is inside the expiry skew window`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = 5))
            val authRepository =
                FakeAuthRepository(
                    LoginResult.Success(LoginData("new-access", "refresh-2", "user-1")),
                )
            GetValidSessionUseCase(store, SessionRefreshCoordinator(store, authRepository))()
            assertEquals(1, authRepository.refreshCallCount)
        }

    @Test
    fun `returns null when the expired session cannot be recovered`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = -3600))
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.HTTP, code = 401))
            val result =
                GetValidSessionUseCase(
                    store,
                    SessionRefreshCoordinator(store, authRepository),
                )()
            assertNull(result)
            assertNull(store.session.first())
        }

    @Test
    fun `hands back the expired session when the refresh cannot reach the server`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = -3600))
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.NETWORK))
            val result =
                GetValidSessionUseCase(
                    store,
                    SessionRefreshCoordinator(store, authRepository),
                )()
            assertEquals("access-1", result?.accessToken)
        }

    @Test
    fun `treats an unknown expiry as usable`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = null))
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.HTTP, code = 401))
            val result =
                GetValidSessionUseCase(
                    store,
                    SessionRefreshCoordinator(store, authRepository),
                )()
            assertEquals("access-1", result?.accessToken)
            assertEquals(0, authRepository.refreshCallCount)
        }

    @Test
    fun `returns null when there is no session at all`() =
        runTest {
            val store = FakeSessionStore(null)
            val authRepository = FakeAuthRepository(LoginResult.Failure(AuthError.NETWORK))
            val result =
                GetValidSessionUseCase(
                    store,
                    SessionRefreshCoordinator(store, authRepository),
                )()
            assertNull(result)
        }

    @Test
    fun `a session another sign-in replaced while its refresh was out comes back as none, not as the new one`() =
        runTest {
            val store = FakeSessionStore(session(expiresInSeconds = -3600))
            val someoneElse = session(expiresInSeconds = 3600).copy(accessToken = "theirs", userId = "user-9", signInId = "b")
            // the refresh is answered after the user signed out and someone else signed in
            val lateAnswer =
                object : AuthRepository by FakeAuthRepository(LoginResult.Failure(AuthError.NETWORK)) {
                    override suspend fun refreshSession(
                        baseUrl: String,
                        refreshToken: String,
                    ): LoginResult {
                        store.clearSession()
                        store.saveSession(someoneElse)
                        return LoginResult.Success(LoginData("new-access", "refresh-2", "user-1"))
                    }
                }
            val result = GetValidSessionUseCase(store, SessionRefreshCoordinator(store, lateAnswer))()
            // whatever the caller began for the last sign-in (a save, queued progress it read) stops
            assertNull(result)
            assertEquals(someoneElse, store.session.first())
            // asking again starts with the one signed in now
            assertEquals(someoneElse, GetValidSessionUseCase(store, SessionRefreshCoordinator(store, lateAnswer))())
        }

    private fun session(expiresInSeconds: Long?): LoginSession {
        val nowEpochSeconds = System.currentTimeMillis() / 1000
        return LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
            accessTokenExpiresAtEpochSeconds = expiresInSeconds?.let { nowEpochSeconds + it },
        )
    }
}
