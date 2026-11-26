package org.evoionosp.abstrak.presentation.ui.book

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Cover sizes Book Details and Now Playing share, so a book's cover looks the same on both. */
object BookCoverDefaults {
    private const val RESTING_WIDTH_FRACTION = 0.68f
    private const val RESTING_HEIGHT_FRACTION = 0.42f
    private val RestingMaxSize = 320.dp

    /**
     * The cover at rest: on Book Details, and in Now Playing while the book is paused (it grows
     * while the book plays). Most of a phone's width, held down by the window's height in
     * landscape and capped on big screens.
     */
    fun restingSize(
        windowWidth: Dp,
        windowHeight: Dp,
    ): Dp = minOf(windowWidth * RESTING_WIDTH_FRACTION, windowHeight * RESTING_HEIGHT_FRACTION, RestingMaxSize)

    @Composable
    fun restingSize(): Dp {
        val window = LocalWindowInfo.current.containerSize
        return with(LocalDensity.current) { restingSize(window.width.toDp(), window.height.toDp()) }
    }
}

/**
 * How far a cover laid out at [coverPx] scales down to show at [restingPx] while paused. A cover
 * already no bigger than that stays as it is.
 */
internal fun pausedCoverScale(
    restingPx: Float,
    coverPx: Int,
): Float = if (coverPx <= 0) 1f else (restingPx / coverPx).coerceIn(0f, 1f)
