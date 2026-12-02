package org.evoionosp.abstrak.data.diagnostics
import java.io.FileOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The diagnostics log: lines in two files of up to [maxFileBytes] each, the older file dropped when the
 * newer one fills. One background thread writes them, so a caller never waits and never sees an error;
 * with its queue full, a line is dropped instead.
 */
class DiagnosticsLog internal constructor(
    private val files: DiagnosticsFiles,
    private val maxFileBytes: Long,
    private val writer: ExecutorService,
) {
    constructor(files: DiagnosticsFiles) : this(files, MAX_FILE_BYTES, newWriter())

    fun append(entry: String) {
        try {
            writer.execute { write(entry.take(MAX_ENTRY_CHARS)) }
        } catch (_: RuntimeException) {
            // a writer that's gone loses the line, never the caller's work
        }
    }

    /** Both files' lines, oldest first, read once every line appended before is written. */
    fun read(): String =
        try {
            writer.submit<String> { readFiles() }.get(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            readFiles()
        } catch (_: Exception) {
            readFiles()
        }

    private fun write(entry: String) {
        try {
            val bytes = "$entry\n".toByteArray(Charsets.UTF_8)
            files.directory.mkdirs()
            if (files.log.length() > 0 && files.log.length() + bytes.size > maxFileBytes) {
                files.previousLog.delete()
                files.log.renameTo(files.previousLog)
            }
            FileOutputStream(files.log, true).use { it.write(bytes) }
        } catch (_: Exception) {
            // a full or unwritable disk loses the line, never the app
        }
    }

    private fun readFiles(): String =
        listOf(files.previousLog, files.log).joinToString("") { file ->
            try {
                if (file.isFile) file.readText() else ""
            } catch (_: Exception) {
                ""
            }
        }

    internal companion object {
        const val MAX_FILE_BYTES = 256L * 1024
        const val MAX_ENTRY_CHARS = 16_000
        const val QUEUE_CAPACITY = 512
        const val READ_TIMEOUT_SECONDS = 5L

        fun newWriter(): ExecutorService =
            ThreadPoolExecutor(
                1,
                1,
                0L,
                TimeUnit.MILLISECONDS,
                ArrayBlockingQueue(QUEUE_CAPACITY),
                { task -> Thread(task, "abstrak-diagnostics").apply { isDaemon = true } },
                ThreadPoolExecutor.DiscardPolicy(),
            )
    }
}
