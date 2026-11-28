package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.Coil
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.ui.book.bookCoverBackdropRequest
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.authorizedImageRequest

/** How long the page waits for its cover before showing anyway and finishing in place. */
internal const val BOOK_DETAILS_READY_TIMEOUT_MILLIS = 3_000L

/**
 * Whether a page can show as it will look: once [colorsSettled] and [loadImages] has run, or after
 * [timeoutMillis] with whatever has loaded by then. Starts over for a new [key].
 */
@Composable
internal fun rememberPageReady(
    key: Any,
    colorsSettled: Boolean,
    loadImages: suspend () -> Unit,
    timeoutMillis: Long = BOOK_DETAILS_READY_TIMEOUT_MILLIS,
): Boolean {
    var imagesLoaded by remember(key) { mutableStateOf(false) }
    var timedOut by remember(key) { mutableStateOf(false) }
    val load by rememberUpdatedState(loadImages)
    LaunchedEffect(key) {
        load()
        imagesLoaded = true
    }
    LaunchedEffect(key) {
        delay(timeoutMillis)
        timedOut = true
    }
    return (imagesLoaded && colorsSettled) || timedOut
}

/**
 * Loads [audiobook]'s cover, at [coverSize], and the backdrop drawn from it into memory, as the
 * page's images will ask for them, so the page draws both on its first frame.
 */
@Composable
internal fun rememberBookImagesLoader(
    audiobook: Audiobook,
    coverSize: Dp,
): suspend () -> Unit {
    val context = LocalContext.current
    val accessToken = LocalAccessToken.current
    val coverPx = with(LocalDensity.current) { coverSize.roundToPx() }
    return remember(audiobook.coverUrl, audiobook.title, audiobook.author, accessToken, coverPx) {
        {
            val loader = Coil.imageLoader(context)
            val cover = CoverArt(url = audiobook.coverUrl, title = audiobook.title, author = audiobook.author)
            coroutineScope {
                launch {
                    loader.execute(
                        authorizedImageRequest(context, accessToken, cover)
                            .newBuilder()
                            .size(coverPx, coverPx)
                            // as the cropping cover image asks for it
                            .scale(Scale.FILL)
                            .precision(Precision.INEXACT)
                            .build(),
                    )
                }
                launch { loader.execute(bookCoverBackdropRequest(context, accessToken, cover)) }
            }
        }
    }
}
