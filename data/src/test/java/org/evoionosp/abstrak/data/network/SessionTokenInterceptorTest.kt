package org.evoionosp.abstrak.data.network

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.evoionosp.abstrak.data.test.DownloadTestSessions
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.data.test.downloadTestSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SessionTokenInterceptorTest {
    @get:Rule
    val server = MockWebServerRule()
    private val sessions = DownloadTestSessions()
    private val client = OkHttpClient.Builder().addInterceptor(SessionTokenInterceptor(sessions)).build()

    @Test
    fun `a request to the session's server carries its access token`() {
        signIn(baseUrl = server.baseUrl() + "audiobookshelf")
        assertEquals("Bearer tok", tokenSent())
    }

    @Test
    fun `another server never gets the token, not even another port of the same host`() {
        signIn(baseUrl = "https://example.com")
        assertNull(tokenSent())
        val url = server.server.url("/")
        signIn(baseUrl = "http://${url.host}:${url.port + 1}/")
        assertNull(tokenSent())
    }

    @Test
    fun `with no one signed in, a request goes out as it is`() {
        signIn(baseUrl = server.baseUrl())
        runBlocking { sessions.clearSession() }
        assertNull(tokenSent())
    }

    private fun signIn(baseUrl: String) {
        runBlocking { sessions.saveSession(downloadTestSession.copy(baseUrl = baseUrl)) }
    }

    private fun tokenSent(): String? {
        server.enqueuePlainText(200, "ok")
        client.newCall(Request.Builder().url(server.baseUrl() + "api/items/book-1/cover").build()).execute().close()
        return server.takeRequest().getHeader("Authorization")
    }
}
