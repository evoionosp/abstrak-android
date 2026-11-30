package org.evoionosp.abstrak.presentation.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Lines of [MarqueeText] that rest together and start scrolling together; a line through first waits
 * on its start for the others. Any change to a line takes them all back to the rest.
 */
@Stable
internal class MarqueeGroup(
    private val restMillis: Int,
) {
    private data class Line(
        val text: String,
        val distance: Float?,
    )

    // each line by the key it joined with: its text, and how far it scrolls (null when it fits)
    private val lines = mutableStateMapOf<Any, Line>()
    private var generation by mutableIntStateOf(0)
    private var isScrolling by mutableStateOf(false)

    /** How far the scrolling lines have moved in this scroll, in pixels: the same for each, as they move together. */
    var scrolled by mutableFloatStateOf(0f)
        private set

    fun isMoving(
        line: Any,
        text: String,
        distance: Float,
    ): Boolean = isScrolling && scrolled < distance && lines[line] == Line(text, distance)

    /** [distance] is in pixels, null when the line fits; only a change sends every line back to its start. */
    fun update(
        line: Any,
        text: String,
        distance: Float?,
    ) {
        val updated = Line(text, distance)
        if (lines[line] == updated) return
        lines[line] = updated
        restart()
    }

    /** [line] left: the rest go back to their starts and the rest, no longer waiting for it. */
    fun remove(line: Any) {
        if (lines.remove(line) != null) restart()
    }

    private fun restart() {
        isScrolling = false
        scrolled = 0f
        generation++
    }

    /** Runs the lines' rests and scrolls, at [pixelsPerSecond], until cancelled; each change starts over. */
    suspend fun run(pixelsPerSecond: Float) {
        snapshotFlow { generation }.collectLatest { cycle(it, pixelsPerSecond) }
    }

    private suspend fun cycle(
        cycleGeneration: Int,
        pixelsPerSecond: Float,
    ) {
        val longest = lines.values.mapNotNull { it.distance }.maxOrNull() ?: return
        // with animations turned off on the device, every line stays at its start
        if (coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return
        val millis = (longest * 1_000f / pixelsPerSecond).roundToInt()
        while (true) {
            delay(restMillis.toLong())
            // a change while this cycle was ending belongs to the next one
            if (generation != cycleGeneration) return
            isScrolling = true
            animate(0f, longest, animationSpec = tween(millis, easing = LinearEasing)) { value, _ ->
                if (generation == cycleGeneration) scrolled = value
            }
            if (generation != cycleGeneration) return
            isScrolling = false
            scrolled = 0f
        }
    }
}

@Composable
internal fun rememberMarqueeGroup(
    restMillis: Int = MarqueeTextDefaults.REST_MILLIS,
    velocity: Dp = MarqueeTextDefaults.Velocity,
): MarqueeGroup {
    val group = remember(restMillis) { MarqueeGroup(restMillis) }
    val pixelsPerSecond = with(LocalDensity.current) { velocity.toPx() }
    LaunchedEffect(group, pixelsPerSecond) { group.run(pixelsPerSecond) }
    return group
}
