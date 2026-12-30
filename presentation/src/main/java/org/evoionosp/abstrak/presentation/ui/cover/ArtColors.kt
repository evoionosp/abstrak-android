package org.evoionosp.abstrak.presentation.ui.cover
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.decode.DataSource
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import timber.log.Timber

private const val SAMPLE_DECODE_PX = 64
private const val MAX_ART_COLORS = 128
private const val ALPHA_SHIFT = 24
private const val MIN_OPAQUE_ALPHA = 128

/** Below this chroma a cover's best color is a tinted gray, so the player turns gray rather than inventing a hue. */
internal const val MIN_SEED_CHROMA = 10.0

private val artColorsCache = ConcurrentHashMap<Any, ArtColors>()

/** [seed] is scored the way Android scores wallpapers, or null when the cover is all grays. */
internal data class ArtColors(
    val dominant: Color,
    val seed: Color?,
)

@Composable
internal fun rememberArtColors(request: ImageRequest): ArtColors? = rememberArtColorsLoad(request).colors

/** Pulling a cover's colors: [isDone] once it's over, with [colors] null if the image gave none. */
internal data class ArtColorsLoad(
    val colors: ArtColors?,
    val isDone: Boolean,
)

/** Read again for each [request], so a cover that loads again after it couldn't gives its own colors. */
@Composable
internal fun rememberArtColorsLoad(request: ImageRequest): ArtColorsLoad {
    val context = LocalContext.current
    val key = request.data
    var load by remember(request) {
        mutableStateOf(
            artColorsCache[key]?.let { ArtColorsLoad(it, isDone = true) } ?: ArtColorsLoad(null, isDone = false),
        )
    }
    LaunchedEffect(request) {
        if (load.isDone) return@LaunchedEffect
        var ofTheCover = false
        val pulled =
            withContext(Dispatchers.Default) {
                pullArtColors(context, request) { result ->
                    ofTheCover = !result.isDrawnInstead()
                    true
                }
            }
        // the cover drawn for one that couldn't load gives its colors until that one loads
        if (pulled != null && ofTheCover) artColorsCache[key] = pulled
        load = ArtColorsLoad(pulled, isDone = true)
    }
    return load
}

/** The cover the app draws for one with an address that couldn't load. */
private fun SuccessResult.isDrawnInstead(): Boolean =
    dataSource == DataSource.MEMORY && (request.data as? CoverArt)?.url?.isNotBlank() == true

/**
 * [cover]'s colors from what the device has of it, never the network: its copy in the image cache, or the cover the
 * app draws for a book without one. Null when the device has no copy. They're kept where [rememberArtColors] finds
 * them, so a first frame draws them at once.
 */
internal suspend fun artColorsOnDevice(
    context: Context,
    cover: CoverArt,
    dispatcher: CoroutineDispatcher,
): ArtColors? {
    artColorsCache[cover]?.let { return it }
    val request =
        ImageRequest
            .Builder(context)
            .data(cover)
            .networkCachePolicy(CachePolicy.DISABLED)
            .build()
    // with no copy, the interceptor draws a cover of its own, whose colors aren't this cover's
    val pulled =
        withContext(dispatcher) {
            pullArtColors(context, request) { result -> cover.url.isBlank() || result.dataSource == DataSource.DISK }
        }
    if (pulled != null) artColorsCache[cover] = pulled
    return pulled
}

/** A small decode of [request]'s image, whose colors count only when [accept] takes where it came from. */
private suspend fun pullArtColors(
    context: Context,
    request: ImageRequest,
    accept: (SuccessResult) -> Boolean,
): ArtColors? =
    try {
        val result =
            Coil.imageLoader(context).execute(
                request
                    .newBuilder()
                    .allowHardware(false)
                    .size(SAMPLE_DECODE_PX, SAMPLE_DECODE_PX)
                    // this tiny decode would replace the full cover in the memory cache
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .build(),
            )
        (result as? SuccessResult)
            ?.takeIf(accept)
            ?.let { (it.drawable as? BitmapDrawable)?.bitmap }
            ?.let(::artColorsOf)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "Reading a cover's colors failed")
        null
    }

private fun artColorsOf(bitmap: Bitmap): ArtColors? {
    if (bitmap.isRecycled) return null
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return artColorsOf(pixels)
}

/** Pulls the colors from a cover's ARGB [pixels] the way Android themes from a wallpaper. */
internal fun artColorsOf(pixels: IntArray): ArtColors? {
    val opaque = pixels.filter { (it ushr ALPHA_SHIFT) >= MIN_OPAQUE_ALPHA }.toIntArray()
    val population = QuantizerCelebi.quantize(opaque, MAX_ART_COLORS)
    val dominant = population.maxByOrNull { it.value }?.key ?: return null
    val seed =
        Score
            .score(colorsToPopulation = population, desired = 1, fallbackColorArgb = null, filter = true)
            .firstOrNull()
            ?.takeIf { Hct.fromInt(it).chroma >= MIN_SEED_CHROMA }
    return ArtColors(dominant = Color(dominant), seed = seed?.let(::Color))
}
