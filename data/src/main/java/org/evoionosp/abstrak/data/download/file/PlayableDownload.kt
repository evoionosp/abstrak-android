package org.evoionosp.abstrak.data.download.file
import java.io.File

/** The one file test that playback, the start-up storage check and the downloader all share. */
internal fun isPlayableDownload(path: String?): Boolean {
    val file = path?.let(::File) ?: return false
    return file.isFile && file.canRead() && file.length() > 0
}
