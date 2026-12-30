package org.evoionosp.abstrak.data.diagnostics
import android.net.Uri
import androidx.core.content.FileProvider

/**
 * Shares diagnostics reports from the cache (`res/xml/diagnostics_paths.xml`), each read-only and only
 * with the app a share grants it to. A class of its own, so no library's FileProvider can clash with it.
 */
class DiagnosticsFileProvider : FileProvider() {
    /** Android has no type for `.log` files, and would pass a report off as one no app can read. */
    override fun getType(uri: Uri): String = "text/plain"
}
