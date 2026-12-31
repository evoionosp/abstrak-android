package org.evoionosp.abstrak.domain.auth.usecase
import javax.inject.Inject
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.LogoutStepFailure
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionResult
import org.evoionosp.abstrak.domain.session.usecase.SaveSessionUseCase

sealed interface SignInResult {
    data object SignedIn : SignInResult

    data class Failed(
        val error: AuthError,
        val code: Int? = null,
    ) : SignInResult

    /** The server let the user in, but gave no access token to go on with. */
    data object NoToken : SignInResult

    /** The last account's data couldn't all be removed, so this one can't open over it; the failures say why. */
    data class AccountDataNotCleared(
        val failures: List<LogoutStepFailure>,
    ) : SignInResult
}

/** Signs in to the server and saves the session it gives. */
class SignInUseCase
    @Inject
    constructor(
        private val authRepository: AuthRepository,
        private val saveSession: SaveSessionUseCase,
    ) {
        suspend operator fun invoke(
            baseUrl: String,
            username: String,
            password: String,
        ): SignInResult {
            val name = username.trim()
            val login =
                when (val result = authRepository.login(baseUrl, name, password)) {
                    is LoginResult.Success -> result.data
                    is LoginResult.Failure -> return SignInResult.Failed(result.error, result.code)
                }
            val accessToken = login.accessToken?.trim()
            if (accessToken.isNullOrEmpty()) return SignInResult.NoToken
            val session =
                LoginSession(
                    accessToken = accessToken,
                    refreshToken = login.refreshToken?.trim(),
                    userId = login.userId?.trim(),
                    username = name,
                    baseUrl = baseUrl,
                )
            return when (val saved = saveSession(session)) {
                is SaveSessionResult.Saved -> SignInResult.SignedIn
                is SaveSessionResult.AccountDataNotCleared -> SignInResult.AccountDataNotCleared(saved.failures)
            }
        }
    }
