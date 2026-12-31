package org.evoionosp.abstrak.presentation.ui.image

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.request.ImageRequest

/** [round]: which load of the cover this is ([CoverReloads]); a request of its own makes the image load again. */
internal fun coverImageRequest(
    context: Context,
    cover: CoverArt,
    round: Int = 0,
): ImageRequest =
    ImageRequest
        .Builder(context)
        .data(cover)
        .crossfade(true)
        .diskCachePolicy(CachePolicy.ENABLED)
        .memoryCachePolicy(CachePolicy.ENABLED)
        // not in the memory cache's key, so a cover loaded again is found where a first frame looks for it
        .apply { if (round > 0) setParameter(RELOAD_ROUND, round, memoryCacheKey = null) }
        .build()

@Composable
internal fun rememberCoverImageRequest(cover: CoverArt): ImageRequest {
    val context = LocalContext.current
    val round = reloadRound(cover)
    return remember(cover, round) { coverImageRequest(context, cover, round) }
}

/** Which load of [cover] to ask for ([CoverReloads.round]). */
@Composable
internal fun reloadRound(cover: CoverArt): Int = LocalCoverReloads.current.round(cover.url)

private const val RELOAD_ROUND = "reload_round"
