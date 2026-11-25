package org.evoionosp.abstrak.presentation.player
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * One line of text that never fades and never shows a sliced letter at rest. A line that fits stays
 * still. A longer one rests on its start, ellipsized, then scrolls its whole text through once, its
 * start coming back round a gap behind, and rests again; only while it moves does it clip at its
 * edges. With animations turned off on the device it stays ellipsized.
 */
@Composable
internal fun MarqueeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    restMillis: Int = MarqueeTextDefaults.REST_MILLIS,
    velocity: Dp = MarqueeTextDefaults.Velocity,
    gap: Dp = MarqueeTextDefaults.Gap,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    BoxWithConstraints(modifier = modifier) {
        val line =
            remember(text, style, density, layoutDirection) {
                measurer.measure(
                    text,
                    style,
                    maxLines = 1,
                    softWrap = false,
                    density = density,
                    layoutDirection = layoutDirection,
                )
            }
        if (!constraints.hasBoundedWidth || line.size.width <= constraints.maxWidth) {
            Text(text = text, style = style, maxLines = 1)
            return@BoxWithConstraints
        }
        val distance = line.size.width + with(density) { gap.toPx() }
        val offset = remember(text) { Animatable(0f) }
        var isMoving by remember(text) { mutableStateOf(false) }
        LaunchedEffect(text, distance) {
            val animationsOff = coroutineContext[MotionDurationScale]?.scaleFactor == 0f
            if (animationsOff) return@LaunchedEffect
            val millisPerPx = 1_000f / with(density) { velocity.toPx() }
            while (true) {
                delay(restMillis.toLong())
                isMoving = true
                offset.animateTo(distance, tween((distance * millisPerPx).roundToInt(), easing = LinearEasing))
                offset.snapTo(0f)
                isMoving = false
            }
        }
        if (isMoving) {
            Spacer(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(with(density) { line.size.height.toDp() })
                        .semantics { this.text = AnnotatedString(text) }
                        .clipToBounds()
                        .drawBehind {
                            val (first, second) =
                                marqueeCopyStarts(
                                    offset.value,
                                    distance,
                                    line.size.width.toFloat(),
                                    size.width,
                                    layoutDirection,
                                )
                            drawText(line, topLeft = Offset(first, 0f))
                            drawText(line, topLeft = Offset(second, 0f))
                        },
            )
        } else {
            Text(text = text, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Where a scrolling line's two copies start, [offset] of the way through [distance] (the line's
 * width and the gap after it): the first moves off past its start edge, the second follows a gap
 * behind, and reaches the start just as the first is gone.
 */
internal fun marqueeCopyStarts(
    offset: Float,
    distance: Float,
    lineWidth: Float,
    containerWidth: Float,
    layoutDirection: LayoutDirection,
): Pair<Float, Float> =
    if (layoutDirection == LayoutDirection.Ltr) {
        (0f - offset) to (distance - offset)
    } else {
        val first = containerWidth - lineWidth + offset
        first to first - distance
    }

internal object MarqueeTextDefaults {
    /** How long a line that scrolls rests at its start, before each scroll. */
    const val REST_MILLIS = 3_000

    /** How fast it scrolls, as the platform's marquee does. */
    val Velocity = 30.dp

    /** The space between the end of the line and its start coming back round. */
    val Gap = 48.dp
}
