package org.evoionosp.abstrak.domain.session.usecase
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.TokenRefreshResult
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore

class GetValidSessionUseCase
    @Inject
    constructor(
        private val sessionStore: SessionStore,
        private val sessionRefreshCoordinator: SessionRefreshCoordinator,
    ) {
        /**
         * The signed-in session, its token refreshed first if expired. Null when no one is signed in, the server
         * ended it, or another sign-in replaced it meanwhile: the caller's work must not go out as the next sign-in.
         */
        suspend operator fun invoke(): LoginSession? {
            val session = current() ?: return null
            return when (val result = refresh(session)) {
                is TokenRefreshResult.Refreshed -> result.session
                TokenRefreshResult.LoggedOut, TokenRefreshResult.Superseded -> null
                TokenRefreshResult.Retryable, TokenRefreshResult.Unreachable -> session
            }
        }

        internal suspend fun current(): LoginSession? = sessionStore.session.first()

        internal suspend fun refresh(session: LoginSession): TokenRefreshResult =
            if (session.isAccessTokenExpired(nowEpochSeconds())) {
                sessionRefreshCoordinator.refresh(staleAccessToken = session.accessToken)
            } else {
                TokenRefreshResult.Refreshed(session)
            }

        private fun nowEpochSeconds(): Long = System.currentTimeMillis() / 1000
    }
