package org.evoionosp.abstrak.presentation.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Two lines in one group, frame by frame. At this density a pixel is a dp, and the group scrolls
 * fast and rests briefly so a test runs a few cycles in little time. Real text measuring, for which
 * lines fit.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class MarqueeGroupTest {
    /** The device's animator duration scale, as the composition's effects see it. */
    private val motion =
        object : MotionDurationScale {
            override var scaleFactor = 1f
        }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>(motion)

    private var first by mutableStateOf(LONG)
    private var second by mutableStateOf(SHORT)
    private var showFirst by mutableStateOf(true)
    private var width by mutableStateOf(WIDTH.dp)
    private var color by mutableStateOf(Color.Black)
    private val widths = mutableMapOf<String, Int>()

    /** The lines as the group shows them; with [grouped] off, each line on its own, at the defaults. */
    private fun show(grouped: Boolean = true) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val measurer = rememberTextMeasurer()
            listOf(LONG, SHORT, LONGER, FITS).forEach {
                widths[it] = measurer.measure(it, STYLE, maxLines = 1, softWrap = false).size.width
            }
            val group = rememberMarqueeGroup(restMillis = REST_MILLIS, velocity = VELOCITY.dp)
            Column(modifier = Modifier.width(width)) {
                val style = STYLE.copy(color = color)
                if (grouped) {
                    if (showFirst) MarqueeText(text = first, style = style, group = group)
                    MarqueeText(text = second, style = style, group = group)
                } else {
                    MarqueeText(text = first, style = style)
                }
            }
        }
    }

    /**
     * Frame by frame for [frames] frames: whether each of [texts] is moving, drawn by hand rather than
     * as text. After a change, the first frame is the one that composes it: a line not composed again
     * in it is still the moving node there, though drawn at its start, so [afterChange] leaves it out.
     */
    private fun afterChange(
        frames: Int,
        vararg texts: String,
    ) = record(frames + 1, *texts).drop(1)

    /** Frame by frame for [frames] frames: whether each of [texts] is moving, drawn by hand rather than as text. */
    private fun record(
        frames: Int,
        vararg texts: String,
    ): List<List<Boolean>> =
        List(frames) {
            composeRule.mainClock.advanceTimeByFrame()
            texts.map { layoutOf(it) == null }
        }

    private fun layoutOf(text: String): TextLayoutResult? {
        val action =
            composeRule
                .onNodeWithText(text)
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.GetTextLayoutResult) ?: return null
        val results = mutableListOf<TextLayoutResult>()
        action.action?.invoke(results)
        return results.firstOrNull()
    }

    /** How many frames [text] takes to scroll through once at [velocity]: its width and the gap. */
    private fun scrollFrames(
        text: String,
        velocity: Int = VELOCITY,
    ): Double = (widths.getValue(text) + MarqueeTextDefaults.Gap.value) / velocity * 1_000 / FRAME_MILLIS

    private fun List<List<Boolean>>.line(index: Int) = map { it[index] }

    @Test
    fun `lines of different lengths rest, then start scrolling in the same frame`() {
        show()
        val frames = record(120, LONG, SHORT)
        val starts = frames.line(0).starts()
        assertEquals(starts.first(), frames.line(1).starts().first())
        assertEquals(REST_FRAMES, starts.first().toDouble(), 2.0)
    }

    @Test
    fun `at one speed, the shorter line is through first and rests on its start while the longer still moves`() {
        show()
        val frames = record(240, LONG, SHORT)
        val (long, short) = listOf(frames.line(0).runs().first(), frames.line(1).runs().first())
        assertEquals(scrollFrames(LONG), long.length.toDouble(), 2.0)
        assertEquals(scrollFrames(SHORT), short.length.toDouble(), 2.0)
        // through, the shorter line rests, ellipsized, until the longer is through too
        val waiting = (short.end until long.end).toList()
        assertTrue(waiting.size > 10)
        assertTrue(waiting.none { frames[it][1] })
        assertTrue(waiting.all { frames[it][0] })
    }

    @Test
    fun `neither starts again until the longer is through and the rest has passed, then both start together`() {
        show()
        val frames = record(420, LONG, SHORT)
        val longStarts = frames.line(0).starts()
        val shortStarts = frames.line(1).starts()
        assertEquals(longStarts.take(3), shortStarts.take(3))
        frames.line(0).runs().take(2).zip(longStarts.drop(1)).forEach { (scroll, nextStart) ->
            assertEquals(REST_FRAMES, (nextStart - scroll.end).toDouble(), 2.0)
        }
        // each line scrolls once a cycle
        assertEquals(frames.line(0).runs().size, frames.line(1).runs().size)
    }

    @Test
    fun `a text changed mid-scroll takes both lines back to their starts and the rest, then they start together`() {
        show()
        val before = record(REST_FRAMES.toInt() + 30, LONG, SHORT)
        assertTrue(before.last().all { it })
        second = LONGER
        val after = afterChange(260, LONG, LONGER)
        // both rest, for the whole rest, then start together
        val longStarts = after.line(0).starts()
        assertEquals(longStarts.first(), after.line(1).starts().first())
        assertTrue(after.subList(0, longStarts.first()).none { frame -> frame.any { it } })
        assertEquals(REST_FRAMES, longStarts.first().toDouble(), 2.0)
        assertEquals(
            scrollFrames(LONGER),
            after
                .line(1)
                .runs()
                .first()
                .length
                .toDouble(),
            2.0,
        )
    }

    @Test
    fun `a line that fits never moves, and the other scrolls as it would alone`() {
        second = FITS
        show()
        val frames = record(260, LONG, FITS)
        assertTrue(frames.none { it[1] })
        assertFalse(requireNotNull(layoutOf(FITS)).isLineEllipsized(0))
        val starts = frames.line(0).starts()
        val scroll = frames.line(0).runs().first()
        assertEquals(REST_FRAMES, starts.first().toDouble(), 2.0)
        assertEquals(scrollFrames(LONG), scroll.length.toDouble(), 2.0)
        assertEquals(REST_FRAMES, (starts[1] - scroll.end).toDouble(), 2.0)
    }

    @Test
    fun `a line that comes to fit mid-scroll stops, and one that stops fitting joins the next scroll`() {
        show()
        record(REST_FRAMES.toInt() + 20, LONG, SHORT)
        // wide enough for the short line, not the long one
        width = (widths.getValue(SHORT) + 20).dp
        val widened = afterChange(200, LONG, SHORT)
        assertTrue(widened.none { it[1] })
        assertFalse(requireNotNull(layoutOf(SHORT)).isLineEllipsized(0))
        // the long line went back to its start and the rest, and scrolls on its own
        val starts = widened.line(0).starts()
        assertEquals(REST_FRAMES, starts.first().toDouble(), 2.0)
        assertEquals(
            scrollFrames(LONG),
            widened
                .line(0)
                .runs()
                .first()
                .length
                .toDouble(),
            2.0,
        )
        width = WIDTH.dp
        val narrowed = afterChange(160, LONG, SHORT)
        assertEquals(narrowed.line(0).starts().first(), narrowed.line(1).starts().first())
        assertEquals(
            REST_FRAMES,
            narrowed
                .line(0)
                .starts()
                .first()
                .toDouble(),
            2.0,
        )
    }

    @Test
    fun `a line that leaves mid-scroll isn't waited for`() {
        show()
        record(REST_FRAMES.toInt() + 20, LONG, SHORT)
        showFirst = false
        val frames = afterChange(220, SHORT)
        // back to its start and the rest, then scrolling on its own, not after the long line's time
        val starts = frames.line(0).starts()
        assertEquals(REST_FRAMES, starts.first().toDouble(), 2.0)
        assertEquals(
            REST_FRAMES,
            (
                starts[1] -
                    frames
                        .line(0)
                        .runs()
                        .first()
                        .end
            ).toDouble(),
            2.0,
        )
    }

    /** The mini player's colors follow the cover's, and animate: each step recomposes its lines. */
    @Test
    fun `recomposing the lines mid-scroll, as a color change does, doesn't restart them`() {
        show()
        val before = record(REST_FRAMES.toInt() + 20, LONG, SHORT)
        val started = before.line(0).starts().first()
        val frames =
            before +
                List(60) {
                    color = if (it % 2 == 0) Color.DarkGray else Color.Black
                    composeRule.mainClock.advanceTimeByFrame()
                    listOf(layoutOf(LONG) == null, layoutOf(SHORT) == null)
                } + record(120, LONG, SHORT)
        assertEquals(listOf(started), frames.line(0).starts().take(1))
        assertEquals(
            scrollFrames(LONG),
            frames
                .line(0)
                .runs()
                .first()
                .length
                .toDouble(),
            2.0,
        )
        assertEquals(
            scrollFrames(SHORT),
            frames
                .line(1)
                .runs()
                .first()
                .length
                .toDouble(),
            2.0,
        )
    }

    @Test
    fun `with animations off, every line stays at its start`() {
        motion.scaleFactor = 0f
        show()
        val frames = record(400, LONG, SHORT)
        assertTrue(frames.none { frame -> frame.any { it } })
        assertTrue(requireNotNull(layoutOf(LONG)).isLineEllipsized(0))
        assertTrue(requireNotNull(layoutOf(SHORT)).isLineEllipsized(0))
    }

    @Test
    fun `a line in no group rests and scrolls on its own, at the defaults`() {
        show(grouped = false)
        val frames = record(1_600, LONG)
        val starts = frames.line(0).starts()
        val scroll = frames.line(0).runs().first()
        assertEquals(MarqueeTextDefaults.REST_MILLIS / FRAME_MILLIS, starts.first().toDouble(), 2.0)
        assertEquals(scrollFrames(LONG, MarqueeTextDefaults.Velocity.value.toInt()), scroll.length.toDouble(), 2.0)
    }

    private companion object {
        const val WIDTH = 160
        const val REST_MILLIS = 1_000
        const val VELOCITY = 300

        /** The test clock's frame. */
        const val FRAME_MILLIS = 16.0
        const val REST_FRAMES = REST_MILLIS / FRAME_MILLIS

        val STYLE = TextStyle(fontSize = 14.sp)
        const val LONG = "The Wolf and the Lamb, and the Shepherd's Boy who cried wolf twice"
        const val SHORT = "The Cock and the Jewel, a fable"
        const val LONGER = "The Farmer and the Stork, and the Ass and the Lap Dog, and the Lion and the Mouse"
        const val FITS = "The Fox"
    }
}

/** A stretch of frames a line moves in: [start] up to, not including, [end]. */
private data class Run(
    val start: Int,
    val end: Int,
) {
    val length get() = end - start
}

/** The frames at which a line goes from resting to moving. */
private fun List<Boolean>.starts(): List<Int> = indices.filter { this[it] && (it == 0 || !this[it - 1]) }

/** Each stretch of frames a line moves in. */
private fun List<Boolean>.runs(): List<Run> = starts().map { start -> Run(start, (start until size).firstOrNull { !this[it] } ?: size) }
