package org.evoionosp.abstrak.data.diagnostics
import java.io.File
import java.net.UnknownHostException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.net.ssl.SSLPeerUnverifiedException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import timber.log.Timber

class DiagnosticsFileTreeTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val clock = Clock.fixed(Instant.parse("2026-12-01T07:40:12.345Z"), ZoneId.of("America/Los_Angeles"))
    private val log by lazy { DiagnosticsLog(DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache"))) }
    private val tree by lazy { DiagnosticsFileTree(log, clock) }

    @After
    fun uproot() {
        Timber.uprootAll()
    }

    @Test
    fun `warnings and errors are kept, with the time, its offset, the level and the class`() {
        Timber.plant(tree)
        Timber.w("Saving the progress of %s failed with HTTP %d", "li_1", 502)
        Timber.e("Playback stopped")
        assertEquals(
            listOf(
                "2026-11-30 23:40:12.345 -08:00 W DiagnosticsFileTreeTest: Saving the progress of li_1 failed with HTTP 502",
                "2026-11-30 23:40:12.345 -08:00 E DiagnosticsFileTreeTest: Playback stopped",
            ),
            log.read().lines().filter { it.isNotEmpty() },
        )
    }

    @Test
    fun `app events are kept as info lines, and debug lines are not kept`() {
        Timber.plant(tree)
        Timber.v("verbose")
        Timber.d("no connection")
        Timber.i("Catalog sync of library %s started", "lib-1")
        assertEquals(
            listOf("2026-11-30 23:40:12.345 -08:00 I DiagnosticsFileTreeTest: Catalog sync of library lib-1 started"),
            log.read().lines().filter { it.isNotEmpty() },
        )
    }

    @Test
    fun `a line with a tag of its own is kept under that tag`() {
        Timber.plant(tree)
        Timber.tag("Media3").w("MediaSessionImpl: Exception in a controller")
        assertTrue(log.read().startsWith("2026-11-30 23:40:12.345 -08:00 W Media3: MediaSessionImpl: Exception in a controller"))
    }

    @Test
    fun `the message and the stack trace are sanitized`() {
        Timber.plant(tree)
        val error = UnknownHostException("Unable to resolve host \"abs.example.com\": No address associated with hostname")
        Timber.w(error, "Refreshing from https://abs.example.com/api/libraries for reader@example.org failed")
        val written = log.read()
        assertTrue(written.contains("W DiagnosticsFileTreeTest: Refreshing from <server> for <email> failed"))
        assertTrue(written.contains("java.net.UnknownHostException"))
        assertTrue(written.contains("\tat org.evoionosp.abstrak.data.diagnostics.DiagnosticsFileTreeTest"))
        assertFalse("example" in written)
    }

    @Test
    fun `certificate names and fingerprints never reach the diagnostics file`() {
        Timber.plant(tree)
        val error =
            SSLPeerUnverifiedException(
                """
                Hostname homeNAS not verified:
                    certificate: sha256/AbCdEf0123456789+/=
                    DN: CN=homeNAS, O=Private Organization, OU=Family
                    subjectAltNames: [homeNAS, MyNas.local]
                Certificate pinning failure!
                  Peer certificate chain:
                    sha256/OtherPin0123456789=: CN=homeNAS, O=Private Organization
                  Pinned certificates for MyNas.local:
                    sha256/ExpectedPin0123456789=
                """.trimIndent(),
            )
        Timber.w(error, "A secure connection failed")
        Timber.w("Could not connect to MyNas.local")
        val written = log.read()
        listOf("homeNAS", "MyNas", "Private Organization", "Family", "AbCdEf", "OtherPin", "ExpectedPin").forEach {
            assertFalse("Diagnostics contain $it", it in written)
        }
        assertTrue("SSLPeerUnverifiedException" in written)
    }

    @Test
    fun `logging never throws, even when the file can't be written`() {
        val blocked = File(folder.newFile("blocked"), "inside")
        val tree = DiagnosticsFileTree(DiagnosticsLog(DiagnosticsFiles(blocked, blocked)), clock)
        Timber.plant(tree)
        Timber.e(IllegalStateException("boom"), "Something failed")
    }
}
