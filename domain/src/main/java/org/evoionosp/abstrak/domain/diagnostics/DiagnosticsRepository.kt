package org.evoionosp.abstrak.domain.diagnostics

/** Diagnostics kept on the device: they leave it only in a report the user chooses to share. */
interface DiagnosticsRepository {
    val environment: AppEnvironment

    /**
     * Writes the report (the build and the device, recorded crashes and earlier app exits, recent app events,
     * warnings and errors) as a plain-text file to share, and returns the content URI to share it by; null when it
     * can't be written.
     */
    suspend fun writeReport(): String?
}
