package org.evoionosp.abstrak.domain.diagnostics

/** Diagnostics kept on the device: they leave it only in a report the user chooses to share or save. */
interface DiagnosticsRepository {
    val environment: AppEnvironment

    /**
     * Writes the report (the build and the device, recorded crashes and earlier app exits, recent app events,
     * warnings and errors) as a plain-text file to share, and returns the content URI to share it by; null when it
     * can't be written.
     */
    suspend fun writeReport(): String?

    /** The name to suggest for a report saved now: its date and time keep it apart from the others. */
    fun reportFileName(): String

    /**
     * Writes the report to the document at [uri] too, replacing what's there, and returns the content URI of the
     * device's copy to open it by, as [writeReport] does; null when it can't be saved.
     */
    suspend fun saveReport(uri: String): String?
}
