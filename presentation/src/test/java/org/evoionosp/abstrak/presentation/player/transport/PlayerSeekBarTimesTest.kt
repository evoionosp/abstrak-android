package org.evoionosp.abstrak.presentation.player.transport
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class PlayerSeekBarTimesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the times reach a little past the seek bar's ends, into the margins but clear of the edges`() {
        composeRule.setContent {
            Box(Modifier.fillMaxWidth().padding(horizontal = MARGIN.dp)) {
                PlayerSeekBar(positionMs = 3_000L, durationMs = 535_000L, isPlaying = false, onSeekTo = {}, wavy = false)
            }
        }
        val width =
            composeRule
                .onRoot()
                .getBoundsInRoot()
                .width.value
        val elapsed = composeRule.onNodeWithText("0:03").getBoundsInRoot()
        val total = composeRule.onNodeWithText("8:55").getBoundsInRoot()
        assertEquals(MARGIN - TimeLabelOutset.value, elapsed.left.value, 0.5f)
        assertEquals(width - MARGIN + TimeLabelOutset.value, total.right.value, 0.5f)
    }

    private companion object {
        const val MARGIN = 24f
    }
}
