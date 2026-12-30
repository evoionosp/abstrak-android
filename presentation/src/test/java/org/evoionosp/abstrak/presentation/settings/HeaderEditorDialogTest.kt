package org.evoionosp.abstrak.presentation.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.testing.assertLabelShowsWhole
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The custom header dialog with the keyboard up, a short window standing for the space the keyboard leaves: the Value
 * field and the buttons show whole, the dialog scrolling the rest away as needed; Next goes from the name to the value,
 * and the value's Done saves.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HeaderEditorDialogTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val saved = mutableListOf<ServerRequestHeader>()
    private var dismissed = 0

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun show(initial: ServerRequestHeader? = null) {
        composeRule.setContent {
            HeaderEditorDialog(initial = initial, headers = emptyList(), onDismiss = { dismissed++ }, onSave = { saved += it })
        }
        composeRule.waitForIdle()
    }

    private var statusBarPx = 0
    private var keyboardPx = 0

    /** The keyboard comes up [height] tall, in steps as it slides in, under a status bar, over the dialog's window. */
    private fun showKeyboard(height: Dp) {
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        statusBarPx = with(composeRule.density) { STATUS_BAR.roundToPx() }
        val full = with(composeRule.density) { height.roundToPx() }
        listOf(full / 4, full / 2, full * 3 / 4, full).forEach { step ->
            keyboardPx = step
            val insets =
                WindowInsetsCompat
                    .Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBarPx, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, step))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build()
            composeRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
            composeRule.waitForIdle()
        }
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    /** Where the keyboard starts, in the dialog's window. */
    private fun keyboardTop(): Float =
        composeRule
            .onNode(isDialog())
            .fetchSemanticsNode()
            .layoutInfo.coordinates
            .findRootCoordinates()
            .size.height - keyboardPx.toFloat()

    private fun assertAboveKeyboard(
        what: String,
        node: SemanticsNodeInteraction,
    ) {
        val bounds = node.bounds()
        assertTrue(
            "$what shows whole between the status bar and the keyboard, $statusBarPx to ${keyboardTop()}: $bounds",
            bounds.top >= statusBarPx - EPSILON && bounds.bottom <= keyboardTop() + EPSILON,
        )
    }

    private fun button(label: Int) = composeRule.onNode(hasClickAction() and hasText(string(label)))

    private fun assertButtonsAboveKeyboard() {
        assertAboveKeyboard("Save", button(R.string.server_connection_save))
        assertAboveKeyboard("Cancel", button(R.string.cancel))
    }

    private fun focus(label: Int) {
        field(label).requestFocus()
        composeRule.waitForIdle()
    }

    private fun field(label: Int) = composeRule.onNode(hasSetTextAction() and hasText(string(label)))

    private fun label(id: Int) = composeRule.onNodeWithText(string(id), useUnmergedTree = true)

    private fun assertValueAndButtons() {
        show()
        field(R.string.server_connection_header_name).performTextInput(NAME)
        field(R.string.server_connection_header_value).performTextInput(VALUE)
        field(R.string.server_connection_header_value).requestFocus()
        composeRule.waitForIdle()
        val value = field(R.string.server_connection_header_value)
        value.assertShowsWhole("the value")
        label(R.string.server_connection_save).assertLabelShowsWhole("Save")
        label(R.string.cancel).assertLabelShowsWhole("Cancel")
        val save = composeRule.onNode(hasClickAction() and hasText(string(R.string.server_connection_save)))
        assertTrue(
            "Save below the value",
            value.fetchSemanticsNode().boundsInRoot.bottom <= save.fetchSemanticsNode().boundsInRoot.top,
        )
    }

    @Config(qualifiers = "w411dp-h300dp")
    @Test
    fun `the value focused shows Save and Cancel too, in a short window`() = assertValueAndButtons()

    @Config(qualifiers = "w800dp-h300dp-land")
    @Test
    fun `the value focused shows Save and Cancel too, in a short window in landscape`() = assertValueAndButtons()

    @Config(qualifiers = "w411dp-h360dp", fontScale = 2f)
    @Test
    fun `the value focused shows Save and Cancel too, labels whole, at 200 percent text`() = assertValueAndButtons()

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the name's Next goes to the value, whose Done saves the header`() {
        show()
        field(R.string.server_connection_header_name).assert(hasImeAction(ImeAction.Next)).performTextInput(NAME)
        field(R.string.server_connection_header_name).performImeAction()
        composeRule.waitForIdle()
        field(R.string.server_connection_header_value).assertIsFocused().assert(hasImeAction(ImeAction.Done))
        field(R.string.server_connection_header_value).performTextInput(VALUE)
        field(R.string.server_connection_header_value).performImeAction()
        composeRule.waitForIdle()
        assertEquals(listOf(NAME to VALUE), saved.map { it.name to it.value })
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the value's Done saves nothing while the header is incomplete`() {
        show()
        field(R.string.server_connection_header_value).performTextInput(VALUE)
        field(R.string.server_connection_header_value).performImeAction()
        composeRule.waitForIdle()
        assertEquals(emptyList<ServerRequestHeader>(), saved)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `a tap beside the dialog closes it, and a tap on it doesn't`() {
        show()
        composeRule.onNode(hasText(string(R.string.server_connection_add_header))).performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(0, dismissed)
        composeRule.onNode(isDialog()).performTouchInput { click(Offset(8f, 8f)) }
        composeRule.waitForIdle()
        assertEquals(1, dismissed)
    }

    // a medium phone in landscape: 411 dp, less its 24 dp status bar and its 261 dp keyboard, leaves 126 dp
    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `in landscape, the name focused as the dialog opens shows Save and Cancel above the keyboard as it comes up`() {
        show()
        focus(R.string.server_connection_header_name)
        showKeyboard(LANDSCAPE_KEYBOARD)
        assertAboveKeyboard("the name", field(R.string.server_connection_header_name))
        assertButtonsAboveKeyboard()
    }

    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `in landscape, the name's Next to the value keeps Save and Cancel above the keyboard`() {
        show()
        focus(R.string.server_connection_header_name)
        showKeyboard(LANDSCAPE_KEYBOARD)
        field(R.string.server_connection_header_name).performTextInput(NAME)
        field(R.string.server_connection_header_name).performImeAction()
        composeRule.waitForIdle()
        field(R.string.server_connection_header_value).assertIsFocused()
        assertAboveKeyboard("the value", field(R.string.server_connection_header_value))
        assertButtonsAboveKeyboard()
    }

    @Config(qualifiers = "w891dp-h411dp-land")
    @Test
    fun `in landscape, the value focused with the keyboard up shows Save and Cancel above it`() {
        show()
        showKeyboard(LANDSCAPE_KEYBOARD)
        focus(R.string.server_connection_header_value)
        assertAboveKeyboard("the value", field(R.string.server_connection_header_value))
        assertButtonsAboveKeyboard()
    }

    @Config(qualifiers = "w891dp-h411dp-land", fontScale = 2f)
    @Test
    fun `in landscape at 200 percent text, with no room for both, the field shows whole at the top and the buttons right under it`() {
        show()
        focus(R.string.server_connection_header_name)
        showKeyboard(LANDSCAPE_KEYBOARD)
        val name = field(R.string.server_connection_header_name).bounds()
        val save = button(R.string.server_connection_save).bounds()
        assertTrue("too little room for both: $name, $save", save.bottom - name.top > keyboardTop() - statusBarPx)
        assertAboveKeyboard("the name", field(R.string.server_connection_header_name))
        assertEquals("the name at the top", statusBarPx.toFloat(), name.top, EPSILON)
        assertTrue(
            "Save starts above the keyboard, right under the name: $name, $save",
            save.top < keyboardTop() && save.top - name.bottom < 24f * composeRule.density.density,
        )
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `no error shows as the dialog opens, nor while a field is only focused`() {
        show()
        focus(R.string.server_connection_header_name)
        focus(R.string.server_connection_header_value)
        assertNoError(R.string.server_connection_header_name_required)
        assertNoError(R.string.server_connection_header_value_required)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `a header opened to edit shows its fields filled and no error`() {
        show(initial = ServerRequestHeader(NAME, VALUE))
        field(R.string.server_connection_header_name).assert(hasText(NAME))
        field(R.string.server_connection_header_value).assert(hasText(VALUE))
        assertNoError(R.string.server_connection_header_name_required)
        assertNoError(R.string.server_connection_header_value_required)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `a field typed in and cleared shows its error, and only that one`() {
        show()
        field(R.string.server_connection_header_name).performTextInput(NAME)
        assertNoError(R.string.server_connection_header_name_required)
        field(R.string.server_connection_header_name).performTextClearance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(string(R.string.server_connection_header_name_required)).assertExists()
        assertNoError(R.string.server_connection_header_value_required)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `a field cleared while editing a header shows its error`() {
        show(initial = ServerRequestHeader(NAME, VALUE))
        field(R.string.server_connection_header_value).performTextClearance()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(string(R.string.server_connection_header_value_required)).assertExists()
        assertNoError(R.string.server_connection_header_name_required)
    }

    @Config(qualifiers = "w411dp-h891dp")
    @Test
    fun `the value's Done with the header incomplete saves nothing and shows the errors`() {
        show()
        focus(R.string.server_connection_header_value)
        assertNoError(R.string.server_connection_header_name_required)
        field(R.string.server_connection_header_value).performImeAction()
        composeRule.waitForIdle()
        assertEquals(emptyList<ServerRequestHeader>(), saved)
        composeRule.onNodeWithText(string(R.string.server_connection_header_name_required)).assertExists()
        composeRule.onNodeWithText(string(R.string.server_connection_header_value_required)).assertExists()
    }

    private fun assertNoError(id: Int) {
        assertFalse(
            "\"${string(id)}\" shows",
            composeRule.onAllNodes(hasText(string(id)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
        )
    }

    private companion object {
        const val NAME = "X-Proxy-Key"
        const val VALUE = "abc123"
        const val EPSILON = 0.5f
        val STATUS_BAR = 24.dp
        val LANDSCAPE_KEYBOARD = 261.dp
    }
}
