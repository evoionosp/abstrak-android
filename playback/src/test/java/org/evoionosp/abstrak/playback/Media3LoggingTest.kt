package org.evoionosp.abstrak.playback
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.Log as Media3Log
import androidx.media3.common.util.UnstableApi
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.net.ssl.SSLPeerUnverifiedException
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsFileTree
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsFiles
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import timber.log.Timber

@OptIn(UnstableApi::class)
class Media3LoggingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val logged = CapturingTree()

    @Before
    fun plant() {
        Timber.plant(logged)
    }

    @After
    fun restore() {
        Timber.uprootAll()
        Media3Log.setLogger(Media3Log.Logger.DEFAULT)
        Media3Log.setLogLevel(Media3Log.LOG_LEVEL_ALL)
    }

    @Test
    fun `Media3's warnings and errors reach the log, tagged Media3 with its own tag in the message`() {
        Media3Logging.install(debuggable = false)
        val cause = IOException("closed")
        Media3Log.w("MediaSessionImpl", "Exception in a controller", cause)
        Media3Log.e("DefaultAudioSink", "Audio track failed")
        assertEquals(
            listOf(
                CapturingTree.Entry(Log.WARN, "MediaSessionImpl: Exception in a controller", null, Media3Logging.TAG),
                CapturingTree.Entry(Log.ERROR, "DefaultAudioSink: Audio track failed", null, Media3Logging.TAG),
            ),
            logged.entries.map { it.copy(message = it.message.lines().first()) },
        )
    }

    @Test
    fun `Media3 text and throwable details are sanitized before any Timber tree sees them`() {
        Media3Logging.install(debuggable = true)
        val error = IllegalStateException("Fetching https://MyNas.local/audio?token=secret failed")
        Media3Log.d("Loader", "Host MyNas.local", error)
        Media3Log.i("Loader", "From https://MyNas.local/audio", error)
        Media3Log.w("Loader", "Loading https://MyNas.local/audio failed", error)
        Media3Log.e("Loader", "Loading https://MyNas.local/audio failed", error)
        assertEquals(4, logged.entries.size)
        logged.entries.forEach {
            assertTrue(it.throwable == null)
            assertFalse("MyNas" in it.message)
            assertFalse("secret" in it.message)
            assertTrue("java.lang.IllegalStateException" in it.message)
            assertTrue("\tat " in it.message)
        }
    }

    @Test
    fun `Media3 certificate failures log classes only even without recognizable certificate text`() {
        val log = DiagnosticsLog(DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache")))
        Timber.plant(DiagnosticsFileTree(log))
        Media3Logging.install(debuggable = false)
        Media3Log.e("Loader", "Secure source failed", SSLPeerUnverifiedException("PrivateCertificateName rejected"))
        val written = log.read()
        assertFalse("PrivateCertificateName" in written)
        assertTrue("SSLPeerUnverifiedException" in written)
        assertTrue(logged.entries.all { it.throwable == null && "PrivateCertificateName" !in it.message })
    }

    @Test
    fun `ordinary file IO failures keep their frames without their message`() {
        Media3Logging.install(debuggable = true)
        Media3Log.e("Loader", "File source failed", java.io.FileNotFoundException("PrivateFileName"))
        val written = logged.entries.single().message
        assertFalse("PrivateFileName" in written)
        assertTrue("java.io.FileNotFoundException" in written)
        assertTrue("\tat " in written)
    }

    @Test
    fun `suppressed and deep certificate failures are sanitized before every Timber tree`() {
        Media3Logging.install(debuggable = true)
        val suppressed =
            RuntimeException("source").apply {
                addSuppressed(SSLPeerUnverifiedException("SuppressedCertificateName"))
            }
        val deep =
            (1..12).fold<Int, Throwable>(SSLPeerUnverifiedException("DeepCertificateName")) { cause, _ ->
                RuntimeException("source", cause)
            }
        Media3Log.e("Loader", "Secure source failed", suppressed)
        Media3Log.e("Loader", "Secure source failed", deep)
        logged.entries.forEach {
            assertFalse("SuppressedCertificateName" in it.message)
            assertFalse("DeepCertificateName" in it.message)
            assertTrue("SSLPeerUnverifiedException" in it.message)
        }
    }

    @Test
    fun `release builds drop Media3's debug and info lines before they are made`() {
        Media3Logging.install(debuggable = false)
        Media3Log.d("ExoPlayerImpl", "Init")
        Media3Log.i("ExoPlayerImpl", "Release")
        assertTrue(logged.entries.isEmpty())
    }

    @Test
    fun `debug builds keep Media3's debug and info lines as debug lines, for logcat only`() {
        Media3Logging.install(debuggable = true)
        Media3Log.d("ExoPlayerImpl", "Init")
        Media3Log.i("ExoPlayerImpl", "Release")
        assertEquals(listOf(Log.DEBUG, Log.DEBUG), logged.entries.map { it.priority })
    }

    @Test
    fun `Media3's own line for a player error is a debug line, since the service logs the error with its code`() {
        Media3Logging.install(debuggable = true)
        Media3Log.e("ExoPlayerImplInternal", "Playback error", IOException("source"))
        assertEquals(listOf(Log.DEBUG), logged.entries.map { it.priority })
    }

    @Test
    fun `a warning Media3 repeats is held back to one a minute of its kind, the next one counting the rest`() {
        var now = 0L
        Media3Log.setLogger(TimberMedia3Logger { now })
        repeat(5) { Media3Log.w("MediaNtfMng", "Failed to load bitmap: No copy of the cover ($it)") }
        Media3Log.w("MediaSessionLegacyStub", "Failed to load bitmap: No copy of the cover")
        Media3Log.w("MediaNtfMng", "Seek failed")
        now = 59_000L
        Media3Log.w("MediaNtfMng", "Failed to load bitmap: No copy of the cover")
        now = 61_000L
        Media3Log.w("MediaNtfMng", "Failed to load bitmap: No copy of the cover")
        assertEquals(
            listOf(
                "MediaNtfMng: Failed to load bitmap: No copy of the cover (0)",
                "MediaSessionLegacyStub: Failed to load bitmap: No copy of the cover",
                "MediaNtfMng: Seek failed",
                "MediaNtfMng: Failed to load bitmap: No copy of the cover (5 more like it held back)",
            ),
            logged.entries.map { it.message.lines().first() },
        )
    }

    @Test
    fun `Media3's lines are sanitized in the diagnostics file like every other line`() {
        val log = DiagnosticsLog(DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache")))
        val clock = Clock.fixed(Instant.parse("2026-12-01T07:40:12.345Z"), ZoneId.of("America/Los_Angeles"))
        Timber.plant(DiagnosticsFileTree(log, clock))
        Media3Logging.install(debuggable = false)
        Media3Log.w("DataSourceBitmapLoader", "Loading https://abs.example.com/api/items/li_1/cover failed")
        val written = log.read()
        assertEquals(
            "2026-11-30 23:40:12.345 -08:00 W Media3: DataSourceBitmapLoader: Loading <server> failed\n",
            written,
        )
        assertFalse("example" in written)
    }
}
