package org.evoionosp.abstrak.data.diagnostics
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticsLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun files() = DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache"))

    @Test
    fun `lines come back oldest first, once written`() {
        val log = DiagnosticsLog(files())
        log.append("first")
        log.append("second")
        assertEquals("first\nsecond\n", log.read())
    }

    @Test
    fun `a full file rolls over, and only two files are kept`() {
        val files = files()
        val log = DiagnosticsLog(files, maxFileBytes = 40, writer = DiagnosticsLog.newWriter())
        (1..30).forEach { log.append("line %02d".format(it)) }
        val kept = log.read().lines().filter { it.isNotEmpty() }
        assertTrue(files.log.length() <= 40)
        assertTrue(files.previousLog.length() <= 40)
        assertEquals(listOf(files.previousLog, files.log), files.directory.listFiles()!!.sorted())
        // the newest lines, in order, with the oldest dropped
        assertEquals("line 30", kept.last())
        assertEquals((31 - kept.size..30).map { "line %02d".format(it) }, kept)
        assertFalse("line 01" in kept)
    }

    @Test
    fun `the default cap is two files of 256 KB`() {
        assertEquals(256L * 1024, DiagnosticsLog.MAX_FILE_BYTES)
    }

    @Test
    fun `a very long entry is cut short`() {
        val log = DiagnosticsLog(files())
        log.append("x".repeat(DiagnosticsLog.MAX_ENTRY_CHARS + 500))
        assertEquals(DiagnosticsLog.MAX_ENTRY_CHARS, log.read().trimEnd().length)
    }

    @Test
    fun `a directory it can't write loses the lines without an exception`() {
        val blocked = folder.newFile("no_backup_is_a_file")
        val files = DiagnosticsFiles(File(blocked, "inside"), folder.newFolder("cache"))
        val log = DiagnosticsLog(files)
        log.append("lost")
        assertEquals("", log.read())
    }

    @Test
    fun `a writer that's gone loses the line without an exception`() {
        val writer = DiagnosticsLog.newWriter().apply { shutdownNow() }
        val log = DiagnosticsLog(files(), DiagnosticsLog.MAX_FILE_BYTES, writer)
        log.append("lost")
        assertEquals("", log.read())
    }
}
