package org.evoionosp.abstrak.presentation.home
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.model.AudiobookUiModel
import org.evoionosp.abstrak.presentation.ui.model.LibraryUiModel
import org.evoionosp.abstrak.presentation.ui.state.ScreenState
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Home's sections sit [SectionGap] apart, from the last line of one to the next one's title, whatever Home shows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeSectionSpacingTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(HomeUiState())

    @Test
    fun `the shelves sit 28 dp apart, from a shelf's last line of text to the next title`() = assertShelvesApart(fontScale = 1f)

    @Test
    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    fun `the shelves sit 28 dp apart at twice the font size`() = assertShelvesApart(fontScale = 2f)

    @Test
    fun `with nothing in progress, Continue Listening's card sits as far from the next section`() {
        show(content(continueListening = emptyList()))
        val card = composeRule.boundsOfCardHolding(string(R.string.home_continue_empty_hint))
        assertDpEquals("From Continue Listening's card", SectionGap, titleTop(R.string.home_recently_added) - card.bottom)
    }

    @Test
    fun `while the books load, the shelves' shapes sit as far apart`() {
        show(HomeUiState(username = "demo"))
        // the shapes are read by TalkBack as one label, so their parts are found among the nodes it doesn't read
        val bars = composeRule.onAllNodes(hasText(""), useUnmergedTree = true).fetchSemanticsNodes()
        val bottoms = bars.map { with(composeRule.density) { it.boundsInRoot.bottom.toDp() } }
        listOf(R.string.home_recently_added, R.string.home_discover).forEach { next ->
            val top = titleTop(next, useUnmergedTree = true)
            assertDpEquals("Above ${string(next)}", SectionGap, top - bottoms.filter { it <= top }.max())
        }
    }

    @Test
    fun `the first section starts in the same place whatever Home shows, a library that never synced included`() {
        show(content(continueListening = shelf("continue", listOf("Dune"), started = true)))
        val shelves = titleTop(R.string.home_continue_listening)
        state = HomeUiState(username = "demo")
        composeRule.waitForIdle()
        assertDpEquals("Loading", shelves, titleTop(R.string.home_continue_listening, useUnmergedTree = true))
        state =
            HomeUiState(
                username = "demo",
                libraries = LIBRARIES,
                selectedLibraryId = "lib-1",
                selectedLibraryName = "Shelf",
                content = ScreenState.Error(CatalogError.CONNECTIVITY_UNAVAILABLE),
            )
        composeRule.waitForIdle()
        val notSynced = composeRule.boundsOfCardHolding(string(R.string.catalog_not_synced_title, "Shelf"))
        assertDpEquals("Not synced", shelves, notSynced.top)
    }

    private fun assertShelvesApart(fontScale: Float) {
        show(
            content(
                // the first card takes the shelf's two title lines, so its second line is the shelf's last line
                continueListening = shelf("continue", listOf(LONG, "Dune"), started = true),
                recentlyAdded = shelf("recent", listOf("Emma", "Ubik")),
                discover = shelf("discover", listOf("Kim", "Sula")),
            ),
            fontScale = fontScale,
        )
        assertDpEquals("From Continue Listening", SectionGap, titleTop(R.string.home_recently_added) - bottom("1m left"))
        assertDpEquals("From Recently Added", SectionGap, titleTop(R.string.home_discover) - bottom("Author recent 0"))
    }

    private fun show(
        initial: HomeUiState,
        fontScale: Float = 1f,
    ) {
        state = initial
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "",
                LocalDensity provides Density(LocalDensity.current.density, fontScale = fontScale),
            ) {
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
        composeRule.waitForIdle()
    }

    private fun titleTop(
        id: Int,
        useUnmergedTree: Boolean = false,
    ): Dp = composeRule.onNodeWithText(string(id), useUnmergedTree = useUnmergedTree).getUnclippedBoundsInRoot().top

    private fun bottom(text: String): Dp = composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().bottom

    private fun string(
        id: Int,
        vararg args: Any,
    ) = composeRule.activity.getString(id, *args)

    private companion object {
        const val NOW = 1_700_000_000_000L

        /** From a shelf's last line of text, or a card's edge, to the next section's title. */
        val SectionGap = 28.dp

        const val LONG = "The Hitchhiker's Guide to the Galaxy"

        val LIBRARIES =
            listOf(
                LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true),
                LibraryUiModel(id = "lib-2", name = "Attic", isSelected = false),
            )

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

        fun content(
            continueListening: List<AudiobookUiModel>,
            recentlyAdded: List<AudiobookUiModel> = shelf("recent", listOf("Emma", "Ubik")),
            discover: List<AudiobookUiModel> = shelf("discover", listOf("Kim", "Sula")),
        ) = HomeUiState(
            username = "demo",
            libraries = LIBRARIES,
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

/** The bounds of the card whose text includes [text]. */
private fun ComposeTestRule.boundsOfCardHolding(text: String) =
    with(density) {
        val card = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().parent!!.boundsInRoot
        DpRect(card.left.toDp(), card.top.toDp(), card.right.toDp(), card.bottom.toDp())
    }
