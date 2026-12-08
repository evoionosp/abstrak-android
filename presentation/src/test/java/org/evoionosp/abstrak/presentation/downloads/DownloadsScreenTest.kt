package org.evoionosp.abstrak.presentation.downloads
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(DownloadsUiState())

    @Test
    fun `until the downloads are read, their rows are placeholders, and the empty message waits`() {
        show()
        val empty = composeRule.activity.getString(R.string.downloads_empty_title)
        val loading = composeRule.activity.getString(R.string.downloads_loading)
        composeRule.onNodeWithText(empty).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(loading).assertExists()
        state = DownloadsUiState(isLoaded = true)
        composeRule.onNodeWithText(empty).assertExists()
        composeRule.onNodeWithContentDescription(loading).assertDoesNotExist()
    }

    @Test
    fun `a new download that comes first by its title shows at the top of the list`() {
        state = DownloadsUiState(isLoaded = true, books = BOOKS)
        show()
        state = state.copy(books = listOf(downloaded("Aardvark Tales")) + BOOKS)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Aardvark Tales", substring = true).assertIsDisplayed()
    }

    @Test
    fun `a list scrolled along keeps its place when a new download comes first`() {
        state = DownloadsUiState(isLoaded = true, books = BOOKS)
        show()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(10)
        composeRule.waitForIdle()
        state = state.copy(books = listOf(downloaded("Aardvark Tales")) + BOOKS)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Book 10", substring = true).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Aardvark Tales", substring = true).fetchSemanticsNodes().isEmpty())
    }

    private fun show() {
        composeRule.setContent {
            CompositionLocalProvider(LocalAccessToken provides "") {
                DownloadsScreen(state = state, bottomBarPadding = 0.dp, onAction = {})
            }
        }
        composeRule.waitForIdle()
    }

    private companion object {
        val BOOKS = List(30) { downloaded("Book ${it.toString().padStart(2, '0')}") }

        fun downloaded(title: String) =
            DownloadedBookUiModel(
                audiobook =
                    AudiobookUiModel(
                        id = title,
                        libraryId = "lib-1",
                        title = title,
                        author = "Author",
                        authorNames = listOf("Author"),
                        coverUrl = "",
                        durationInSeconds = 3_600L,
                        durationLabel = "1h",
                        progressSeconds = null,
                    ),
                sizeBytes = 50_000_000L,
                status = DownloadedBookStatus.DOWNLOADED,
                progressPercent = null,
            )
    }
}
