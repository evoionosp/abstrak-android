package org.evoionosp.abstrak.data.network

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import org.evoionosp.abstrak.domain.session.SessionStore

/**
 * Sends the signed-in session's access token with covers and streams, which whoever asks for them knows only by their
 * address. The token goes to the session's own server and no other.
 */
internal class SessionTokenInterceptor(
    private val sessionStore: SessionStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val session = runBlocking { sessionStore.session.first() }
        if (session == null || !request.url.isOnServer(session.baseUrl)) return chain.proceed(request)
        return chain.proceed(
            request
                .newBuilder()
                .header(AUTHORIZATION_HEADER, bearer(session.accessToken))
                .build(),
        )
    }

    private fun HttpUrl.isOnServer(baseUrl: String): Boolean {
        val server = baseUrl.toHttpUrlOrNull() ?: return false
        return scheme == server.scheme && host == server.host && port == server.port
    }
}
