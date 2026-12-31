package org.evoionosp.abstrak.presentation.designsystem.component.icon

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayingEqualizerIconTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `the bars move without anything being laid out again`() {
        var layouts = 0
        val countingLayouts =
            Modifier.layout { measurable, constraints ->
                layouts++
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { PlayingEqualizerIcon(isAnimating = true, modifier = countingLayouts) }
        composeRule.mainClock.advanceTimeByFrame()
        val atRest = layouts
        assertTrue(atRest > 0)
        repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(atRest, layouts)
    }
}
