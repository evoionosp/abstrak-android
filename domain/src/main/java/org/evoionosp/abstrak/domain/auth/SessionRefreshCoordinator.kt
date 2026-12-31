package org.evoionosp.abstrak.domain.auth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.auth.model.AuthError
import org.evoionosp.abstrak.domain.auth.model.LoginResult
import org.evoionosp.abstrak.domain.auth.repository.AuthRepository
import org.evoionosp.abstrak.domain.server.AskedByUser
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionOwnership
import org.evoionosp.abstrak.domain.session.SessionStore

sealed interface TokenRefreshResult {
    data class Refreshed(
        val session: LoginSession,
    ) : TokenRefreshResult

    data object LoggedOut : TokenRefreshResult

    data object Retryable : TokenRefreshResult

    data object Unreachable : TokenRefreshResult

    /** Another sign-in, even to the same account, replaced the request's session: never retry it with the new one. */
    data object Superseded : TokenRefreshResult
}

@Singleton
class SessionRefreshCoordinator
    @Inject
    constructor(
        private val sessionStore: SessionStore,
        private val authRepository: AuthRepository,
        private val reachability: ServerReachability = ServerReachability { false },
    ) : SessionOwnership {
        private val mutex = Mutex()

        /** Access tokens this coordinator replaced, with the sign-in they belonged to (the latest few). */
        private val rotatedFrom = LinkedHashMap<String, String>()

        suspend fun refresh(staleAccessToken: String? = null): TokenRefreshResult {
            if (!AskedByUser.needsShortTry(reachability)) {
                return mutex.withLock { rotate(staleAccessToken) }
            }
            if (!mutex.tryLock()) {
                // Never race rotation of the same refresh token, or retry it after waiting on the rotation.
                return withTimeoutOrNull(AskedByUser.SHORT_TRY_MILLIS) {
                    mutex.withLock { rotate(staleAccessToken, reuseOnly = true) }
                } ?: TokenRefreshResult.Unreachable
            }
            return try {
                rotate(staleAccessToken)
            } finally {
                mutex.unlock()
            }
        }

        private suspend fun rotate(
            staleAccessToken: String?,
            reuseOnly: Boolean = false,
        ): TokenRefreshResult {
            val current = sessionStore.session.first() ?: return TokenRefreshResult.LoggedOut
            if (staleAccessToken != null && current.accessToken != staleAccessToken) {
                // A token this sign-in never had is from a replaced session, whose request must not go out again.
                return if (signInOf(staleAccessToken) == current.signInKey) {
                    TokenRefreshResult.Refreshed(current)
                } else {
                    TokenRefreshResult.Superseded
                }
            }
            if (reuseOnly) return TokenRefreshResult.Unreachable
            val refreshToken = current.refreshToken?.takeIf { it.isNotBlank() } ?: return logOut(current)
            return when (val result = authRepository.refreshSession(current.baseUrl, refreshToken)) {
                is LoginResult.Success -> {
                    persistRotatedSession(current, result)
                }

                is LoginResult.Failure -> {
                    when {
                        isUnrecoverable(result) -> logOut(current)
                        result.error == AuthError.SERVER_UNREACHABLE -> TokenRefreshResult.Unreachable
                        else -> TokenRefreshResult.Retryable
                    }
                }
            }
        }

        /** The signed-in session's token, or one this coordinator rotated away from during that sign-in. */
        override suspend fun isCurrent(accessToken: String): Boolean {
            val current = sessionStore.session.first() ?: return false
            return accessToken == current.accessToken || signInOf(accessToken) == current.signInKey
        }

        // read without the refresh lock, which a refresh holds across its request
        private fun signInOf(replacedToken: String): String? = synchronized(rotatedFrom) { rotatedFrom[replacedToken] }

        private fun isUnrecoverable(failure: LoginResult.Failure): Boolean {
            if (failure.error == AuthError.INVALID_BASE_URL) return true
            if (failure.error != AuthError.HTTP) return false
            val code = failure.code ?: return false
            return UNRECOVERABLE_HTTP_CODES.contains(code)
        }

        private suspend fun persistRotatedSession(
            current: LoginSession,
            result: LoginResult.Success,
        ): TokenRefreshResult {
            val accessToken =
                result.data.accessToken
                    ?.trim()
                    .orEmpty()
            if (accessToken.isBlank()) return logOut(current)
            val rotated =
                current.copy(
                    accessToken = accessToken,
                    refreshToken =
                        result.data.refreshToken
                            ?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?: current.refreshToken,
                    userId = result.data.userId?.trim() ?: current.userId,
                    accessTokenExpiresAtEpochSeconds = null,
                )
            // A logout or another sign-in while the request was out wins over this answer.
            if (!sessionStore.replaceSessionIfCurrent(expected = current, session = rotated)) return replaced()
            synchronized(rotatedFrom) {
                rotatedFrom[current.accessToken] = current.signInKey
                while (rotatedFrom.size > MAX_REMEMBERED_TOKENS) rotatedFrom.remove(rotatedFrom.keys.first())
            }
            // the session this refresh put in, not whatever is stored by the time it's read again
            return TokenRefreshResult.Refreshed(rotated)
        }

        /** Signs [current] out, unless a logout or another sign-in already replaced it. */
        private suspend fun logOut(current: LoginSession): TokenRefreshResult =
            if (sessionStore.clearSessionIfCurrent(current)) TokenRefreshResult.LoggedOut else replaced()

        private suspend fun replaced(): TokenRefreshResult =
            if (sessionStore.session.first() == null) TokenRefreshResult.LoggedOut else TokenRefreshResult.Superseded

        private companion object {
            val UNRECOVERABLE_HTTP_CODES = setOf(400, 401, 403, 404)
            const val MAX_REMEMBERED_TOKENS = 16
        }
    }
