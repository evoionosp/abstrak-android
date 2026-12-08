package org.evoionosp.abstrak.data.diagnostics
import androidx.core.content.FileProvider

/**
 * Shares diagnostics reports from the cache (`res/xml/diagnostics_paths.xml`), each read-only and only
 * with the app a share grants it to. A class of its own, so no library's FileProvider can clash with it.
 */
class DiagnosticsFileProvider : FileProvider()
