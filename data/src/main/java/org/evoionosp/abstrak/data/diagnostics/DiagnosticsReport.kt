package org.evoionosp.abstrak.data.diagnostics
import java.time.ZonedDateTime
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment

/**
 * The report a user shares: the build and the device, then the recorded crashes and the earlier app exits Android
 * kept, then the recent log.
 */
internal fun diagnosticsReport(
    environment: AppEnvironment,
    writtenAt: ZonedDateTime,
    crashes: List<String>,
    exits: List<String>,
    log: String,
): String =
    buildString {
        appendLine("Abstrak diagnostics")
        appendLine("App: ${environment.appVersion}")
        appendLine("System: ${environment.androidVersion}")
        appendLine("Device: ${environment.device}")
        appendLine("Installed by: ${environment.installer ?: "unknown"}")
        appendLine("Written: ${DIAGNOSTICS_TIME.format(writtenAt)}")
        section("Crashes, newest first")
        records(crashes)
        section("Earlier app exits, newest first")
        records(exits)
        section("Recent app events, warnings and errors, oldest first")
        if (log.isBlank()) appendLine(NONE) else appendLine(LogSanitizer.sanitize(log.trimEnd()))
    }

private fun StringBuilder.records(records: List<String>) {
    if (records.isEmpty()) {
        appendLine(NONE)
    } else {
        append(records.joinToString("\n") { LogSanitizer.sanitize(it.trimEnd()) + "\n" })
    }
}

private fun StringBuilder.section(title: String) {
    appendLine()
    appendLine(title)
    appendLine("-".repeat(title.length))
}

private const val NONE = "None recorded."
