package org.evoionosp.abstrak.presentation.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.testing.assertLabelShowsWhole
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The user agent sheet with the keyboard up, a short window standing for the space the keyboard leaves: the field and
 * Save show whole, the sheet scrolling its title and text away as needed, and its buttons keep their labels whole at
 * large text. In landscape that's a medium phone's 411 dp less its 24 dp status bar and its 261 dp keyboard, as an
 * emulator shows them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UserAgentSheetTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val saved = mutableListOf<String>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun show() {
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                UserAgentSheet(current = USER_AGENT, onSave = { saved += it }, onReset = {}, onDismiss = {})
            }
        }
        composeRule.waitForIdle()
    }

    private fun field() = composeRule.onNode(hasSetTextAction())

    private fun label(id: Int) = composeRule.onNodeWithText(string(id), useUnmergedTree = true)

    private fun assertFieldAndSave() {
        show()
        field().requestFocus()
        composeRule.waitForIdle()
        field().assertShowsWhole("the user agent")
        label(R.string.server_connection_save).assertLabelShowsWhole("Save")
    }

    @Config(qualifiers = "w411dp-h360dp")
    @Test
    fun `the field focused shows Save too, in a short window`() = assertFieldAndSave()

    @Config(qualifiers = "w914dp-h126dp-land")
    @Test
    fun `in a phone's landscape, the field focused shows Save beside it above the keyboard, under the sheet's handle`() {
        assertFieldAndSave()
        composeRule.onNodeWithContentDescription(DRAG_HANDLE, useUnmergedTree = true).assertShowsWhole("the drag handle")
    }

    @Config(qualifiers = "w914dp-h126dp-land", fontScale = 2f)
    @Test
    fun `in a phone's landscape at 200 percent text, the field focused shows Save too`() {
        assertFieldAndSave()
        composeRule.onNodeWithContentDescription(DRAG_HANDLE, useUnmergedTree = true).assertShowsWhole("the drag handle")
    }

    @Config(qualifiers = "w914dp-h411dp-land")
    @Test
    fun `in landscape the field is one line, which scrolls sideways`() {
        show()
        val layout = field().textLayout()
        assertEquals(1, layout.lineCount)
        // the line runs on past the field's width, to scroll to
        assertTrue(layout.size.width > field().fetchSemanticsNode().size.width)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `in portrait the field shows the whole user agent over its lines`() {
        show()
        assertTrue(field().textLayout().lineCount > 1)
    }

    @Config(qualifiers = "w411dp-h891dp", fontScale = 2f)
    @Test
    fun `at 200 percent text the sheet opens whole, so the field focused shows Save too`() = assertFieldAndSave()

    @Config(qualifiers = "w320dp-h2400dp", fontScale = 2f)
    @Test
    fun `at 200 percent text the buttons keep their labels whole, one above the other where they don't fit side by side`() {
        show()
        val save = composeRule.onNode(hasText(string(R.string.server_connection_save))).fetchSemanticsNode().boundsInRoot
        val reset = composeRule.onNode(hasText(string(R.string.server_connection_user_agent_reset))).fetchSemanticsNode().boundsInRoot
        label(R.string.server_connection_save).assertLabelShowsWhole("Save")
        label(R.string.server_connection_user_agent_reset).assertLabelShowsWhole("Reset to default")
        assertTrue("Save above Reset: $save, $reset", save.bottom <= reset.top)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the field's Done saves what's typed`() {
        show()
        field().performTextReplacement("Abstrak/1.0")
        field().performImeAction()
        composeRule.waitForIdle()
        assertEquals(listOf("Abstrak/1.0"), saved)
    }

    private companion object {
        /** Material's own description of a sheet's drag handle. */
        const val DRAG_HANDLE = "Drag handle"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 17; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.6723.106 Mobile " +
                "Safari/537.36"
    }
}
