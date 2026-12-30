package org.evoionosp.abstrak.data.diagnostics
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.data.test.CapturingTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber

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
            assertEquals("abstrak-diagnostics-20261130-234501.log", report.name)
            assertEquals("text/plain", context.contentResolver.getType(uri))
            val text = report.readText()
            assertTrue(text.startsWith("Abstrak diagnostics\nApp: 0.1.1-foss-debug ("))
            assertTrue("Installed by: org.fdroid.fdroid" in text)
            assertTrue("java.lang.IllegalStateException: boom" in text)
            assertTrue(text.indexOf("Reason: ANR, the app stopped responding") > text.indexOf("Earlier app exits, newest first"))
            assertTrue("W LibraryRepositoryImpl: Refreshing the libraries failed with HTTP 502" in text)
            context.contentResolver.openInputStream(uri)!!.use { assertEquals(text, it.reader().readText()) }
        }

    @Test
    fun `a new report leaves only the one before it, which an app may still be reading`() =
        runTest(dispatcher) {
            val (oldest, older, last) =
                listOf("20261101-120000.txt", "20261102-120000.log", "20261103-120000.log").mapIndexed { index, name ->
                    File(files.reports, "abstrak-diagnostics-$name").apply {
                        parentFile!!.mkdirs()
                        writeText("old")
                        setLastModified(1_000_000L + index * 1_000)
                    }
                }
            assertNotNull(repository().writeReport())
            assertFalse(oldest.exists())
            assertFalse(older.exists())
            assertTrue(last.exists())
            assertEquals(2, files.reports.listFiles()!!.size)
        }

    @Test
    fun `a report that can't be written comes back as nothing to share`() =
        runTest(dispatcher) {
            val blocked = File(context.cacheDir, "blocked").apply { writeText("a file where the folder would go") }
            val files = DiagnosticsFiles(context.noBackupFilesDir, blocked)
            assertNull(repository(files).writeReport())
        }

    @Test
    fun `a report saved to a picked file replaces what was there, and the app keeps a copy to open as text`() =
        runTest(dispatcher) {
            log.append("2026-11-30 23:40:12.345 -08:00 W LibraryRepositoryImpl: Refreshing the libraries failed with HTTP 502")
            val picked = documents("picked.log").apply { writeText("an earlier, longer file\n".repeat(10_000)) }
            val copy = Uri.parse(repository().saveReport(uriOf(picked)))
            assertTrue(picked.readText().startsWith("Abstrak diagnostics\n"))
            assertTrue(picked.readText().endsWith("Refreshing the libraries failed with HTTP 502\n"))
            context.contentResolver.openInputStream(copy)!!.use { assertEquals(picked.readText(), it.reader().readText()) }
            assertEquals("${context.packageName}.diagnostics", copy.authority)
            assertEquals("text/plain", context.contentResolver.getType(copy))
            assertEquals(repository().reportFileName(), copy.lastPathSegment)
        }

    @Test
    fun `a report that can't be saved says so, and the log doesn't name the folder`() =
        runTest(dispatcher) {
            val logged = CapturingTree().also(Timber::plant)
            try {
                assertNull(repository().saveReport(uriOf(File(documents("Private folder"), "report.log"))))
            } finally {
                Timber.uproot(logged)
            }
            assertEquals("Saving the diagnostics report failed: FileNotFoundException", logged.entries.single().message)
            assertNull(logged.entries.single().throwable)
        }

    /** A file of the folder that stands in for those the system's file picker offers. */
    private fun documents(name: String): File {
        Robolectric.buildContentProvider(DocumentsProvider::class.java).create("documents")
        return File(context.filesDir, name)
    }

    private fun uriOf(file: File): String =
        Uri
            .Builder()
            .scheme("content")
            .authority("documents")
            .appendPath(file.path)
            .toString()

    class DocumentsProvider : ContentProvider() {
        override fun openFile(
            uri: Uri,
            mode: String,
        ): ParcelFileDescriptor = ParcelFileDescriptor.open(File(uri.lastPathSegment!!), ParcelFileDescriptor.parseMode(mode))

        override fun onCreate() = true

        override fun getType(uri: Uri) = null

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ) = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ) = null

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0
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
