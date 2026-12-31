package org.evoionosp.abstrak.presentation.ui.download

import kotlinx.coroutines.CancellationException
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.snackbar.SnackbarType
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import timber.log.Timber

/** What the listener asks of a download, with what to say when the device can't do it, as on a full disk. */
internal enum class DownloadRequest(
    private val failure: UiText,
) {
    DOWNLOAD(UiText.Resource(R.string.downloads_status_failed)),
    CANCEL(UiText.Resource(R.string.error_unknown)),
    DELETE(UiText.Plural(R.plurals.downloads_delete_failed, 1)),
    ;

    /** Runs [work] on the download of [audiobookId]; one that fails is logged and said through [show]. */
    suspend fun run(
        audiobookId: String,
        show: (SnackbarMessage) -> Unit,
        work: suspend () -> Unit,
    ) {
        try {
            work()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Timber.w(exception, "Download request %s for %s failed", name, audiobookId)
            ShownErrors.error("${name}_FAILED", "Downloads")
            show(SnackbarMessage(failure, SnackbarType.ERROR))
        }
    }
}
