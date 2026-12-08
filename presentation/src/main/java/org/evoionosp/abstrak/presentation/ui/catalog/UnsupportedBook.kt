package org.evoionosp.abstrak.presentation.ui.catalog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel

/** How a book that can't play looks: an ebook, or a book that isn't downloaded while offline. */
internal object UnsupportedBookDefaults {
    const val CONTENT_ALPHA = 0.38f
    val CoverFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
}

/** Opens an audiobook's page, offline too, where the page says what can't work. An ebook says reading isn't supported. */
@Composable
internal fun rememberCatalogBookClick(onOpenAudiobook: (AudiobookUiModel) -> Unit): (AudiobookUiModel) -> Unit {
    val snackbar = LocalSnackbarController.current
    val currentOnOpenAudiobook by rememberUpdatedState(onOpenAudiobook)
    return remember(snackbar) {
        { audiobook ->
            if (audiobook.hasAudio) {
                currentOnOpenAudiobook(audiobook)
            } else {
                snackbar.ebookNotSupported()
            }
        }
    }
}

/** Plays an audiobook, or opens its page where it can't play now, offline and not downloaded, which says why. */
@Composable
internal fun rememberCatalogBookPlay(
    onPlayAudiobook: (AudiobookUiModel) -> Unit,
    onOpenAudiobook: (AudiobookUiModel) -> Unit,
): (AudiobookUiModel) -> Unit {
    val snackbar = LocalSnackbarController.current
    val availability by rememberUpdatedState(LocalCatalogAvailability.current)
    val currentOnPlayAudiobook by rememberUpdatedState(onPlayAudiobook)
    val currentOnOpenAudiobook by rememberUpdatedState(onOpenAudiobook)
    return remember(snackbar) {
        { audiobook ->
            when {
                !audiobook.hasAudio -> snackbar.ebookNotSupported()
                availability.isPlayable(audiobook) -> currentOnPlayAudiobook(audiobook)
                else -> currentOnOpenAudiobook(audiobook)
            }
        }
    }
}

private fun SnackbarController.ebookNotSupported() {
    ShownErrors.warning("EBOOK_NOT_SUPPORTED", "Catalog")
    warning(R.string.catalog_ebook_not_supported)
}
