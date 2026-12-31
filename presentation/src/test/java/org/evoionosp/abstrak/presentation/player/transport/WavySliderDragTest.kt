package org.evoionosp.abstrak.presentation.player.transport

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dragging the player's wavy seek bar, over a book part of 100 s. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WavySliderDragTest {
    @get:Rule
    val composeRule = createComposeRule()
    private val seeks = mutableListOf<Long>()

    @Test
    fun `a drag shows where it is, and seeks once, where it's let go`() {
        show()
        slider {
            down(at(0.2f))
            moveTo(at(0.5f))
        }
        composeRule.onNodeWithText("0:50").assertExists()
        assertEquals(emptyList<Long>(), seeks)
        slider {
            moveTo(at(0.8f))
            up()
        }
        assertSeeks(80_000L)
        composeRule.onNodeWithText("1:20").assertExists()
    }

    @Test
    fun `a tap seeks to where it is`() {
        show()
        slider {
            down(at(0.3f))
            up()
        }
        assertSeeks(30_000L)
    }

    @Test
    fun `a drag past an end stops there`() {
        show()
        slider {
            down(at(0.5f))
            moveTo(at(1.4f))
            up()
        }
        assertSeeks(100_000L)
    }

    @Test
    fun `a drag cut short seeks to where it got to`() {
        show()
        slider {
            down(at(0.2f))
            moveTo(at(0.6f))
            cancel()
        }
        assertSeeks(60_000L)
    }

    @Test
    fun `the finger that began the drag ends it, whatever another one does`() {
        show()
        slider {
            down(0, at(0.2f))
            down(1, at(0.9f))
            moveTo(0, at(0.4f))
            up(0)
        }
        assertSeeks(40_000L)
        slider { up(1) }
        assertSeeks(40_000L)
    }

    private fun show() {
        composeRule.setContent {
            MaterialTheme { PlayerSeekBar(positionMs = 0L, durationMs = 100_000L, isPlaying = false, onSeekTo = { seeks += it }) }
        }
    }

    private fun slider(gesture: TouchInjectionScope.() -> Unit) {
        composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).performTouchInput(gesture)
        composeRule.waitForIdle()
    }

    private fun TouchInjectionScope.at(fraction: Float) = Offset(width * fraction, height / 2f)

    private fun assertSeeks(toMillis: Long) {
        assertTrue("Seeks to $seeks, not once to $toMillis", seeks.size == 1 && abs(seeks.single() - toMillis) <= 400L)
    }
}
