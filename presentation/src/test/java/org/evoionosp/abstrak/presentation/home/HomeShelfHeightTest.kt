package org.evoionosp.abstrak.presentation.home
import android.content.Context
import android.graphics.Typeface
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.testing.assertBreaksBetweenWords
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.testing.assertSteadyWhileScrolling
import org.evoionosp.abstrak.presentation.testing.cardText
import org.evoionosp.abstrak.presentation.testing.endsInHyphen
import org.evoionosp.abstrak.presentation.testing.isHorizontallyScrollable
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCardDefaults
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Home's shelves: a book's second line sits right under its title, whatever the title's length, and a shelf holds
 * the title lines its longest title needs, so it keeps one height as it scrolls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeShelfHeightTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `the shelves keep their height as they scroll`() = assertShelvesSteady(fontScale = 1f)

    @Test
    fun `the shelves keep their height as they scroll, at twice the font size`() = assertShelvesSteady(fontScale = 2f)

    @Test
    @Config(qualifiers = "w1280dp-h1000dp-land-xhdpi")
    fun `the shelves keep their height as they scroll, in landscape`() = assertShelvesSteady(fontScale = 1f)

    @Test
    @Config(qualifiers = "w1280dp-h1400dp-land-xhdpi")
    fun `the shelves keep their height as they scroll, in landscape at twice the font size`() = assertShelvesSteady(fontScale = 2f)

    @Test
    fun `a one-line title has its second line right under it, and the shelf's spare line below that`() =
        assertSecondLineUnderTitle(fontScale = 1f)

    @Test
    fun `a one-line title has its second line right under it, and the shelf's spare line below that, at twice the font size`() =
        assertSecondLineUnderTitle(fontScale = 2f)

    @Test
    fun `a shelf of one-line titles holds no second title line`() {
        show(homeState(recentlyAdded = shelf("recent", SHORT.take(6))))
        val dune = composeRule.cardText("Dune", "Author recent 0")
        assertEquals(1, dune.titleLines)
        assertDpEquals("Gap above the second line", SecondLineGap, dune.gapAboveSecondLine)
        assertDpEquals("Space below the second line", AudiobookGridCardDefaults.BottomPadding, dune.spaceBelowSecondLine)
    }

    @Test
    fun `a shelf whose only two-line title is out of view holds two title lines`() {
        show(homeState(recentlyAdded = shelf("recent", MIXED)))
        composeRule.assertNotInView(LONG)
        val dune = composeRule.cardText("Dune", "Author recent 0")
        assertDpEquals("Gap above the second line", SecondLineGap, dune.gapAboveSecondLine)
        assertDpEquals(
            "Space below the second line",
            AudiobookGridCardDefaults.BottomPadding + dune.titleLineHeight,
            dune.spaceBelowSecondLine,
        )
    }

    @Test
    fun `a title that wraps only in a font that arrives late makes the shelf hold two lines, and the shelf keeps that height`() {
        val loaded = CompletableDeferred<Unit>()
        val lateFamily = FontFamily(LateFont(loaded))
        val resolver = createFontFamilyResolver(composeRule.activity)
        show(
            homeState(
                recentlyAdded = shelf("recent", SHORT.take(10) + LATE + SHORT.drop(10)),
                discover = shelf("discover", listOf("Kim", "Sula")),
            ),
        ) { content ->
            CompositionLocalProvider(LocalFontFamilyResolver provides resolver) {
                MaterialTheme(typography = Typography(bodyMedium = Typography().bodyMedium.copy(fontFamily = lateFamily))) {
                    content()
                }
            }
        }
        // in the fallback font every title fits on one line
        assertDpEquals(
            "Space below the second line before the font arrives",
            AudiobookGridCardDefaults.BottomPadding,
            composeRule.cardText("Dune", "Author recent 0").spaceBelowSecondLine,
        )

        loaded.complete(Unit)
        composeRule.waitForIdle()

        val dune = composeRule.cardText("Dune", "Author recent 0")
        assertDpEquals("Gap above the second line", SecondLineGap, dune.gapAboveSecondLine)
        assertDpEquals(
            "Space below the second line once the font arrived",
            AudiobookGridCardDefaults.BottomPadding + dune.titleLineHeight,
            dune.spaceBelowSecondLine,
        )
        val row = { composeRule.onAllNodes(isHorizontallyScrollable)[0] }
        row().performScrollToIndex(10)
        val late = composeRule.onNodeWithText(LATE, useUnmergedTree = true).textLayout()
        assertEquals("$LATE in the font that arrived", 2, late.lineCount)
        row().performScrollToIndex(0)
        composeRule.assertSteadyWhileScrolling(row = row, next = { composeRule.onNodeWithText(string(R.string.home_discover)) })
    }

    @Test
    fun `at twice the font size a title breaks between words, and a word too long for its card is hyphenated`() {
        show(homeState(recentlyAdded = shelf("recent", listOf(TOO_LONG, WORDS_FIT, "Dune"))), fontScale = 2f)
        val word = composeRule.onNodeWithText(TOO_LONG, useUnmergedTree = true).textLayout()
        assertEquals(2, word.lineCount)
        assertTrue("$TOO_LONG ends its first line with a hyphen", word.endsInHyphen(0))
        val words = composeRule.onNodeWithText(WORDS_FIT, useUnmergedTree = true).textLayout()
        listOf(TOO_LONG to word, WORDS_FIT to words).forEach { (title, layout) -> assertBreaksBetweenWords(title, layout) }
        assertFalse("$WORDS_FIT, whose words fit its lines, gets no hyphen", words.endsInHyphen(0))
    }

    @Test
    fun `TalkBack reads each card's title and second line once`() {
        val continueListening = shelf("continue", listOf("Ubik", "Kim"), started = true)
        val recentlyAdded = shelf("recent", listOf("Dune", LONG, "Emma"))
        show(homeState(continueListening = continueListening, recentlyAdded = recentlyAdded))
        val cards =
            continueListening.mapIndexed { index, book -> book.title to "${index + 1}m left" } +
                recentlyAdded.map { it.title to it.author }
        cards.forEach { (title, secondLine) ->
            val read =
                composeRule
                    .onNode(hasClickAction() and hasText(title))
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.Text]
                    .map { it.text }
            assertEquals(listOf(title, secondLine), read)
        }
    }

    private fun assertShelvesSteady(fontScale: Float) {
        show(
            homeState(
                continueListening = shelf("continue", MIXED, started = true),
                recentlyAdded = shelf("recent", MIXED),
                discover = shelf("discover", MIXED),
            ),
            fontScale = fontScale,
        )
        composeRule.assertNotInView(LONG)
        // in order: Continue Listening, Recently Added, Discover
        val shelf = { index: Int -> composeRule.onAllNodes(isHorizontallyScrollable)[index] }
        val recentlyAdded = { composeRule.onNodeWithText(string(R.string.home_recently_added)) }
        val discover = { composeRule.onNodeWithText(string(R.string.home_discover)) }
        composeRule.assertSteadyWhileScrolling(row = { shelf(0) }, next = recentlyAdded)
        composeRule.assertSteadyWhileScrolling(row = { shelf(1) }, next = discover)
        composeRule.assertSteadyWhileScrolling(row = { shelf(2) })
    }

    private fun assertSecondLineUnderTitle(fontScale: Float) {
        show(homeState(recentlyAdded = shelf("recent", listOf("Dune", LONG, "Emma"))), fontScale = fontScale)
        val dune = composeRule.cardText("Dune", "Author recent 0")
        assertEquals(1, dune.titleLines)
        assertDpEquals("Gap above a one-line title's second line", SecondLineGap, dune.gapAboveSecondLine)
        assertDpEquals(
            "Space below a one-line title's second line",
            AudiobookGridCardDefaults.BottomPadding + dune.titleLineHeight,
            dune.spaceBelowSecondLine,
        )
        val long = composeRule.cardText(LONG, "Author recent 1")
        assertEquals(2, long.titleLines)
        assertDpEquals("Gap above a two-line title's second line", SecondLineGap, long.gapAboveSecondLine)
        assertDpEquals("Space below a two-line title's second line", AudiobookGridCardDefaults.BottomPadding, long.spaceBelowSecondLine)
    }

    private fun show(
        state: HomeUiState,
        fontScale: Float = 1f,
        wrap: @Composable (@Composable () -> Unit) -> Unit = { it() },
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "",
                LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
            ) {
                wrap {
                    HomeScreen(
                        state = state,
                        bottomBarPadding = 0.dp,
                        nowMillis = NOW,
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
        }
        composeRule.waitForIdle()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    private companion object {
        const val NOW = 1_700_000_000_000L

        /** Between a title's last line and the second line. */
        val SecondLineGap = 2.dp

        /** Titles that take one line, even at twice the font size. */
        val SHORT =
            listOf(
                "Dune",
                "Emma",
                "Ubik",
                "Kim",
                "Sula",
                "Pnin",
                "Nana",
                "Momo",
                "Heidi",
                "Odd",
                "Them",
                "Ruth",
                "Beka",
                "Zazie",
                "Holes",
                "Mort",
                "Eric",
                "Jazz",
                "Room",
            )

        /** A title that takes two lines. */
        const val LONG = "The Hitchhiker's Guide to the Galaxy"

        /** One word wider than a card at twice the font size. */
        const val TOO_LONG = "Metamorphoses"

        /** A title over lines whose words each fit a card at twice the font size. */
        const val WORDS_FIT = "The Left Hand of Darkness"

        /** One line in the fallback font, two in [LateFont]'s. */
        const val LATE = "The Name of the Rose"

        /** One-line titles, with a two-line one after ten of them: out of view at first, even on a wide screen. */
        val MIXED = SHORT.take(10) + LONG + SHORT.drop(10)

        fun shelf(
            prefix: String,
            titles: List<String>,
            started: Boolean = false,
        ) = titles.mapIndexed { index, title ->
            AudiobookUiModel(
                id = "$prefix-$index",
                libraryId = "lib-1",
                title = title,
                author = "Author $prefix $index",
                authorNames = listOf("Author $prefix $index"),
                coverUrl = "",
                durationInSeconds = 3_600L,
                durationLabel = "1h",
                progressSeconds = if (started) 600.0 else null,
                minutesLeft = if (started) index + 1L else null,
            )
        }

        fun homeState(
            continueListening: List<AudiobookUiModel> = emptyList(),
            recentlyAdded: List<AudiobookUiModel>,
            discover: List<AudiobookUiModel> = emptyList(),
        ) = HomeUiState(
            username = "demo",
            libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
            selectedLibraryId = "lib-1",
            selectedLibraryName = "Shelf",
            content =
                ScreenState.Content(
                    shelvesOf(books = recentlyAdded, continueListening = continueListening).copy(discover = discover),
                ),
            syncIndicator = SyncIndicator.Known(SyncStatus.Success(lastSyncedAtMillis = NOW)),
        )
    }
}

/** Every node reading [text] is out of view. */
private fun ComposeTestRule.assertNotInView(text: String) {
    val nodes = onAllNodesWithText(text)
    repeat(nodes.fetchSemanticsNodes().size) { nodes[it].assertIsNotDisplayed() }
}

/** A font that loads as a downloadable one does: after a fallback, once [loaded] completes, as monospace. */
private class LateFont(
    val loaded: CompletableDeferred<Unit>,
) : AndroidFont(FontLoadingStrategy.Async, LateFontLoader, FontVariation.Settings()) {
    override val weight = FontWeight.SemiBold
    override val style = FontStyle.Normal
}

private object LateFontLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(
        context: Context,
        font: AndroidFont,
    ): Typeface? = null

    override suspend fun awaitLoad(
        context: Context,
        font: AndroidFont,
    ): Typeface {
        (font as LateFont).loaded.await()
        return Typeface.MONOSPACE
    }
}
