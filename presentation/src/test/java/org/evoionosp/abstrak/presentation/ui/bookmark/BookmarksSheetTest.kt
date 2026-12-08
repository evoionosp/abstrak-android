package org.evoionosp.abstrak.presentation.ui.bookmark

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText
import org.evoionosp.abstrak.presentation.ui.message.showMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "h1000dp")
class BookmarksSheetTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<String>()
    private val duel = Bookmark("book", 3_723.0, "The duel", 1L)
    private val start = Bookmark("book", 65.0, "Chapter 1 · 1:05", 2L)

    private val snackbar = SnackbarHostState()

    /** As Now Playing shows it, with its add button, or, [canAdd] false, as Book Details does. */
    private fun show(
        bookmarks: List<Bookmark>,
        canAdd: Boolean = true,
    ) {
        composeRule.setContent {
            BookmarksSheet(
                snackbarHostState = snackbar,
                bookmarks = bookmarks,
                onOpen = { events += "open ${it.title}" },
                onRename = { events += "rename ${it.title}" },
                onDelete = { events += "delete ${it.title}" },
                onDismiss = {},
                addButton =
                    if (canAdd) {
                        { AddBookmarkButton(positionSeconds = 754.9, onClick = { events += "add" }) }
                    } else {
                        null
                    },
            )
        }
        composeRule.waitForIdle()
    }

    private fun string(
        id: Int,
        vararg args: Any,
    ) = composeRule.activity.getString(id, *args)

    @Test
    fun `the add button names where playback is and adds a bookmark there`() {
        show(emptyList())
        composeRule.onNodeWithText(string(R.string.bookmarks_add, "12:34")).assertIsDisplayed().performClick()
        assertEquals(listOf("add"), events)
    }

    @Test
    fun `with no bookmarks, the sheet says how they work`() {
        show(emptyList())
        composeRule.onNodeWithText(string(R.string.bookmarks_empty_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.bookmarks_empty_body)).assertIsDisplayed()
    }

    @Test
    fun `where bookmarks can't be added there's no add button, and the empty sheet says where they're made`() {
        show(emptyList(), canAdd = false)
        composeRule.onNodeWithText(string(R.string.bookmarks_add, "12:34")).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.bookmarks_empty_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.bookmarks_empty_body_elsewhere)).assertIsDisplayed()
    }

    @Test
    fun `without the add button the bookmarks still open, rename and delete`() {
        show(listOf(duel), canAdd = false)
        composeRule.onNode(hasText("The duel") and hasClickAction()).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.bookmark_options_desc, "The duel")).performClick()
        composeRule.onNodeWithText(string(R.string.bookmark_delete)).performClick()
        assertEquals(listOf("open The duel", "delete The duel"), events)
    }

    @Test
    fun `each bookmark shows its title and place in the book, and tapping it goes there`() {
        show(listOf(start, duel))
        composeRule.onNodeWithText(string(R.string.bookmarks_empty_title)).assertDoesNotExist()
        composeRule.onNodeWithText("1:02:03", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("1:05", useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("The duel") and hasClickAction()).performClick()
        assertEquals(listOf("open The duel"), events)
    }

    @Test
    fun `a bookmark's menu renames or deletes it`() {
        show(listOf(duel))
        composeRule.onNodeWithContentDescription(string(R.string.bookmark_options_desc, "The duel")).performClick()
        composeRule.onNodeWithText(string(R.string.bookmark_rename)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(string(R.string.bookmark_options_desc, "The duel")).performClick()
        composeRule.onNodeWithText(string(R.string.bookmark_delete)).performClick()
        assertEquals(listOf("rename The duel", "delete The duel"), events)
    }

    @Test
    fun `a bookmark added before the first in a long list shows at its top`() {
        var bookmarks by mutableStateOf(List(20) { Bookmark("book", (it + 1) * 600.0, "Mark ${it + 1}", it.toLong()) })
        composeRule.setContent {
            BookmarksSheet(bookmarks = bookmarks, onOpen = {}, onRename = {}, onDelete = {}, onDismiss = {})
        }
        composeRule.waitForIdle()
        bookmarks = listOf(Bookmark("book", 30.0, "The opening line", 99L)) + bookmarks
        composeRule.waitForIdle()
        composeRule.onNodeWithText("The opening line").assertIsDisplayed()
    }

    @Test
    fun `the sheet shows its own snackbar, with its action, above the list`() {
        show(listOf(duel))
        var undone = 0
        composeRule.runOnIdle {
            scope.launch {
                snackbar.showMessage(
                    SnackbarMessage(UiText.Plain("Bookmark deleted"), action = SnackbarAction(UiText.Plain("Undo")) { undone++ }),
                    composeRule.activity.resources,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Bookmark deleted").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.waitForIdle()
        assertEquals(1, undone)
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
}
