package org.evoionosp.abstrak.presentation.player.transport
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onChild
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import org.evoionosp.abstrak.presentation.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeekButtonTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the seconds keep their size at twice the text size, as an icon would`() {
        composeRule.setContent {
            val density = LocalDensity.current
            Row {
                SeekButton(direction = SeekDirection.BACKWARD, seconds = 15, onClick = {})
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    SeekButton(direction = SeekDirection.FORWARD, seconds = 15, onClick = {})
                }
            }
        }
        val atDefault = seconds(R.plurals.now_playing_seek_backward)
        val atTwice = seconds(R.plurals.now_playing_seek_forward)
        assertEquals(atDefault.height.value, atTwice.height.value, 0.5f)
        assertEquals(atDefault.width.value, atTwice.width.value, 0.5f)
    }

    private fun seconds(plural: Int) =
        composeRule
            .onNode(
                hasContentDescription(composeRule.activity.resources.getQuantityString(plural, 15, 15)),
                useUnmergedTree = true,
            ).onChild()
            .getBoundsInRoot()
}
