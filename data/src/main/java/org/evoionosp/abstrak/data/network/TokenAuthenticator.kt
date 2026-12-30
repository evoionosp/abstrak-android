package org.evoionosp.abstrak.data.network
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import org.evoionosp.abstrak.domain.auth.SessionRefreshCoordinator
import org.evoionosp.abstrak.domain.auth.TokenRefreshResult
import org.evoionosp.abstrak.domain.server.AskedByUser
import timber.log.Timber

@Singleton
class TokenAuthenticator
    @Inject
    constructor(
        private val sessionRefreshCoordinator: SessionRefreshCoordinator,
        @param:Named("application_scope") private val applicationScope: CoroutineScope,
    ) : Authenticator {
        override fun authenticate(
            route: Route?,
            response: Response,
        ): Request? {
            if (priorResponseCount(response) >= MAX_ATTEMPTS) return null
            val staleToken =
                response.request
                    .header(AUTHORIZATION_HEADER)
                    ?.removePrefix(BEARER_PREFIX)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            Timber.d("A request got HTTP 401: refreshing the session")
            val refreshed =
                runBlocking {
                    val shortTry = response.request.tag(ShortServerTry::class.java)
                    if (shortTry != null) {
                        withTimeoutOrNull(shortTry.remainingMillis()) {
                            // Let a rotation finish even if the request that needed it is no longer waiting.
                            applicationScope
                                .async {
                                    if (shortTry.remainingMillis() <= 0L) return@async TokenRefreshResult.Unreachable
                                    AskedByUser.run(shortTry = true) { sessionRefreshCoordinator.refresh(staleToken) }
                                }.await()
                        }
                    } else {
                        sessionRefreshCoordinator.refresh(staleToken)
                    }
                }
            val newToken =
                when (refreshed) {
                    is TokenRefreshResult.Refreshed -> refreshed.session.accessToken

                    null,
                    TokenRefreshResult.LoggedOut,
                    TokenRefreshResult.Retryable,
                    TokenRefreshResult.Unreachable,
                    TokenRefreshResult.Superseded,
                    -> return null
                }
            if (newToken.isBlank() || newToken == staleToken) return null
            return response.request
                .newBuilder()
                .header(AUTHORIZATION_HEADER, "$BEARER_PREFIX$newToken")
                .build()
        }

        private fun priorResponseCount(response: Response): Int {
            var count = 1
            var prior = response.priorResponse
            while (prior != null) {
                count++
                prior = prior.priorResponse
            }
            return count
        }

        private companion object {
            const val AUTHORIZATION_HEADER = "Authorization"
            const val BEARER_PREFIX = "Bearer "
            const val MAX_ATTEMPTS = 2
        }
    }

internal class ShortServerTry(
    private val deadlineNanos: Long,
) {
    fun remainingMillis(): Long = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime())
}
