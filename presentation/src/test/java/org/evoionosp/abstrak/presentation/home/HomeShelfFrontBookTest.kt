package org.evoionosp.abstrak.presentation.home
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.testing.isHorizontallyScrollable
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A book that comes to the front of a shelf, after a refresh or once it's back on Continue Listening: in view while the
 * shelf is at its start, and a shelf scrolled along keeps its place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class HomeShelfFrontBookTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var continueListening by mutableStateOf(List(10) { book("started-$it", "Started $it") })

    @Test
    fun `a book coming to the front of a shelf at its start shows first`() {
        show()
        val start = left("Started 0")
        continueListening = listOf(book("front", "Front Runner")) + continueListening
        composeRule.waitForIdle()
        composeRule.onNode(card("Front Runner")).assertIsDisplayed()
        assertEquals(start, left("Front Runner"), TOLERANCE)
    }

    @Test
    fun `a shelf scrolled along keeps its place when a book comes to the front`() {
        show()
        composeRule.onAllNodes(isHorizontallyScrollable)[0].performScrollToIndex(5)
        composeRule.waitForIdle()
        val place = left("Started 5")
        continueListening = listOf(book("front", "Front Runner")) + continueListening
        composeRule.waitForIdle()
        assertEquals(place, left("Started 5"), TOLERANCE)
        val front = composeRule.onAllNodes(card("Front Runner"))
        repeat(front.fetchSemanticsNodes().size) { front[it].assertIsNotDisplayed() }
    }

    private fun show() {
        composeRule.setContent {
            CompositionLocalProvider(LocalAccessToken provides "") {
                HomeScreen(
                    state =
                        HomeUiState(
                            libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
                            selectedLibraryId = "lib-1",
                            selectedLibraryName = "Shelf",
                            content = ScreenState.Content(shelvesOf(books = OTHERS, continueListening = continueListening)),
                        ),
                    bottomBarPadding = 0.dp,
                    nowMillis = 0L,
                    onRefresh = {},
                    onOfflineModeChange = {},
                    onOpenProfile = {},
                    onOpenAudiobook = {},
                    onPlayAudiobook = {},
                    onLibrarySelected = {},
                    onOpenStats = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun card(title: String): SemanticsMatcher = hasClickAction() and hasText(title)

    private fun left(title: String): Float =
        composeRule
            .onNode(card(title))
            .getUnclippedBoundsInRoot()
            .left.value

    private companion object {
        const val TOLERANCE = 0.5f

        val OTHERS = List(4) { book("other-$it", "Other $it", started = false) }

        fun book(
            id: String,
            title: String,
            started: Boolean = true,
        ) = AudiobookUiModel(
            id = id,
            libraryId = "lib-1",
            title = title,
            author = "Author of $title",
            authorNames = listOf("Author of $title"),
            coverUrl = "",
            durationInSeconds = 3_600L,
            durationLabel = "1h",
            progressSeconds = if (started) 600.0 else null,
            minutesLeft = if (started) 50L else null,
        )
    }
}
