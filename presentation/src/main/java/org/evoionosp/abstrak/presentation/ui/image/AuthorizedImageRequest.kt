package org.evoionosp.abstrak.presentation.ui.image
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.request.ImageRequest

val LocalAccessToken =
    compositionLocalOf<String> {
        error("No access token provided")
    }

/** [round]: which load of a cover this is ([CoverReloads]); a request of its own makes the image load again. */
internal fun authorizedImageRequest(
    context: Context,
    accessToken: String,
    data: Any,
    round: Int = 0,
): ImageRequest =
    ImageRequest
        .Builder(context)
        .data(data)
        .crossfade(true)
        .diskCachePolicy(CachePolicy.ENABLED)
        .memoryCachePolicy(CachePolicy.ENABLED)
        .addHeader("Authorization", "Bearer $accessToken")
        // not in the memory cache's key, so a cover loaded again is found where a first frame looks for it
        .apply { if (round > 0) setParameter(RELOAD_ROUND, round, memoryCacheKey = null) }
        .build()

@Composable
internal fun rememberAuthorizedImageRequest(data: Any): ImageRequest {
    val context = LocalContext.current
    val accessToken = LocalAccessToken.current
    val round = reloadRound(data)
    return remember(data, accessToken, round) {
        authorizedImageRequest(context, accessToken, data, round)
    }
}

/** Which load of [data]'s cover to ask for ([CoverReloads.round]); 0 for anything that isn't a cover. */
@Composable
internal fun reloadRound(data: Any): Int = (data as? CoverArt)?.let { LocalCoverReloads.current.round(it.url) } ?: 0

private const val RELOAD_ROUND = "reload_round"
