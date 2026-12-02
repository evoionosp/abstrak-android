package org.evoionosp.abstrak.presentation.library
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.home.HomeUiState
import org.evoionosp.abstrak.presentation.home.shelvesOf
import org.evoionosp.abstrak.presentation.library.components.LibraryStats
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.testing.assertSteadyWhileScrolling
import org.evoionosp.abstrak.presentation.testing.cardText
import org.evoionosp.abstrak.presentation.testing.isHorizontallyScrollable
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCardDefaults
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Library tab's tiles hold the lines their own text takes, their second line right under the title and long text
 * ended with an ellipsis, and its stats row keeps its height as it scrolls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LibraryTileHeightTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a tile's second line sits right under its title, and a tile holds no line its title doesn't take`() =
        assertTilesFitTheirText(fontScale = 1f)

    @Test
    fun `a tile's second line sits right under its title, and a tile holds no line its title doesn't take, at twice the font size`() =
        assertTilesFitTheirText(fontScale = 2f)

    @Test
    @Config(qualifiers = "w891dp-h1200dp-land-xxhdpi")
    fun `a tile's second line sits right under its title, and a tile holds no line its title doesn't take, in landscape`() =
        assertTilesFitTheirText(fontScale = 1f)

    @Test
    fun `at three columns, a title too long for two lines and an author too long for one end in an ellipsis`() {
        showLibrary(
            listOf(
                book(0, "The Adventures and the Memoirs of Sherlock Holmes", author = "William Shakespeare"),
                book(1, "Dune"),
                book(2, "Emma"),
            ),
        )
        val tiles = listOf("Dune", "Emma").map { composeRule.onNode(hasClickAction() and hasText(it)).getUnclippedBoundsInRoot() }
        assertDpEquals("Three tiles a row", tiles[0].top, tiles[1].top)
        val title = composeRule.onNodeWithText("The Adventures and the Memoirs of Sherlock Holmes", useUnmergedTree = true).textLayout()
        assertEquals(2, title.lineCount)
        assertTrue("The title ends in an ellipsis", title.isLineEllipsized(1))
        val author = composeRule.onNodeWithText("William Shakespeare", useUnmergedTree = true).textLayout()
        assertEquals(1, author.lineCount)
        assertTrue("The author ends in an ellipsis", author.isLineEllipsized(0))
    }

    @Test
    fun `the stats keep their numbers and labels on one line, and their height as they scroll`() = assertStatsSteady(fontScale = 1f)

    @Test
    fun `the stats keep their numbers and labels on one line, and their height as they scroll, at twice the font size`() =
        assertStatsSteady(fontScale = 2f)

    @Test
    @Config(qualifiers = "w360dp-h1600dp-xxhdpi")
    fun `on a narrow phone at twice the font size, the stats keep their numbers and labels on one line`() =
        assertStatsSteady(fontScale = 2f)

    private fun assertTilesFitTheirText(fontScale: Float) {
        showLibrary(TITLES.mapIndexed { index, title -> book(index, title) }, fontScale = fontScale)
        val oneLine = composeRule.cardText(TITLES[0], "Author 0")
        assertEquals(1, oneLine.titleLines)
        assertDpEquals("Gap above a one-line title's second line", SecondLineGap, oneLine.gapAboveSecondLine)
        assertDpEquals(
            "Space below a one-line title's second line",
            AudiobookGridCardDefaults.BottomPadding,
            oneLine.spaceBelowSecondLine,
        )
        val twoLines = composeRule.cardText(TITLES[1], "Author 1")
        assertEquals(2, twoLines.titleLines)
        assertDpEquals("Gap above a two-line title's second line", SecondLineGap, twoLines.gapAboveSecondLine)
        assertDpEquals(
            "Space below a two-line title's second line",
            AudiobookGridCardDefaults.BottomPadding,
            twoLines.spaceBelowSecondLine,
        )
        // side by side in a row, from the same top
        val tops = TITLES.take(2).map { composeRule.onNode(hasClickAction() and hasText(it)).getUnclippedBoundsInRoot().top }
        assertDpEquals("Tiles' tops", tops[0], tops[1])
    }

    private fun showLibrary(
        books: List<AudiobookUiModel>,
        fontScale: Float = 1f,
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "",
                LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
            ) {
                LibraryScreen(
                    state = libraryOf(books),
                    isGridView = true,
                    bottomBarPadding = 0.dp,
                    nowMillis = NOW,
                    onRefresh = {},
                    onLibrarySelected = {},
                    onToggleLayout = {},
                    onOfflineModeChange = {},
                    onOpenProfile = {},
                    onOpenAudiobook = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertStatsSteady(fontScale: Float) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
            ) {
                Column {
                    LibraryStats(booksCount = 1_482, authorsCount = 1_207, hoursCount = 21_305.5)
                    Text(BELOW)
                }
            }
        }
        // a number or label that wrapped would make its card taller than the others
        val labels = listOf(R.string.library_stats_books, R.string.library_stats_authors, R.string.library_stats_hours)
        val texts = listOf("1482", "1207", "21305.5") + labels.map { composeRule.activity.getString(it) }
        texts.forEach { text ->
            val results = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(text).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            assertEquals("$text wrapped", 1, results.first().lineCount)
        }
        composeRule.assertSteadyWhileScrolling(
            row = { composeRule.onNode(isHorizontallyScrollable) },
            next = { composeRule.onNodeWithText(BELOW) },
            stepPx = 40f,
        )
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val BELOW = "Below the stats"
        val SecondLineGap = 2.dp
        val TITLES = listOf("Dune", "Aesop's Fables, Volume 07 (Fables 151-175)", "Emma", "The Left Hand of Darkness")

        fun book(
            index: Int,
            title: String,
            author: String = "Author $index",
        ) = AudiobookUiModel(
            id = "book-$index",
            libraryId = "lib-1",
            title = title,
            author = author,
            authorNames = listOf(author),
            coverUrl = "",
            durationInSeconds = 3_600L,
            durationLabel = "1h",
            progressSeconds = null,
        )

        fun libraryOf(books: List<AudiobookUiModel>) =
            HomeUiState(
                libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
                selectedLibraryId = "lib-1",
                selectedLibraryName = "Shelf",
                content = ScreenState.Content(shelvesOf(books = books)),
                syncIndicator = SyncIndicator.Known(SyncStatus.Success(lastSyncedAtMillis = NOW)),
            )
    }
}
