package org.evoionosp.abstrak.domain.auth.usecase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginData
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.session.LocalCatalogCleaner
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.LogoutStep
import org.evoionosp.abstrak.domain.session.LogoutStepFailure
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testSaveSessionUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignInUseCaseTest {
    private val sessionStore = FakeSessionStore(initialSession = null)
    private val server = RecordingAuthRepository()

    @Test
    fun `a sign-in the server takes saves its session, every field trimmed`() =
        runTest {
            server.answer = LoginResult.Success(LoginData(" access ", " refresh ", " user-1 "))
            val result = signIn(username = " demo ", password = " secret ")
            assertEquals(SignInResult.SignedIn, result)
            // a password can start or end with a space
            assertEquals(Triple(SERVER, "demo", " secret "), server.asked)
            assertEquals(
                LoginSession("access", "refresh", "user-1", "demo", SERVER),
                sessionStore.session.first()?.copy(signInId = ""),
            )
        }

    @Test
    fun `a sign-in the server turns down says why, and saves nothing`() =
        runTest {
            server.answer = LoginResult.Failure(AuthError.HTTP, code = 401)
            assertEquals(SignInResult.Failed(AuthError.HTTP, code = 401), signIn())
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `a sign-in without an access token saves nothing`() =
        runTest {
            for (token in listOf(null, "", " ")) {
                server.answer = LoginResult.Success(LoginData(token, "refresh", "user-1"))
                assertEquals(SignInResult.NoToken, signIn())
            }
            assertNull(sessionStore.session.first())
        }

    @Test
    fun `over another account's data that can't be removed, it says what failed, and saves nothing`() =
        runTest {
            val diskFull = IllegalStateException("disk full")
            server.answer = LoginResult.Success(LoginData("access", "refresh", "user-1"))
            assertEquals(
                SignInResult.AccountDataNotCleared(listOf(LogoutStepFailure(LogoutStep.CLEAR_CATALOG_CACHE, diskFull))),
                signIn(catalogCleaner = { throw diskFull }),
            )
            assertNull(sessionStore.session.first())
        }

    private suspend fun signIn(
        username: String = "demo",
        password: String = "secret",
        catalogCleaner: LocalCatalogCleaner = LocalCatalogCleaner { },
    ): SignInResult = SignInUseCase(server, testSaveSessionUseCase(sessionStore, catalogCleaner))(SERVER, username, password)

    private class RecordingAuthRepository : AuthRepository {
        var answer: LoginResult = LoginResult.Failure(AuthError.UNEXPECTED)
        var asked: Triple<String, String, String>? = null

        override suspend fun login(
            baseUrl: String,
            username: String,
            password: String,
        ): LoginResult {
            asked = Triple(baseUrl, username, password)
            return answer
        }

        override suspend fun refreshSession(
            baseUrl: String,
            refreshToken: String,
        ): LoginResult = error("a sign-in refreshes no session")
    }

    private companion object {
        const val SERVER = "https://example.com"
    }
}
