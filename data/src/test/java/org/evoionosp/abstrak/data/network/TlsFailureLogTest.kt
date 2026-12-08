package org.evoionosp.abstrak.data.network
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import java.net.SocketTimeoutException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.Request
import org.evoionosp.abstrak.data.diagnostics.LogThrottle
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.FakeConnectionSettingsStore
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TlsFailureLogTest {
    private val logged = CapturingTree()
    private var nowMillis = 0L
    private val throttle = LogThrottle(windowMillis = 60_000L) { nowMillis }

    @Before
    fun plant() {
        Timber.plant(logged)
    }

    @After
    fun uproot() {
        Timber.uproot(logged)
    }

    private fun chainFailingWith(error: Exception): Interceptor.Chain =
        mockk {
            every { request() } returns Request.Builder().url("https://abs.example.com/api/me").build()
            every { proceed(any()) } throws error
        }

    private fun untrusted() =
        SSLHandshakeException("java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.")
            .apply {
                initCause(CertificateException(CertPathValidatorException("Trust anchor for certification path not found.")))
            }

    @Test
    fun `a certificate the phone doesn't trust is a warning naming the classes and the settings in play, and still fails`() {
        val error = untrusted()
        val log = TlsFailureLog(trustsSelfSigned = false, usesClientCertificate = true, throttle = throttle)
        assertSame(error, assertThrows(SSLHandshakeException::class.java) { log.intercept(chainFailingWith(error)) })
        val warning = logged.entries.single()
        assertEquals(Log.WARN, warning.priority)
        assertEquals(
            "A secure connection to the server failed: SSLHandshakeException caused by CertificateException caused by " +
                "CertPathValidatorException (self-signed certificates trusted: no, client certificate: yes)",
            warning.message,
        )
        assertFalse("abs.example.com" in warning.message)
    }

    @Test
    fun `a handshake the server turned down names its alert`() {
        val error =
            SSLHandshakeException(
                "Read error: ssl=0x7b2c: Failure in SSL library, usually a protocol error\n" +
                    "error:10000412:SSL routines:OPENSSL_internal:TLSV13_ALERT_CERTIFICATE_REQUIRED (external/boringssl)",
            )
        val log = TlsFailureLog(trustsSelfSigned = false, usesClientCertificate = false, throttle = throttle)
        assertThrows(SSLHandshakeException::class.java) { log.intercept(chainFailingWith(error)) }
        assertTrue(
            logged.entries
                .single()
                .message
                .contains("SSLHandshakeException, TLSV13_ALERT_CERTIFICATE_REQUIRED ("),
        )
    }

    @Test
    fun `failures that aren't the secure connection's are left to the repositories`() {
        val log = TlsFailureLog(trustsSelfSigned = false, usesClientCertificate = false, throttle = throttle)
        assertThrows(SocketTimeoutException::class.java) { log.intercept(chainFailingWith(SocketTimeoutException("timeout"))) }
        assertTrue(logged.entries.isEmpty())
    }

    @Test
    fun `failures in a row leave one line a minute, which counts the ones held back`() {
        val log = TlsFailureLog(trustsSelfSigned = true, usesClientCertificate = false, throttle = throttle)
        repeat(4) { runCatching { log.intercept(chainFailingWith(untrusted())) } }
        nowMillis = 60_000L
        runCatching { log.intercept(chainFailingWith(untrusted())) }
        assertEquals(2, logged.entries.size)
        assertTrue(logged.entries[1].message.endsWith("(3 more like it held back)"))
    }

    @Test
    fun `every client the app builds logs its secure-connection failures`() {
        val client =
            OkHttpProvider.create(
                authenticator = null,
                connectionSettingsStore = FakeConnectionSettingsStore(),
                context = ApplicationProvider.getApplicationContext<Context>(),
                settings = ConnectionSettings(userAgent = "FakeAgent/1.0"),
                isOfflineMode = { false },
                eventListenerFactory = { EventListener.NONE },
                refusesLocalNetwork = { false },
            )
        assertTrue(client.interceptors.any { it is TlsFailureLog })
    }
}
