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
         * The signed-in session, its token refreshed first if it has expired. Null when no one is
         * signed in, the server ended the session, or another sign-in replaced it while it was being
         * refreshed: a caller that started out with the replaced one may be carrying its work (a
         * playback save, queued progress it read), which must not go out as the next sign-in.
         */
        suspend operator fun invoke(): LoginSession? {
            val session = sessionStore.session.first() ?: return null
            if (!session.isAccessTokenExpired(nowEpochSeconds())) return session
            return when (
                val result =
                    sessionRefreshCoordinator.refresh(
                        staleAccessToken = session.accessToken,
                    )
            ) {
                is TokenRefreshResult.Refreshed -> result.session

                TokenRefreshResult.LoggedOut -> null

                TokenRefreshResult.Retryable -> session

                // Another sign-in replaced it meanwhile, maybe another account's. Work begun for this
                // one stops here; asking again starts with the session signed in now.
                TokenRefreshResult.Superseded -> null
            }
        }

        private fun nowEpochSeconds(): Long = System.currentTimeMillis() / 1000
    }
