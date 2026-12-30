package org.evoionosp.abstrak.presentation.ui.link
import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.UriHandler
import timber.log.Timber

/** Opens [url] in the browser. With nothing on the device to open it, a tap does nothing rather than crash. */
fun UriHandler.openIfAble(url: String) {
    try {
        openUri(url)
    } catch (_: IllegalArgumentException) {
        // Compose's handler says so this way when no app takes the address
        Timber.i("No app opens the link")
    } catch (_: ActivityNotFoundException) {
        // and older ones this way
        Timber.i("No app opens the link")
    }
}
