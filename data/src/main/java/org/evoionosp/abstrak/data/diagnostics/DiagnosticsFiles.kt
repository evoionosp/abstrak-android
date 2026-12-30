package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale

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

/** Local time with its UTC offset, as every line and record shows it: `2026-11-30 23:40:12.345 -08:00`. */
internal val DIAGNOSTICS_TIME: DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        "yyyy-MM-dd HH:mm:ss.SSS xxx",
        Locale.ROOT,
    )
