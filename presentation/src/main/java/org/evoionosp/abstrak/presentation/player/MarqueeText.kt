package org.evoionosp.abstrak.presentation.player
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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

/**
 * One line that never fades or shows a sliced letter at rest: a long line rests ellipsized, then
 * scrolls its text through once, clipping only while it moves. Lines sharing a [group] move together.
 */
@Composable
internal fun MarqueeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    group: MarqueeGroup = rememberMarqueeGroup(),
    gap: Dp = MarqueeTextDefaults.Gap,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // this line's place in the group, for as long as it is composed
    val key = remember { Any() }
    DisposableEffect(group, key) { onDispose { group.remove(key) } }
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
        val fits = !constraints.hasBoundedWidth || line.size.width <= constraints.maxWidth
        val distance = if (fits) null else line.size.width + with(density) { gap.toPx() }
        SideEffect { group.update(key, text, distance) }
        if (distance == null) {
            Text(text = text, style = style, maxLines = 1)
            return@BoxWithConstraints
        }
        val isMoving by remember(group, key, text, distance) { derivedStateOf { group.isMoving(key, text, distance) } }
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
                                    group.scrolled.coerceAtMost(distance),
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

/** Where a scrolling line's two copies start, [offset] into [distance] (the line's width plus the gap). */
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
    const val REST_MILLIS = 3_000

    /** As fast as the platform's marquee scrolls. */
    val Velocity = 30.dp

    val Gap = 48.dp
}
