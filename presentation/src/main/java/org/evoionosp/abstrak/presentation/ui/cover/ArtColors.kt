package org.evoionosp.abstrak.presentation.ui.cover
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
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SAMPLE_DECODE_PX = 64
private const val MAX_ART_COLORS = 128
private const val ALPHA_SHIFT = 24
private const val MIN_OPAQUE_ALPHA = 128

/** Below this chroma a cover's best color is a tinted gray, so the player turns gray rather than inventing a hue. */
internal const val MIN_SEED_CHROMA = 10.0

private val artColorsCache = ConcurrentHashMap<Any, ArtColors>()

/**
 * The colors MaterialKolor pulls from a cover.
 *
 * @property dominant The color covering most of the cover.
 * @property seed The color a theme for the cover is best built from, scored the way Android scores
 *   wallpapers, or null when the cover is all grays.
 */
internal data class ArtColors(
    val dominant: Color,
    val seed: Color?,
)

/** The colors of [request]'s image, pulled off the main thread once per image and remembered. */
@Composable
internal fun rememberArtColors(request: ImageRequest): ArtColors? = rememberArtColorsLoad(request).colors

/** Pulling a cover's colors: [isDone] once it's over, with [colors] null if the image gave none. */
internal data class ArtColorsLoad(
    val colors: ArtColors?,
    val isDone: Boolean,
)

/** [rememberArtColors], telling apart colors still being pulled from an image that has none. */
@Composable
internal fun rememberArtColorsLoad(request: ImageRequest): ArtColorsLoad {
    val context = LocalContext.current
    val key = request.data
    var load by remember(key) {
        mutableStateOf(
            artColorsCache[key]?.let { ArtColorsLoad(it, isDone = true) } ?: ArtColorsLoad(null, isDone = false),
        )
    }
    LaunchedEffect(key) {
        if (load.isDone) return@LaunchedEffect
        val pulled =
            withContext(Dispatchers.Default) {
                try {
                    val result =
                        Coil.imageLoader(context).execute(
                            request
                                .newBuilder()
                                .allowHardware(false)
                                .size(SAMPLE_DECODE_PX, SAMPLE_DECODE_PX)
                                // a tiny decode, kept apart from the cover's own cache entry: the
                                // colors are cached on their own, and it would replace the full cover
                                .memoryCachePolicy(CachePolicy.DISABLED)
                                .build(),
                        )
                    (result.drawable as? BitmapDrawable)?.bitmap?.let(::artColorsOf)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        if (pulled != null) artColorsCache[key] = pulled
        load = ArtColorsLoad(pulled, isDone = true)
    }
    return load
}

private fun artColorsOf(bitmap: Bitmap): ArtColors? {
    if (bitmap.isRecycled) return null
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return artColorsOf(pixels)
}

/**
 * Pulls the colors from a cover's ARGB [pixels] with MaterialKolor, the way Android themes from a
 * wallpaper: [QuantizerCelebi] reduces the image to its main colors, and [Score] ranks them as
 * theme seeds. Pixels less than half opaque are left out; null when none is left.
 */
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
