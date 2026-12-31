package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import java.io.File
import java.io.IOException
import java.time.format.DateTimeFormatter
import java.util.Locale
import timber.log.Timber

/**
 * Where diagnostics live. The log, the crash records and the records of earlier app exits are app-private, in
 * no-backup storage, which no backup copies; a report is written to the cache, where the system may clear it.
 */
class DiagnosticsFiles(
    noBackupDir: File,
    cacheDir: File,
) {
    constructor(context: Context) : this(context.noBackupFilesDir, context.cacheDir)

    val directory = File(noBackupDir, "diagnostics")
    val log = File(directory, "log.txt")
    val previousLog = File(directory, "log.1.txt")
    val crashes = File(directory, "crashes")
    val exits = File(directory, "exits")

    /** When the newest app exit already read ended, so each one is recorded once. */
    val exitsReadUpTo = File(directory, "exits-read-up-to.txt")
    val reports = File(cacheDir, "diagnostics")
}

/** What each of the record [files] says; one that can't be read is left out. */
internal fun readRecords(files: List<File>): List<String> =
    files.mapNotNull { file ->
        try {
            file.readText()
        } catch (exception: IOException) {
            Timber.w(exception, "Reading the diagnostics record %s failed", file.name)
            null
        }
    }

/** Local time with its UTC offset, as every line and record shows it: `2026-11-30 23:40:12.345 -08:00`. */
internal val DIAGNOSTICS_TIME: DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        "yyyy-MM-dd HH:mm:ss.SSS xxx",
        Locale.ROOT,
    )
