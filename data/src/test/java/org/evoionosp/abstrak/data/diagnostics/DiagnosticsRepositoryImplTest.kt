package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticsRepositoryImplTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val files = DiagnosticsFiles(context)
    private val log = DiagnosticsLog(files)
    private val dispatcher = StandardTestDispatcher()
    private val clock = Clock.fixed(Instant.parse("2026-12-01T07:45:01Z"), ZoneId.of("America/Los_Angeles"))

    private fun repository(files: DiagnosticsFiles = this.files) = DiagnosticsRepositoryImpl(context, files, log, clock, dispatcher)

    /** FileProvider keeps each authority's folders for the process, and each test has a cache folder of its own. */
    @Before
    fun forgetProviderFolders() {
        FileProvider::class.java
            .getDeclaredField("sCache")
            .apply { isAccessible = true }
            .let { (it.get(null) as MutableMap<*, *>).clear() }
    }

    @Test
    fun `the report goes to the cache and is shared through the app's own provider`() =
        runTest(dispatcher) {
            shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).versionName = "0.1.1-foss-debug"
            shadowOf(context.packageManager).setInstallSourceInfo(context.packageName, null, "org.fdroid.fdroid")
            log.append("2026-11-30 23:40:12.345 -08:00 W LibraryRepositoryImpl: Refreshing the libraries failed with HTTP 502")
            File(files.crashes, "crash-1796110812345.txt").apply {
                parentFile!!.mkdirs()
                writeText("Crashed: 2026-11-30 23:40:12.345 -08:00\njava.lang.IllegalStateException: boom\n")
            }
            File(files.exits, "exit-1796024043120.txt").apply {
                parentFile!!.mkdirs()
                writeText("Ended: 2026-11-29 23:34:03.120 -08:00\nReason: ANR, the app stopped responding\n")
            }
            val uri = Uri.parse(repository().writeReport())
            assertEquals("content", uri.scheme)
            assertEquals("${context.packageName}.diagnostics", uri.authority)
            val report = File(files.reports, uri.lastPathSegment!!)
            assertEquals("abstrak-diagnostics-20261130-234501.txt", report.name)
            val text = report.readText()
            assertTrue(text.startsWith("Abstrak diagnostics\nApp: 0.1.1-foss-debug ("))
            assertTrue("Installed by: org.fdroid.fdroid" in text)
            assertTrue("java.lang.IllegalStateException: boom" in text)
            assertTrue(text.indexOf("Reason: ANR, the app stopped responding") > text.indexOf("Earlier app exits, newest first"))
            assertTrue("W LibraryRepositoryImpl: Refreshing the libraries failed with HTTP 502" in text)
            context.contentResolver.openInputStream(uri)!!.use { assertEquals(text, it.reader().readText()) }
        }

    @Test
    fun `a new report replaces the one before`() =
        runTest(dispatcher) {
            val old =
                File(files.reports, "abstrak-diagnostics-20261101-120000.txt").apply {
                    parentFile!!.mkdirs()
                    writeText("old")
                }
            assertNotNull(repository().writeReport())
            assertFalse(old.exists())
            assertEquals(1, files.reports.listFiles()!!.size)
        }

    @Test
    fun `a report that can't be written comes back as nothing to share`() =
        runTest(dispatcher) {
            val blocked = File(context.cacheDir, "blocked").apply { writeText("a file where the folder would go") }
            val files = DiagnosticsFiles(context.noBackupFilesDir, blocked)
            assertNull(repository(files).writeReport())
        }

    @Test
    fun `the environment names this build and this device`() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).versionName = "0.1.1-play-release"
        val environment = repository().environment
        assertEquals("0.1.1-play-release", environment.versionName)
        assertEquals(34, environment.apiLevel)
        assertEquals("14", environment.androidRelease)
    }
}
