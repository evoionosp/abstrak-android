package org.evoionosp.abstrak.presentation.bookdetails
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus

/**
 * Why Play or a download can't work now, said where they are: offline, with the book not downloaded, or only part of
 * it. Null online, and with the book downloaded.
 */
@Composable
@ReadOnlyComposable
internal fun offlineNotice(state: BookDetailsUiState): String? {
    val offline = state.offline ?: return null
    if (state.bookDownload.status == DownloadButtonStatus.DOWNLOADED) return null
    val offlineMode = offline == Offline.OFFLINE_MODE
    return stringResource(
        when {
            !state.hasDownloadedAudio && offlineMode -> R.string.book_details_offline_mode_not_downloaded
            !state.hasDownloadedAudio -> R.string.book_details_offline_not_downloaded
            offlineMode -> R.string.book_details_offline_mode_partly_downloaded
            else -> R.string.book_details_offline_partly_downloaded
        },
    )
}
