package org.evoionosp.abstrak.data.diagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LogSanitizerTest {
    @Test
    fun `an unknown host keeps its exception and frames but not the hostname`() {
        val trace =
            """
            java.net.UnknownHostException: Unable to resolve host "abs.example.com": No address associated with hostname
            	at java.net.Inet6AddressImpl.lookupHostByName(Inet6AddressImpl.java:156)
            	at okhttp3.Dns${'$'}Companion${'$'}DnsSystem.lookup(Dns.kt:50)
            	at org.evoionosp.abstrak.data.audiobook.repository.AudiobookRepositoryImpl.saveProgress(AudiobookRepositoryImpl.kt:180)
            Caused by: android.system.GaiException: android_getaddrinfo failed: EAI_NODATA (No address associated with hostname)
            	... 24 more
            """.trimIndent()
        val expected = trace.replace("abs.example.com", "<server>")
        assertEquals(expected, LogSanitizer.sanitize(trace))
    }

    @Test
    fun `a one-word hostname goes too, wherever the exception names it`() {
        assertEquals(
            "Unable to resolve host \"<server>\": No address associated with hostname",
            LogSanitizer.sanitize("Unable to resolve host \"nas\": No address associated with hostname"),
        )
        assertEquals(
            "java.net.ConnectException: Failed to connect to <server>/<server>",
            LogSanitizer.sanitize("java.net.ConnectException: Failed to connect to nas/192.168.1.10:13378"),
        )
        assertEquals(
            "java.net.UnknownServiceException: CLEARTEXT communication to <server> not permitted by network security policy",
            LogSanitizer.sanitize(
                "java.net.UnknownServiceException: CLEARTEXT communication to nas not permitted by network security policy",
            ),
        )
        assertEquals(
            "unexpected end of stream on Connection{<server>, proxy=DIRECT hostAddress=<server>/<server>}",
            LogSanitizer.sanitize(
                "unexpected end of stream on Connection{nas:13378, proxy=DIRECT hostAddress=nas/192.168.1.10:13378}",
            ),
        )
    }

    @Test
    fun `a timeout loses the server's and the phone's addresses and ports, but keeps the time`() {
        assertEquals(
            "java.net.SocketTimeoutException: failed to connect to <server>/<server> (port <port>) " +
                "from /<server> (port <port>) after 15000ms",
            LogSanitizer.sanitize(
                "java.net.SocketTimeoutException: failed to connect to abs.example.com/203.0.113.7 (port 443) " +
                    "from /10.0.0.23 (port 41234) after 15000ms",
            ),
        )
    }

    @Test
    fun `a port goes with the host or address it's next to, and wherever a message names one`() {
        assertEquals(
            "Failed to connect to /<server> after 10000ms",
            LogSanitizer.sanitize("Failed to connect to /10.0.2.2:13391 after 10000ms"),
        )
        assertEquals("<server> answered, <server> too", LogSanitizer.sanitize("localhost:13378 answered, abs.home.arpa:8443 too"))
        assertEquals(
            "Source error (port <port>, Port <port>), at 23:40:12, 3 ports",
            LogSanitizer.sanitize("Source error (port 13391, Port 80), at 23:40:12, 3 ports"),
        )
        assertEquals("Transport 3 of 5, Report 12", LogSanitizer.sanitize("Transport 3 of 5, Report 12"))
    }

    @Test
    fun `a certificate that doesn't match names no host`() {
        val message =
            """
            javax.net.ssl.SSLPeerUnverifiedException: Hostname abs.example.com not verified:
                certificate: sha256/hxwV3cQ4hS1/m+3f0kQ8r7Y=
                DN: CN=books.example.net
                subjectAltNames: [books.example.net, abs.home.arpa]
            """.trimIndent()
        val sanitized = LogSanitizer.sanitize(message)
        listOf("abs.example.com", "books.example.net", "abs.home.arpa").forEach { assertFalse(it in sanitized) }
        assertEquals(
            "javax.net.ssl.SSLPeerUnverifiedException: Hostname <server> not verified:",
            sanitized.lines().first(),
        )
    }

    @Test
    fun `a URL goes whole, with its path and token`() {
        val jwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1c2VySWQiOiJyb290IiwidXNlcm5hbWUiOiJyZWFkZXIifQ.c2lnbmF0dXJl"
        assertEquals(
            "java.io.IOException: unexpected end of stream on <server>",
            LogSanitizer.sanitize(
                "java.io.IOException: unexpected end of stream on https://abs.example.com:13378/api/items/li_1/file/2?token=$jwt",
            ),
        )
        assertEquals(
            "Source error from <server> (HTTP 404)",
            LogSanitizer.sanitize("Source error from http://192.168.1.10:13378/audiobookshelf/api/items/li_1/play (HTTP 404)"),
        )
    }

    @Test
    fun `tokens, secret headers and passwords are taken out`() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJ1c2VySWQiOiJyb290In0.abc-DEF_123"
        assertEquals("access <token> expired", LogSanitizer.sanitize("access $jwt expired"))
        assertEquals("Authorization: <secret>", LogSanitizer.sanitize("Authorization: Bearer $jwt"))
        assertEquals("sent Bearer <token> again", LogSanitizer.sanitize("sent bearer 3f9a-opaque.token again"))
        assertEquals("x-refresh-token: <secret>", LogSanitizer.sanitize("x-refresh-token: r3fr35h"))
        assertEquals("Cookie: <secret>", LogSanitizer.sanitize("Cookie: connect.sid=s%3Aabc.def"))
        assertEquals("/api/items/li_1/cover?token=<token>&width=400", LogSanitizer.sanitize("/api/items/li_1/cover?token=t0k3n&width=400"))
        assertEquals("refresh_token=<token> password=<secret>", LogSanitizer.sanitize("refresh_token=abc password=hunter2"))
    }

    @Test
    fun `email addresses are taken out`() {
        assertEquals("signed in as <email> today", LogSanitizer.sanitize("signed in as reader.one+abs@example.org today"))
    }

    @Test
    fun `IPv6 addresses are taken out, times are not`() {
        assertEquals(
            "Failed to connect to [<server>] and <server>",
            LogSanitizer.sanitize("Failed to connect to [2001:db8::1]:13378 and fe80::1ff:fe23:4567:890a%wlan0"),
        )
        assertEquals(
            "saved at 2026-11-30 23:40:12.345 -08:00",
            LogSanitizer.sanitize("saved at 2026-11-30 23:40:12.345 -08:00"),
        )
    }

    @Test
    fun `what helps find a bug stays`() {
        listOf(
            "Saving progress for li_8f2a1c failed with HTTP 502",
            "HTTP 502 Bad Gateway",
            "com.google.gson.JsonSyntaxException: java.lang.IllegalStateException: Expected BEGIN_OBJECT but was STRING at line 1 column 1 path $",
            "java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.",
            "androidx.media3.datasource.HttpDataSource${'$'}InvalidResponseCodeException: Response code: 404",
            "Playback stopped: ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            "Abstrak 0.1.1-foss-release (101) on Android 14 (API 34)",
            "java.io.FileNotFoundException: /data/user/0/org.evoionosp.abstrak/files/downloads/li_1/0.mp3: open failed: ENOENT",
            "\tat androidx.media3.exoplayer.ExoPlayerImplInternal.handleMessage(ExoPlayerImplInternal.java:712)",
            "\tat java.base/java.lang.Thread.run(Thread.java:1583)",
        ).forEach { line -> assertEquals(line, LogSanitizer.sanitize(line)) }
    }
}
