package org.evoionosp.abstrak.presentation.player
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MiniPlayerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val audiobook =
        testAudiobook().copy(title = "Aesop's Fables, Volume 01 (Fables 1-25)", author = "Unknown Author", coverUrl = "")

    @Test
    fun `a line that fits is drawn at full strength from its first letter to its last`() {
        show(chapterTitle = "The Fox")
        val line = capture("The Fox")
        val middle = ink(line, 0.4f, 0.6f)
        assertFullStrength("first letter", ink(line, 0f, EDGE), middle)
        assertFullStrength("last letter", ink(line, 1f - EDGE, 1f), middle)
    }

    @Test
    fun `a line too long to fit rests on its first letter at full strength`() {
        show(chapterTitle = "The Fox")
        val line = capture(subtitle())
        assertFullStrength("first letter", ink(line, 0f, EDGE), ink(line, 0.4f, 0.6f))
    }

    @Test
    fun `a line too long to fit rests ellipsized, so no letter shows sliced`() {
        show(chapterTitle = "The Fox")
        assertTrue(requireNotNull(layoutOf(subtitle())).isLineEllipsized(0))
        assertFalse(requireNotNull(layoutOf("The Fox")).isLineEllipsized(0))
    }

    @Test
    fun `a long line scrolls after its rest, then rests ellipsized again, and a short one never moves`() {
        show(chapterTitle = "The Fox")
        val states = mutableListOf<Boolean>()
        repeat(160) {
            states += layoutOf(subtitle()) != null
            assertTrue(layoutOf("The Fox") != null)
            composeRule.mainClock.advanceTimeBy(250L)
        }
        val phases = states.fold(mutableListOf<Boolean>()) { acc, resting -> acc.apply { if (lastOrNull() != resting) add(resting) } }
        assertEquals(listOf(true, false, true), phases.take(3))
        val firstRestMillis = states.indexOfFirst { !it } * 250L
        assertTrue(
            "rested $firstRestMillis ms",
            firstRestMillis in MarqueeTextDefaults.REST_MILLIS.toLong()..MarqueeTextDefaults.REST_MILLIS + 250L,
        )
    }

    /** Two lines of different lengths used to drift apart, each on its own loop; they now move as one. */
    @Test
    fun `the chapter title and the book line start scrolling together, and the one through first waits for the other`() {
        show(chapterTitle = LONG_CHAPTER)
        val lines = listOf(LONG_CHAPTER, subtitle())
        val moving = mutableListOf<List<Boolean>>()
        // frame by frame, until each line has started twice (or a minute has passed)
        while (moving.size < 3_750 && lines.indices.any { line -> starts(moving.map { it[line] }).size < 2 }) {
            composeRule.mainClock.advanceTimeByFrame()
            moving += lines.map { layoutOf(it) == null }
        }
        val chapterStarts = starts(moving.map { it[0] })
        val bookStarts = starts(moving.map { it[1] })
        assertEquals("the lines start scrolling in the same frames", chapterStarts.take(2), bookStarts.take(2))
        // the first scroll: each line moves once, the shorter one stopping first and resting until both start again
        val (first, second) = chapterStarts.take(2)
        val scroll = moving.subList(first, second)
        val runs = lines.indices.map { line -> runs(scroll.map { it[line] }) }
        runs.forEach { assertEquals("one run of scrolling for each line in a cycle", 1, it.size) }
        assertTrue("the two lines are not the same length", runs[0].single() != runs[1].single())
        // after the longer line is through, both rest together for the whole rest before starting again
        val longest = maxOf(runs[0].single(), runs[1].single())
        val restFrames = second - first - longest
        assertEquals(MarqueeTextDefaults.REST_MILLIS / FRAME_MILLIS, restFrames.toDouble(), 2.0)
    }

    private fun subtitle(): String = composeRule.activity.getString(R.string.now_playing_mini_subtitle, audiobook.title, audiobook.author)

    /** The frames at which [moving] goes from resting to moving. */
    private fun starts(moving: List<Boolean>): List<Int> = moving.indices.filter { moving[it] && (it == 0 || !moving[it - 1]) }

    /** How many frames each stretch of moving lasts. */
    private fun runs(moving: List<Boolean>): List<Int> =
        moving
            .fold(mutableListOf<Int>() to false) { (runs, wasMoving), isMoving ->
                if (isMoving) {
                    if (wasMoving) runs[runs.lastIndex]++ else runs += 1
                }
                runs to isMoving
            }.first

    /** The line's text layout while it rests as plain text; null while it scrolls, drawn by hand. */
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

    private fun show(chapterTitle: String) {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(LocalAccessToken provides "") {
                MaterialTheme(colorScheme = lightColorScheme()) {
                    Surface(color = Color.White) {
                        MiniPlayer(
                            audiobook = audiobook,
                            chapterTitle = chapterTitle,
                            isPlaying = false,
                            isLoading = false,
                            skipBackwardSeconds = 15,
                            skipForwardSeconds = 30,
                            onAction = {},
                        )
                    }
                }
            }
        }
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
    }

    private fun capture(text: String): Bitmap = composeRule.onNodeWithText(text).captureToImage().asAndroidBitmap()

    /** The darkest pixel between two fractions of the width: how strongly any letter there is drawn. */
    private fun ink(
        bitmap: Bitmap,
        fromFraction: Float,
        toFraction: Float,
    ): Float {
        val from = (bitmap.width * fromFraction).toInt()
        val to = (bitmap.width * toFraction).toInt().coerceAtLeast(from + 1)
        var strongest = 0f
        for (x in from until to) {
            for (y in 0 until bitmap.height) {
                val pixel = bitmap.getPixel(x, y)
                val luminance =
                    (
                        0.2126f * android.graphics.Color.red(pixel) +
                            0.7152f * android.graphics.Color.green(pixel) +
                            0.0722f * android.graphics.Color.blue(pixel)
                    ) / 255f
                strongest = maxOf(strongest, 1f - luminance)
            }
        }
        return strongest
    }

    private fun assertFullStrength(
        what: String,
        edge: Float,
        middle: Float,
    ) {
        assertTrue("$what drawn at $edge, the middle of the line at $middle", edge >= middle * 0.85f)
    }

    private companion object {
        /** A sliver at each end of the line; a fade over its first and last 8% left this under half strength. */
        const val EDGE = 0.04f

        /** A chapter title too long for the mini player, and not as long as the book line under it. */
        const val LONG_CHAPTER = "The Wolf and the Shepherd's Boy"

        /** The test clock's frame. */
        const val FRAME_MILLIS = 16.0
    }
}
