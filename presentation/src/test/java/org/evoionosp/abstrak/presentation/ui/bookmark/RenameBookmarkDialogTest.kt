package org.evoionosp.abstrak.presentation.ui.bookmark

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.ImeAction
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.testing.assertLabelShowsWhole
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RenameBookmarkDialogTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val confirmed = mutableListOf<String>()
    private var dismissed = 0

    private fun show() {
        composeRule.setContent {
            RenameBookmarkDialog(
                bookmark = Bookmark("book", 42.0, "Chapter 1 · 0:42", 1L),
                onConfirm = { confirmed += it },
                onDismiss = { dismissed++ },
            )
        }
        composeRule.waitForIdle()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    @Test
    fun `the field starts with the current title, and Save sends the new one`() {
        show()
        val field = composeRule.onNode(hasSetTextAction())
        field.assertTextEquals(string(R.string.bookmark_title_label), "Chapter 1 · 0:42")
        field.performTextClearance()
        field.performTextInput("The duel")
        composeRule.onNodeWithText(string(R.string.bookmark_save)).performClick()
        assertEquals(listOf("The duel"), confirmed)
    }

    @Test
    fun `a blank title can't be saved, and Cancel closes the dialog`() {
        show()
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNodeWithText(string(R.string.bookmark_save)).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.cancel)).assertIsEnabled().performClick()
        assertEquals(1, dismissed)
        assertEquals(emptyList<String>(), confirmed)
    }

    @Test
    fun `the title's Done saves it, and does nothing while it's blank`() {
        show()
        val field = composeRule.onNode(hasSetTextAction()).assert(hasImeAction(ImeAction.Done))
        field.performTextClearance()
        field.performImeAction()
        assertEquals(emptyList<String>(), confirmed)
        field.performTextInput("The duel")
        field.performImeAction()
        assertEquals(listOf("The duel"), confirmed)
    }

    @Config(qualifiers = "w411dp-h200dp")
    @Test
    fun `as the dialog opens, its focused field and Save show whole, in a short window`() = assertFieldAndSave()

    @Config(qualifiers = "w800dp-h200dp-land")
    @Test
    fun `as the dialog opens, its focused field and Save show whole, in a short window in landscape`() = assertFieldAndSave()

    /** A short window stands for the space the keyboard leaves. */
    private fun assertFieldAndSave() {
        show()
        val field = composeRule.onNode(hasSetTextAction()).assertIsFocused()
        field.assertShowsWhole("the title")
        composeRule.onNodeWithText(string(R.string.bookmark_save), useUnmergedTree = true).assertLabelShowsWhole("Save")
        val save = composeRule.onNode(hasClickAction() and hasText(string(R.string.bookmark_save))).fetchSemanticsNode()
        assertTrue("Save below the title", field.fetchSemanticsNode().boundsInRoot.bottom <= save.boundsInRoot.top)
    }
}
