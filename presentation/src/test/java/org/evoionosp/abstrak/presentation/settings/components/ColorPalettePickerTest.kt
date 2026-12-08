package org.evoionosp.abstrak.presentation.settings.components
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.testing.assertSteadyWhileScrolling
import org.evoionosp.abstrak.presentation.testing.isHorizontallyScrollable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The palette row keeps its height as it scrolls, and shows every palette's whole name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ColorPalettePickerTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the palettes keep their height as they scroll, with their names whole`() = assertPalettes(fontScale = 1f)

    @Test
    fun `the palettes keep their height as they scroll, with their names whole, at twice the font size`() = assertPalettes(fontScale = 2f)

    @Test
    @Config(qualifiers = "w360dp-h891dp-xxhdpi")
    fun `on a narrow phone, the palettes keep their height as they scroll, with their names whole`() = assertPalettes(fontScale = 1f)

    private fun assertPalettes(fontScale: Float) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
            ) {
                Column {
                    ColorPalettePicker(
                        selected = ColorPalette.HYDRANGEA,
                        contrastLevel = ContrastLevel.STANDARD,
                        isDark = false,
                        enabled = true,
                        onPaletteSelect = {},
                        onContrastSelect = {},
                    )
                    Text(BELOW)
                }
            }
        }
        val names = ColorPalette.entries.map { composeRule.activity.getString(it.labelRes) }
        val seen = mutableSetOf<String>()

        fun checkNamesInView() {
            names.filter { it !in seen }.forEach { name ->
                val label = composeRule.onAllNodes(hasText(name), useUnmergedTree = true)
                if (label.fetchSemanticsNodes().isNotEmpty()) {
                    assertFalse("$name is cut short", label[0].layout().isLineEllipsized(0))
                    seen += name
                }
            }
        }
        checkNamesInView()
        composeRule.assertSteadyWhileScrolling(
            row = { composeRule.onNode(isHorizontallyScrollable).also { checkNamesInView() } },
            next = { composeRule.onNodeWithText(BELOW) },
            stepPx = 60f,
        )
        assertEquals(names.toSet(), seen)
    }

    private fun SemanticsNodeInteraction.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.first()
    }

    private companion object {
        const val BELOW = "Below the palettes"
    }
}
