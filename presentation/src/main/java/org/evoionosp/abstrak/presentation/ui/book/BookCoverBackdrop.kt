package org.evoionosp.abstrak.presentation.ui.book

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import org.evoionosp.abstrak.presentation.ui.image.BLUR_PX
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.authorizedImageRequest
import org.evoionosp.abstrak.presentation.ui.image.reloadRound

/** The cover's pixels decoded this small and stretched out read as a soft blur, on any Android version. */
private const val BACKDROP_PX = 12

@Composable
fun BookCoverBackdrop(
    coverUrl: String,
    title: String,
    author: String,
    modifier: Modifier = Modifier,
    fadeTo: Color = MaterialTheme.colorScheme.surface,
) {
    val context = LocalContext.current
    val accessToken = LocalAccessToken.current
    val cover = CoverArt(url = coverUrl, title = title, author = author)
    val round = reloadRound(cover)
    val request =
        remember(cover, accessToken, round) {
            bookCoverBackdropRequest(context, accessToken, cover, round)
        }
    Box(modifier = modifier) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.Low,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier =
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to fadeTo.copy(alpha = 0.3f),
                        0.5f to fadeTo.copy(alpha = 0.62f),
                        1f to fadeTo,
                    ),
                ),
        )
    }
}

internal fun bookCoverBackdropRequest(
    context: Context,
    accessToken: String,
    cover: CoverArt,
    round: Int = 0,
): ImageRequest =
    authorizedImageRequest(context, accessToken, cover, round)
        .newBuilder()
        .size(BACKDROP_PX)
        .setParameter(BLUR_PX, BACKDROP_PX, memoryCacheKey = null)
        // as its cropping image asks for it, so a copy loaded ahead is the one it draws
        .scale(Scale.FILL)
        .memoryCacheKey("backdrop:${cover.url}")
        .build()
