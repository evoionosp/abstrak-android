package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel

/** How a book that can't be opened looks: an ebook, or a book that isn't downloaded while offline. */
internal object UnsupportedBookDefaults {
    const val CONTENT_ALPHA = 0.38f
    val CoverFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
}

/**
 * Wraps a catalog book's click: an ebook, or a book with nothing downloaded while the app is
 * offline, explains itself in a snackbar instead of opening.
 */
@Composable
internal fun rememberCatalogBookClick(onOpenAudiobook: (AudiobookUiModel) -> Unit): (AudiobookUiModel) -> Unit {
    val snackbar = LocalSnackbarController.current
    val availability by rememberUpdatedState(LocalCatalogAvailability.current)
    val currentOnOpenAudiobook by rememberUpdatedState(onOpenAudiobook)
    return remember(snackbar) {
        { audiobook ->
            when {
                !audiobook.hasAudio -> {
                    snackbar.warning(R.string.catalog_ebook_not_supported)
                }

                !availability.isPlayable(audiobook) -> {
                    snackbar.warning(
                        if (availability.isOfflineMode) {
                            R.string.catalog_offline_mode_not_downloaded
                        } else {
                            R.string.catalog_offline_not_downloaded
                        },
                    )
                }

                else -> {
                    currentOnOpenAudiobook(audiobook)
                }
            }
        }
    }
}
