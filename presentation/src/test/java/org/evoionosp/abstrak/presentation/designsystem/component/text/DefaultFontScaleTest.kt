package org.evoionosp.abstrak.presentation.designsystem.component.text
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DefaultFontScaleTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `text inside keeps the default size at a larger text size, at the same density`() {
        var inside: Density? = null
        var outside: Density? = null
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                outside = LocalDensity.current
                ProvideDefaultFontScale {
                    inside = LocalDensity.current
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(2f, outside!!.fontScale)
        assertEquals(1f, inside!!.fontScale)
        assertEquals(outside!!.density, inside!!.density)
    }
}
