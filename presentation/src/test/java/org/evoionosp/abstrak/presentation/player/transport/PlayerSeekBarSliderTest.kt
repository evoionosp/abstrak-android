package org.evoionosp.abstrak.presentation.player.transport
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PlayerSeekBarSliderTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var seekedTo = -1L

    @Test
    fun `the standard slider shows the position and seeks where it is moved to`() {
        show(wavy = false)
        slider().assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.1f, 0f..1f)))
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        assertEquals(150_000L, seekedTo)
        composeRule.waitForIdle()
        slider().assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)))
    }

    @Test
    fun `the standard slider is Material's, with its tall handle, and the wavy one stays thin`() {
        show(wavy = false)
        val standard = slider().getUnclippedBoundsInRoot()
        assertTrue("standard slider ${standard.bottom - standard.top}", standard.bottom - standard.top >= 44.dp)
        show(wavy = true)
        val wavy = slider().getUnclippedBoundsInRoot()
        assertTrue("wavy slider ${wavy.bottom - wavy.top}", wavy.bottom - wavy.top < 44.dp)
    }

    @Test
    fun `the wavy slider still seeks where it is moved to`() {
        show(wavy = true)
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(0.25f) }
        assertEquals(75_000L, seekedTo)
    }

    @Test
    fun `a seek the player ignores lets go after a while, with no tick needed`() {
        show(wavy = false)
        slider().performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        composeRule.waitForIdle()
        slider().assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.5f, 0f..1f)))
        // the position never moves (the seek was ignored): back to where playback is once the latch times out
        composeRule.mainClock.advanceTimeBy(SEEK_LATCH_TIMEOUT_MS + 500)
        composeRule.waitForIdle()
        slider().assert(SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.1f, 0f..1f)))
    }

    @Test
    fun `the slider says where playback is in the book, not a percentage`() {
        show(wavy = false)
        slider().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0:30 of 5:00"))
    }

    private var wavySlider by mutableStateOf(true)
    private var contentSet = false

    /** Shows the seek bar the first time, and switches its style after that. */
    private fun show(wavy: Boolean) {
        wavySlider = wavy
        if (!contentSet) {
            contentSet = true
            composeRule.setContent {
                MaterialTheme {
                    PlayerSeekBar(
                        positionMs = 30_000L,
                        durationMs = 300_000L,
                        isPlaying = true,
                        onSeekTo = { seekedTo = it },
                        wavy = wavySlider,
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun slider() = composeRule.onNodeWithContentDescription(composeRule.activity.getString(R.string.now_playing_position))
}
