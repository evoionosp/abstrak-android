package org.evoionosp.abstrak.presentation.ui.image
import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.graphics.scale
import androidx.core.graphics.withTranslation
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.network.HttpException
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.coroutines.cancellation.CancellationException
import org.evoionosp.abstrak.playback.LocalizedNames
import timber.log.Timber

/** A book's cover, by its address, or drawn with its names, null for one the server doesn't have. */
internal data class CoverArt(
    val url: String,
    val title: String?,
    val author: String?,
)

private val COVER_PALETTE =
    listOf(
        Color(0xFF722F37),
        Color(0xFF1C1C1E),
        Color(0xFF2A2763),
        Color(0xFF1F4D2E),
        Color(0xFF1B2A4A),
        Color(0xFF3E2C22),
        Color(0xFF3D2B56),
        Color(0xFF14424C),
        Color(0xFF5C1A1B),
        Color(0xFF4A3B1F),
        Color(0xFF333A1F),
        Color(0xFF2B3440),
        Color(0xFF0F2A43),
        Color(0xFF2E1F16),
        Color(0xFF14181F),
        Color(0xFF5E1224),
        Color(0xFF472B45),
        Color(0xFF5A2E18),
    )
private val COVER_TEXT = Color(0xFFF5ECD7)
private val GILT = Color(0xFFC9A227)
private const val GENERATED_WIDTH = 600
private const val GENERATED_HEIGHT = 600

internal fun bookCoverColor(
    title: String,
    author: String,
): Color {
    val seed = "$title\u001F$author"
    return COVER_PALETTE[(seed.hashCode() and Int.MAX_VALUE) % COVER_PALETTE.size]
}

internal fun generateCoverBitmap(
    title: String,
    author: String,
    width: Int = GENERATED_WIDTH,
    height: Int = GENERATED_HEIGHT,
): Bitmap {
    try {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bookCoverColor(title, author).toArgb())
        val spineWidth = width * SPINE_FRACTION
        val spinePaint =
            Paint().apply {
                color = AndroidColor.BLACK
                alpha = 77
            }
        canvas.drawRect(0f, 0f, spineWidth, height.toFloat(), spinePaint)
        val giltPaint =
            Paint().apply {
                color = GILT.toArgb()
                alpha = 128
            }
        canvas.drawRect(spineWidth + 8f, 0f, spineWidth + 11f, height.toFloat(), giltPaint)
        val textLeft = coverTextLeft(width)
        val textWidth = coverTextWidth(width)
        if (title.isNotEmpty()) {
            val titleLayout = coverTextLayout(title, coverTitlePaint(width), textWidth, maxLines = 6)
            canvas.withTranslation(textLeft, height * 0.09f) {
                titleLayout.draw(this)
            }
        }
        if (author.isNotEmpty()) {
            val authorPaint =
                TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                    textSize = width * 0.068f
                    color = COVER_TEXT.toArgb()
                    alpha = 217
                    letterSpacing = 0.12f
                }
            val authorLayout = coverTextLayout(author, authorPaint, textWidth, maxLines = 2)
            canvas.withTranslation(textLeft, height * 0.92f - authorLayout.height) {
                authorLayout.draw(this)
            }
        }
        return bitmap
    } catch (exception: Exception) {
        Timber.w(exception, "Drawing a generated cover failed")
        return createBitmap(1, 1).apply {
            eraseColor(AndroidColor.BLACK)
        }
    }
}

private const val SPINE_FRACTION = 0.09f
private const val TEXT_MARGIN_FRACTION = 0.05f

private fun coverTextLeft(width: Int): Float = width * (SPINE_FRACTION + TEXT_MARGIN_FRACTION)

/** How wide a drawn cover's text is, [width] being the cover's. */
internal fun coverTextWidth(width: Int): Int =
    (width - coverTextLeft(width) - width * TEXT_MARGIN_FRACTION).toInt().coerceAtLeast(1)

internal fun coverTitlePaint(width: Int): TextPaint =
    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        textSize = width * 0.105f
        color = COVER_TEXT.toArgb()
        letterSpacing = 0.04f
    }

/** A drawn cover's title or author, centered: lines break between words, and a word too long for a line is hyphenated. */
@SuppressLint("WrongConstant") // Layout's break strategies are LineBreaker's, a class from API 29.
internal fun coverTextLayout(
    text: String,
    paint: TextPaint,
    width: Int,
    maxLines: Int,
): StaticLayout =
    StaticLayout.Builder
        .obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setMaxLines(maxLines)
        .setEllipsize(TextUtils.TruncateAt.END)
        .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_FULL)
        .build()

/**
 * Loads a cover from its address, and draws one when there's none or it can't load. One that couldn't load for want of
 * the server goes to [reloads], to load again once the server is in reach.
 */
internal class CoverArtInterceptor(
    private val reloads: CoverReloads,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val model = chain.request.data
        if (model !is CoverArt) {
            return chain.proceed(chain.request)
        }
        if (model.url.isBlank()) {
            return generatedResult(chain, model)
        }
        val networkRequest =
            chain.request
                .newBuilder()
                .data(model.url)
                .build()
        val result =
            try {
                chain.proceed(networkRequest)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                couldNotLoad(chain.request, model, exception)
                return generatedResult(chain, model)
            }
        if (result is ErrorResult) {
            couldNotLoad(chain.request, model, result.throwable)
            return generatedResult(chain, model)
        }
        reloads.onLoaded(model.url)
        return result
    }

    /**
     * No answer from the server is expected offline or with it out of reach, Not Found for a book without a cover, and
     * no copy on the device for a request that keeps to it; anything else is worth a warning.
     */
    private fun couldNotLoad(
        request: ImageRequest,
        model: CoverArt,
        error: Throwable,
    ) {
        val status = (error as? HttpException)?.response?.code
        when {
            error is IOException -> {
                Timber.d(error, "Loading a cover failed: no answer from the server")
                reloads.onFailed(model.url)
            }

            // the HTTP client says 504 itself when it has no copy and mustn't ask the server
            status != null && !request.networkCachePolicy.readEnabled -> {
                Timber.d("The device has no copy of a cover")
            }

            status == HttpURLConnection.HTTP_NOT_FOUND -> {
                Timber.d("The server has no cover for a book")
            }

            status != null -> {
                Timber.w("Loading a cover failed: HTTP %d", status)
            }

            else -> {
                Timber.w(error, "Loading a cover failed")
            }
        }
    }

    private fun generatedResult(
        chain: Interceptor.Chain,
        model: CoverArt,
    ): ImageResult {
        val names = LocalizedNames(chain.request.context)
        val cover = generateCoverBitmap(names.title(model.title), names.author(model.author))
        val blurPx = chain.request.parameters.value<Int>(BLUR_PX)
        val bitmap = if (blurPx == null) cover else cover.shrunkTo(blurPx)
        return SuccessResult(bitmap.toDrawable(chain.request.context.resources), chain.request, DataSource.MEMORY)
    }
}

/**
 * For a request that stretches a few pixels of its cover into a blur: how many, so a cover drawn for it blurs too. Any
 * other request gets a drawn cover whole, whatever its size: the page's colors are read from all of it.
 */
internal const val BLUR_PX = "blur_px"

/** Halved on the way, so all of it counts in the [px] pixels left across. */
private fun Bitmap.shrunkTo(px: Int): Bitmap {
    var shrunk = this
    while (shrunk.width / 2 >= px) shrunk = shrunk.scale(shrunk.width / 2, shrunk.height / 2)
    return shrunk.scale(px, px)
}

fun newCoverArtInterceptor(reloads: CoverReloads = CoverReloads()): Interceptor = CoverArtInterceptor(reloads)
