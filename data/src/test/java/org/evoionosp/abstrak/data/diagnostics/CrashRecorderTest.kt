package org.evoionosp.abstrak.data.diagnostics
import android.util.Log
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import timber.log.Timber

class CrashRecorderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val environment =
        AppEnvironment(
            versionName = "0.1.1-foss-release",
            versionCode = 101,
            androidRelease = "14",
            apiLevel = 34,
            manufacturer = "Google",
            model = "Pixel 8",
            installer = null,
        )
    private val handedOn = mutableListOf<Pair<Thread, Throwable>>()
    private val previous = Thread.UncaughtExceptionHandler { thread, throwable -> handedOn += thread to throwable }
    private var now = Instant.parse("2026-12-01T07:40:12.345Z")
    private val crashes by lazy { File(folder.root, "crashes") }

    @Test
    fun `a record that can't be read is left out, with a warning, and the others still come`() {
        val logged = CapturingTree().also(Timber::plant)
        try {
            crashes.mkdirs()
            crashes.resolve("crash-1.txt").writeText("Crashed: one")
            crashes.resolve("crash-2.txt").mkdirs()
            assertEquals(listOf("Crashed: one"), CrashRecorder.recordedCrashes(crashes))
            val warning = logged.entries.single()
            assertEquals(Log.WARN, warning.priority)
            assertTrue(warning.message, "crash-2.txt" in warning.message)
            assertTrue(warning.throwable is IOException)
        } finally {
            Timber.uproot(logged)
        }
    }

    private fun recorder(directory: File = crashes) =
        CrashRecorder(
            directory = directory,
            environment = { environment },
            next = previous,
            clock =
                object : Clock() {
                    override fun getZone(): ZoneId = ZoneId.of("America/Los_Angeles")

                    override fun withZone(zone: ZoneId?): Clock = this

                    override fun instant(): Instant = now
                },
        )

    @Test
    fun `a crash is written with the build, the device, the thread and the whole trace, sanitized`() {
        val thread = Thread({}, "OkHttp https://abs.example.com/api/items/li_1")
        val crash = IllegalStateException("No book", IllegalArgumentException("for reader@example.org"))
        recorder().uncaughtException(thread, crash)
        val record = CrashRecorder.recordedCrashes(crashes).single()
        val lines = record.lines()
        assertEquals("Crashed: 2026-11-30 23:40:12.345 -08:00", lines[0])
        assertEquals("App: 0.1.1-foss-release (101)", lines[1])
        assertEquals("System: Android 14 (API 34)", lines[2])
        assertEquals("Device: Google Pixel 8", lines[3])
        assertEquals("Thread: OkHttp <server>", lines[4])
        assertEquals("java.lang.IllegalStateException: No book", lines[5])
        assertTrue(lines[6].startsWith("\tat org.evoionosp.abstrak.data.diagnostics.CrashRecorderTest"))
        assertTrue("Caused by: java.lang.IllegalArgumentException: for <email>" in record)
        assertFalse("example" in record)
    }

    @Test
    fun `then the crash goes on to the handler that was there before`() {
        val crash = RuntimeException("boom")
        recorder().uncaughtException(Thread.currentThread(), crash)
        assertSame(crash, handedOn.single().second)
    }

    @Test
    fun `only the three newest crashes are kept, newest first`() {
        val recorder = recorder()
        (1..5).forEach { n ->
            now = now.plusSeconds(60)
            recorder.uncaughtException(Thread.currentThread(), RuntimeException("crash $n"))
        }
        val kept = CrashRecorder.recordedCrashes(crashes)
        assertEquals(CrashRecorder.KEPT, kept.size)
        assertEquals(listOf("crash 5", "crash 4", "crash 3"), kept.map { it.lines()[5].substringAfter(": ") })
        assertEquals(3, crashes.listFiles()!!.size)
    }

    @Test
    fun `two crashes in the same millisecond are both kept`() {
        val recorder = recorder()
        recorder.uncaughtException(Thread.currentThread(), RuntimeException("first"))
        recorder.uncaughtException(Thread.currentThread(), RuntimeException("second"))
        assertEquals(
            listOf("second", "first"),
            CrashRecorder.recordedCrashes(crashes).map { it.lines()[5].substringAfter(": ") },
        )
    }

    @Test
    fun `a write that fails still hands the crash on, and throws nothing`() {
        val blocked = File(folder.newFile("blocked"), "crashes")
        val crash = RuntimeException("boom")
        recorder(blocked).uncaughtException(Thread.currentThread(), crash)
        assertSame(crash, handedOn.single().second)
        assertEquals(emptyList<String>(), CrashRecorder.recordedCrashes(blocked))
    }

    @Test
    fun `without the build's details the trace is still recorded`() {
        val recorder =
            CrashRecorder(crashes, { error("no package manager") }, previous, Clock.fixed(now, ZoneOffset.UTC))
        recorder.uncaughtException(Thread.currentThread(), RuntimeException("boom"))
        val lines = CrashRecorder.recordedCrashes(crashes).single().lines()
        assertEquals("Crashed: 2026-12-01 07:40:12.345 +00:00", lines[0])
        assertEquals("Thread: ${Thread.currentThread().name}", lines[1])
        assertEquals("java.lang.RuntimeException: boom", lines[2])
    }
}
