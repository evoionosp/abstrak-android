package org.evoionosp.abstrak.presentation.ui.bookmark

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.junit.Assert.assertEquals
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
}
