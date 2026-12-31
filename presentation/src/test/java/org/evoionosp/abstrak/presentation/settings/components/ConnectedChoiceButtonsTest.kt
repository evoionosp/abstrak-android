package org.evoionosp.abstrak.presentation.settings.components

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ConnectedChoiceButtonsTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the selected button widens without composing the options each frame`() {
        val selected = mutableIntStateOf(0)
        val choices = listOf(0, 1, 2)
        var reads = 0
        val options =
            object : List<Int> by choices {
                override fun iterator(): Iterator<Int> {
                    reads++
                    return choices.iterator()
                }
            }
        val motion =
            object : MotionScheme by MotionScheme.standard() {
                override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = tween(1_200)
            }
        composeRule.setContent {
            MaterialTheme(motionScheme = motion) {
                ConnectedChoiceButtons(options, selected.intValue, { selected.intValue = it }, Int::toString)
            }
        }
        val second = composeRule.onNode(hasText("1") and hasClickAction())
        val narrow = second.fetchSemanticsNode().size.width
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnIdle {
            selected.intValue = 1
            Snapshot.sendApplyNotifications()
        }
        // Draw the new selection before counting frames of its width animation.
        composeRule.mainClock.advanceTimeByFrame()
        second.assertIsOn()
        composeRule.mainClock.advanceTimeBy(500L)
        val readsAfterSelection = composeRule.runOnIdle { reads }
        composeRule.mainClock.advanceTimeBy(200L)
        assertEquals(readsAfterSelection, composeRule.runOnIdle { reads })
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        val wider = second.fetchSemanticsNode().size.width
        assertTrue("the button widens as it is selected: $narrow to $wider", wider > narrow)
    }
}
