package org.evoionosp.abstrak.presentation.ui.book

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
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.authorizedImageRequest

/** The cover's pixels decoded this small and stretched out read as a soft blur, on any Android version. */
private const val BACKDROP_PX = 12

/**
 * The cover blown up and blurred into a glow behind a page's header, fading into [fadeTo]
 * (the page's surface) at the bottom.
 */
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
    val request =
        remember(coverUrl, title, author, accessToken) {
            authorizedImageRequest(context, accessToken, CoverArt(url = coverUrl, title = title, author = author))
                .newBuilder()
                .size(BACKDROP_PX)
                .memoryCacheKey("backdrop:$coverUrl")
                .build()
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
