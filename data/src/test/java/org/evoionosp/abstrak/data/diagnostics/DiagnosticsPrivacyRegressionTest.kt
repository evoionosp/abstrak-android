package org.evoionosp.abstrak.data.diagnostics
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import java.net.Proxy
import java.net.UnknownHostException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import org.evoionosp.abstrak.data.network.ConnectionHeadersInterceptor
import org.evoionosp.abstrak.data.test.FakeConnectionSettingsStore
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.evoionosp.abstrak.domain.connection.model.ConnectionSettings
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticsPrivacyRegressionTest {
    @get:Rule
    val server = MockWebServerRule()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = DiagnosticsFiles(context)
    private val log = DiagnosticsLog(files)
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-02T23:00:00Z"), ZoneOffset.UTC)
    private val repository = DiagnosticsRepositoryImpl(context, files, log, clock, dispatcher)

    @Before
    fun plant() {
        FileProvider::class.java
            .getDeclaredField("sCache")
            .apply { isAccessible = true }
            .let { (it.get(null) as MutableMap<*, *>).clear() }
        Timber.plant(DiagnosticsFileTree(log, clock))
    }

    @After
    fun uproot() {
        Timber.uprootAll()
    }

    private fun crash(error: Throwable) {
        CrashRecorder(files.crashes, { context.readAppEnvironment() }, null, clock)
            .uncaughtException(Thread.currentThread(), error)
    }

    private suspend fun exported(): String {
        val location = repository.writeReport()
        assertNotNull(location)
        return context.contentResolver
            .openInputStream(Uri.parse(location))!!
            .bufferedReader()
            .use { it.readText() }
    }

    @Test
    fun `invalid stored header values are skipped without leaking to written or exported diagnostics`() =
        runTest(dispatcher) {
            val secret = "abcdefé"
            val store =
                FakeConnectionSettingsStore(
                    ConnectionSettings(
                        customHeaders = listOf(ServerRequestHeader("X-Api-Key", secret), ServerRequestHeader("X-Valid", "ok")),
                        userAgent = "TestAgent/1.0",
                    ),
                )
            val client =
                OkHttpClient
                    .Builder()
                    .proxy(Proxy.NO_PROXY)
                    .addInterceptor(ConnectionHeadersInterceptor(store))
                    .build()
            server.enqueuePlainText(200, "ok")
            var status: Int? = null
            try {
                client.newCall(Request.Builder().url(server.baseUrl()).build()).execute().use { status = it.code }
            } catch (error: Exception) {
                Timber.w(error, "A header request failed")
                crash(error)
            }
            assertFalse(secret in log.read())
            assertFalse(secret in CrashRecorder.recordedCrashes(files.crashes).joinToString())
            assertFalse(secret in exported())
            assertEquals(200, status)
            val received = server.takeRequest()
            assertNull(received.getHeader("X-Api-Key"))
            assertEquals("ok", received.getHeader("X-Valid"))
        }

    @Test
    fun `old header validation messages are sanitized in written and exported records`() =
        runTest(dispatcher) {
            val error = IllegalArgumentException("Unexpected char 0xe9 at 6 in X-Api-Key value: abcdefé")
            Timber.w(error, "A header was rejected")
            crash(error)
            listOf(log.read(), CrashRecorder.recordedCrashes(files.crashes).single(), exported()).forEach {
                assertFalse("abcdefé" in it)
                assertTrue("IllegalArgumentException" in it)
            }
        }

    @Test
    fun `a bare hostname in a throwable never reaches the written log, crash or shared report`() =
        runTest(dispatcher) {
            val error = UnknownHostException("homeNAS")
            Timber.w(error, "A library request failed")
            crash(error)
            listOf(log.read(), CrashRecorder.recordedCrashes(files.crashes).single(), exported()).forEach {
                assertFalse("homeNAS" in it)
                assertTrue("java.net.UnknownHostException" in it)
                assertTrue("\tat " in it)
            }
        }

    @Test
    fun `suppressed, deep and truncated certificate graphs never expose messages in records`() =
        runTest(dispatcher) {
            val suppressed =
                RuntimeException("SuppressedRoot").apply {
                    addSuppressed(SSLPeerUnverifiedException("SuppressedCertificateName"))
                }
            val deep =
                (1..12).fold<Int, Throwable>(SSLPeerUnverifiedException("DeepCertificateName")) { cause, _ ->
                    RuntimeException("DeepRoot", cause)
                }
            val truncated =
                (1..40).fold<Int, Throwable>(SSLPeerUnverifiedException("BeyondBudgetName")) { cause, _ ->
                    RuntimeException("TruncatedPrivateMessage", cause)
                }
            listOf(suppressed, deep, truncated).forEach { error ->
                Timber.w(error, "A secure operation failed")
                crash(error)
            }
            listOf(log.read(), CrashRecorder.recordedCrashes(files.crashes).joinToString(), exported()).forEach { written ->
                listOf("SuppressedCertificateName", "DeepCertificateName", "BeyondBudgetName", "TruncatedPrivateMessage").forEach {
                    assertFalse(it in written)
                }
                assertTrue("RuntimeException" in written)
            }
        }

    @Test
    fun `text-only exit records redact local addresses and spaced certificate names without eating code or counters`() =
        runTest(dispatcher) {
            val text =
                """
                MyNas.lan
                MyNas.local.
                homeNAS:7
                [::]:443
                CN = homeNAS, O = Family
                CN=homeNAS/O=Family
                CN = homeNAS/O = Family
                DN:
                    O = CertificateFamily
                    C = CertificateCountry
                [::ffff:192.0.2.1]:443
                com.Example.Local
                C=2, payload size 44
                """.trimIndent()
            val exit =
                AppExit(
                    reason = ApplicationExitInfo.REASON_ANR,
                    timestampMillis = clock.millis(),
                    importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND,
                    status = 0,
                    description = text,
                    openTrace = { "\"main\"\n\tat com.Example.Local.run(Local.kt:7)\n".byteInputStream() },
                )
            AppExitRecorder(files, { listOf(exit) }, { ZoneOffset.UTC }, dispatcher).recordNewExits()
            listOf(AppExitRecorder.recordedExits(files.exits).single(), exported()).forEach { written ->
                listOf(
                    "MyNas",
                    "homeNAS",
                    "Family",
                    "CertificateCountry",
                    "192.0.2.1",
                    "ffff",
                    ":443",
                ).forEach { assertFalse(it in written) }
                assertTrue("com.Example.Local" in written)
                assertTrue("C=2, payload size 44" in written)
                assertTrue("\tat com.Example.Local.run(Local.kt:7)" in written)
            }
        }
}
