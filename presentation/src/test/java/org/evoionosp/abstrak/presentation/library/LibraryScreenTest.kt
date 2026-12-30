package org.evoionosp.abstrak.presentation.library
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.home.HomeUiState
import org.evoionosp.abstrak.presentation.home.shelvesOf
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.testing.assertShowsWhole
import org.evoionosp.abstrak.presentation.ui.catalog.BookGroupUiModel
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryViewAction
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private var libraryView by mutableStateOf(LibraryView())

    @Test
    @Config(qualifiers = "h1000dp")
    fun `the library lists its books without an authors section`() {
        showLibrary(libraryOf(listOf(book("dune", "Dune", "Frank Herbert"))))
        composeRule.onNodeWithText("Dune").assertExists()
        composeRule.onAllNodesWithText("Frank Herbert").assertCountEquals(1)
        composeRule.onAllNodesWithText(composeRule.activity.getString(R.string.library_stats_authors)).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "h1000dp")
    fun `every tile shows its book's author under its title, started or not`() {
        val started = book("dune", "Dune", "Frank Herbert").copy(progressSeconds = 600.0, minutesLeft = 50L)
        val books = listOf(started, book("emma", "Emma", "Jane Austen"))
        showLibrary(libraryOf(books))
        books.forEach { book ->
            val read =
                composeRule
                    .onNode(hasClickAction() and hasText(book.title))
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.Text]
                    .map { it.text }
            assertEquals(listOf(book.title, book.author), read)
        }
        composeRule.onNodeWithText("50m left").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "h1000dp")
    fun `the books come first with no title of their own, and the ebooks after them under theirs`() {
        val opened = mutableListOf<String>()
        showLibrary(
            libraryOf(
                listOf(book("dune", "Dune", "Frank Herbert"), book("manual", "Field Manual", "Anon", hasAudio = false)),
            ),
            onOpenAudiobook = { opened += it.id },
        )
        assertTrue(boundsOf("Dune").top > optionsButton().getUnclippedBoundsInRoot().bottom)
        composeRule.onNodeWithText("Audiobook", substring = true).assertDoesNotExist()
        val booksHeader = boundsOf(plural(R.plurals.library_books_count, 1))
        assertTrue(booksHeader.top > boundsOf("Dune").bottom)
        assertTrue(boundsOf("Field Manual").top > booksHeader.bottom)
        composeRule.onNodeWithText("Field Manual").performClick()
        assertEquals(listOf("manual"), opened)
    }

    @Test
    fun `a library of only ebooks shows the books section, its options in reach`() {
        showLibrary(libraryOf(listOf(book("manual", "Field Manual", "Anon", hasAudio = false))))
        composeRule.onNodeWithText(plural(R.plurals.library_books_count, 1)).assertExists()
        optionsButton().assertIsEnabled()
    }

    @Test
    fun `the options button keeps its place while the books load, but is off until there are some`() {
        var state by mutableStateOf(HomeUiState(content = ScreenState.Loading).withLibrary())
        showLibrary({ state })
        optionsButton().assertIsNotEnabled().performClick()
        composeRule.onNodeWithText(string(R.string.library_show_as_list)).assertDoesNotExist()
        val whileLoading = optionsButton().getUnclippedBoundsInRoot()
        state = libraryOf(twelveBooks())
        optionsButton().assertIsEnabled()
        assertEquals(whileLoading, optionsButton().getUnclippedBoundsInRoot())
        state = state.copy(content = ScreenState.Empty)
        optionsButton().assertIsNotEnabled()
        state = state.copy(content = ScreenState.Error(CatalogError.CONNECTIVITY_UNAVAILABLE))
        optionsButton().assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the options button ends the header, joined to the library and as tall, at large text too`() {
        var fontScale by mutableStateOf(1f)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalAccessToken provides "test-token",
                LocalCatalogAvailability provides CatalogAvailability(),
                LocalDensity provides Density(density.density, fontScale),
            ) { Library(libraryOf(twelveBooks())) }
        }
        listOf(1f, 2f).forEach { scale ->
            fontScale = scale
            composeRule.waitForIdle()
            // the library's name and nothing else
            val picker = composeRule.onNode(hasText("Shelf") and hasClickAction()).assertTextEquals("Shelf")
            val library = picker.getUnclippedBoundsInRoot()
            val options = optionsButton().getUnclippedBoundsInRoot()
            assertDpEquals("The gap between them at $scale", 2.dp, options.left - library.right)
            assertDpEquals("The options' end at $scale", 411.dp - 16.dp, options.right)
            assertDpEquals("Their tops at $scale", library.top, options.top)
            assertDpEquals("Their bottoms at $scale", library.bottom, options.bottom)
            val name = composeRule.onNodeWithText("Shelf", useUnmergedTree = true)
            name.assertShowsWhole("Shelf")
            val bounds = name.getUnclippedBoundsInRoot()
            assertTrue("At $scale: $bounds in $library", bounds.top >= library.top && bounds.bottom <= library.bottom)
        }
    }

    @Test
    fun `in the list an ebook reads Ebook in place of a duration`() {
        libraryView = LibraryView(asList = true)
        showLibrary(libraryOf(listOf(book("manual", "Field Manual", "Anon", hasAudio = false))))
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.catalog_ebook)).assertExists()
        composeRule.onNodeWithText("0:00").assertDoesNotExist()
    }

    @Test
    fun `switching between tiles and list keeps the books where they start`() {
        showLibrary(libraryOf((1..6).map { book("b$it", "Book $it", "Author $it") }))
        val tilesTop = boundsOf("Book 1").top
        libraryView = LibraryView(asList = true)
        composeRule.waitForIdle()
        assertEquals(tilesTop, boundsOf("Book 1").top)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port")
    fun `a phone in portrait shows three tiles a row`() {
        showLibrary(libraryOf(twelveBooks()))
        val row = firstRowOfTiles()
        assertEquals(3, row.size)
        // the grid's width, less its padding either side and the gaps, shared by the three
        row.forEach { assertEquals((411 - 32 - 2 * 12) / 3f, (it.right - it.left).value, 1f) }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun `a phone in landscape shows more tiles a row, as big as in portrait`() {
        showLibrary(libraryOf(twelveBooks()))
        val row = firstRowOfTiles()
        assertEquals(7, row.size)
        row.forEach { tile ->
            val width = tile.right - tile.left
            assertEquals((891 - 32 - 6 * 12) / 7f, width.value, 1f)
            assertTrue("$width", width >= LibraryGridDefaults.MinTileWidth)
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun `in landscape the list still shows a book a line, across the width`() {
        libraryView = LibraryView(asList = true)
        showLibrary(libraryOf(twelveBooks()))
        val first = boundsOf("Book 1")
        val second = boundsOf("Book 2")
        assertTrue(second.top >= first.bottom)
        assertEquals((891 - 32).toFloat(), (first.right - first.left).value, 1f)
    }

    @Test
    fun `the options button opens the sheet, whose switches and sort say what to change`() {
        val actions = mutableListOf<LibraryViewAction>()
        var state by mutableStateOf(libraryOf(twelveBooks()).copy(libraryView = LibraryView(sort = LibrarySort(LibrarySort.By.AUTHOR))))
        showLibrary({ state }, onViewAction = { actions += it })
        optionsButton().performClick()
        composeRule.waitForIdle()
        listOf(R.string.library_show_as_list, R.string.library_hide_finished, R.string.library_group_by_series).forEach {
            composeRule.onNodeWithText(string(it)).assertIsOff().performClick()
        }
        // folded, it says what the books are sorted by, and unfolds to the four choices
        composeRule.onNodeWithText(string(R.string.library_sort_title)).assertDoesNotExist()
        composeRule.onNode(hasText(string(R.string.library_sort_by)) and hasText(string(R.string.library_sort_author))).performClick()
        composeRule.waitForIdle()
        composeRule
            .onNode(isSelectable() and hasText(string(R.string.library_sort_author)))
            .assertIsSelected()
            .assert(hasContentDescription(string(R.string.library_sort_ascending)))
            .performClick()
        composeRule.onNodeWithText(string(R.string.library_sort_added)).assertIsNotSelected().performClick()
        assertEquals(
            listOf(
                LibraryViewAction.ShowAsList(true),
                LibraryViewAction.HideFinished(true),
                LibraryViewAction.GroupBySeries(true),
                LibraryViewAction.SortBy(LibrarySort.By.AUTHOR),
                LibraryViewAction.SortBy(LibrarySort.By.ADDED),
            ),
            actions,
        )
        state = state.copy(libraryView = LibraryView(asList = true, finishedHiddenIn = "lib-1", groupBySeries = true))
        composeRule.waitForIdle()
        listOf(R.string.library_show_as_list, R.string.library_hide_finished, R.string.library_group_by_series).forEach {
            composeRule.onNodeWithText(string(it)).assertIsOn()
        }
        // grouped, the sort folds up and can't be changed
        composeRule.onNodeWithText(string(R.string.library_sort_by)).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.library_sort_added)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h2000dp")
    fun `grouped, each series' books are under its name, a book in two series under both`() {
        val mort = book("mort", "Mort", "Terry Pratchett")
        val groups =
            listOf(
                BookGroupUiModel("Death", listOf(mort)),
                BookGroupUiModel("Discworld", listOf(book("guards", "Guards!", "Terry Pratchett"), mort)),
                BookGroupUiModel(null, listOf(book("emma", "Emma", "Jane Austen"))),
            )
        val shelves = shelvesOf(listOf(mort)).copy(audiobooks = groups, bookCount = 3)
        showLibrary(HomeUiState(content = ScreenState.Content(shelves)).withLibrary())
        val tops = listOf("Death", "Discworld", "Not in a series").map { boundsOf(it).top }
        assertEquals(tops.sorted(), tops)
        val mortTops = composeRule.onAllNodesWithText("Mort").fetchSemanticsNodes().map { it.boundsInRoot.top }
        assertEquals(2, mortTops.size)
        composeRule.onNode(hasText("Discworld") and hasText(plural(R.plurals.library_books_count, 2)) and isHeading()).assertExists()
        assertTrue(boundsOf("Emma").top > tops.last())
    }

    @Test
    fun `with every book finished and hidden, the library says so, its options in reach`() {
        val shelves = shelvesOf(twelveBooks()).copy(audiobooks = emptyList())
        showLibrary(HomeUiState(content = ScreenState.Content(shelves)).withLibrary())
        composeRule.onNodeWithText(string(R.string.library_all_finished)).assertExists()
        optionsButton().assertIsEnabled()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the books start right under the header, in or still loading`() {
        var state by mutableStateOf(syncedHoursAgo(3))
        showLibrary({ state })

        fun assertUnderHeader(row: DpRect) = assertEquals(20f, (row.top - profileButtonBounds().bottom).value, 0.5f)

        assertUnderHeader(boundsOf("Dune"))
        state = syncedHoursAgo(3).copy(content = libraryOf(listOf(book("manual", "Field Manual", "Anon", hasAudio = false))).content)
        composeRule.waitForIdle()
        assertUnderHeader(composeRule.onAllNodesWithText(string(R.string.library_books)).onFirst().getUnclippedBoundsInRoot())
        state = syncedHoursAgo(3).copy(content = ScreenState.Loading)
        composeRule.waitForIdle()
        assertUnderHeader(composeRule.onNodeWithContentDescription(string(R.string.catalog_loading)).getUnclippedBoundsInRoot())
    }

    @Test
    fun `the profile button alone says how the library's sync stands`() {
        var isOnline by mutableStateOf(true)
        showLibrary({ syncedHoursAgo(3) }, availability = { CatalogAvailability(isOnline = isOnline) })
        val status = plural(R.plurals.library_sync_hours_ago, 3)
        profileButton().assert(hasStateDescription(composeRule.activity.getString(R.string.library_sync_status_desc, status)))
        composeRule.onNodeWithText(status).assertDoesNotExist()
        isOnline = false
        val offline = composeRule.activity.getString(R.string.library_sync_offline_label, status)
        profileButton().assert(hasStateDescription(composeRule.activity.getString(R.string.library_sync_status_desc, offline)))
        composeRule.onNodeWithText(offline).assertDoesNotExist()
    }

    @Test
    fun `tapping the library opens a sheet of libraries, and picking another switches to it`() {
        val selected = mutableListOf<String>()
        val libraries =
            listOf(
                LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true),
                LibraryUiModel(id = "lib-2", name = "Podcasts", isSelected = false),
            )
        showLibrary(
            syncedHoursAgo(3).copy(libraries = libraries),
            onLibrarySelected = { selected += it },
        )
        composeRule.onNodeWithText("Podcasts").assertDoesNotExist()
        composeRule.onNodeWithText("Shelf").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Shelf") and isSelectable()).assertIsSelected()
        composeRule.onNode(hasText("Podcasts") and isSelectable()).assertIsNotSelected().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("lib-2"), selected)
        composeRule.onNodeWithText("Podcasts").assertDoesNotExist()
    }

    @Test
    fun `picking the library already selected just closes the sheet`() {
        val selected = mutableListOf<String>()
        showLibrary(syncedHoursAgo(3), onLibrarySelected = { selected += it })
        composeRule.onNodeWithText("Shelf").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasText("Shelf") and isSelectable()).performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), selected)
        composeRule.onAllNodesWithText("Shelf").assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "h1000dp")
    fun `the stats total the library below its books`() {
        showLibrary(
            libraryOf(
                listOf(book("dune", "Dune", "Frank Herbert"), book("manual", "Field Manual", "Anon", hasAudio = false)),
                authorCount = 7,
                durationHours = 12.5,
            ),
        )
        assertTrue(boundsOf(composeRule.activity.getString(R.string.library_stats)).top >= boundsOf("Field Manual").bottom)
        composeRule.onNodeWithText("2").assertExists()
        composeRule.onNodeWithText("7").assertExists()
        composeRule.onNodeWithText("12.5").assertExists()
    }

    @Test
    fun `an empty library shows no stats`() {
        showLibrary(HomeUiState(content = ScreenState.Empty).withLibrary())
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.library_stats)).assertDoesNotExist()
    }

    @Test
    fun `the library pill is as tall as the profile button`() {
        showLibrary(libraryOf(listOf(book("dune", "Dune", "Frank Herbert"))))
        val profile = profileButtonBounds()
        composeRule.onNodeWithText("Shelf").assertHeightIsEqualTo(profile.bottom - profile.top)
    }

    @Test
    fun `the profile button leads the header, where the settings button used to end it`() {
        var profileClicks = 0
        showLibrary(
            libraryOf(listOf(book("dune", "Dune", "Frank Herbert"))),
            onOpenProfile = { profileClicks++ },
        )
        assertTrue(profileButtonBounds().right <= boundsOf("Shelf").left)
        composeRule
            .onNodeWithContentDescription(composeRule.activity.getString(R.string.settings_icon_desc))
            .assertDoesNotExist()
        composeRule
            .onNodeWithContentDescription(composeRule.activity.getString(R.string.profile_icon_desc))
            .performClick()
        assertEquals(1, profileClicks)
    }

    @Test
    fun `while the library loads, the tab draws the books' shapes, with no empty copy`() {
        showLibrary(HomeUiState())
        val activity = composeRule.activity
        composeRule.onNodeWithContentDescription(activity.getString(R.string.catalog_loading)).assertExists()
        composeRule.onNodeWithText(activity.getString(R.string.home_no_books)).assertDoesNotExist()
        libraryView = LibraryView(asList = true)
        composeRule.onNodeWithContentDescription(activity.getString(R.string.catalog_loading)).assertExists()
    }

    @Test
    fun `offline, a library that never synced says so below the picker, the way to another library`() {
        showLibrary(
            HomeUiState(
                syncIndicator = SyncIndicator.Known(SyncStatus.Failed(CatalogError.CONNECTIVITY_UNAVAILABLE)),
                content = ScreenState.Error(CatalogError.CONNECTIVITY_UNAVAILABLE),
            ).withLibrary()
                .copy(libraries = listOf(LibraryUiModel("lib-1", "Shelf", true), LibraryUiModel("lib-2", "Attic", false))),
        )
        val activity = composeRule.activity
        composeRule.onNodeWithText(activity.getString(R.string.catalog_not_synced_title, "Shelf")).assertExists()
        composeRule.onNodeWithText(activity.getString(R.string.catalog_not_synced_offline)).assertExists()
        composeRule.onNodeWithText(activity.getString(R.string.catalog_choose_library)).assertDoesNotExist()
        assertTrue(boundsOf(activity.getString(R.string.catalog_not_synced_offline)).top > boundsOf("Shelf").bottom)
    }

    private fun profileButton() = composeRule.onNodeWithContentDescription(string(R.string.profile_icon_desc))

    private fun profileButtonBounds() = profileButton().getUnclippedBoundsInRoot()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun optionsButton() = composeRule.onNodeWithContentDescription(string(R.string.library_options))

    private fun boundsOf(text: String) = composeRule.onNodeWithText(text).getUnclippedBoundsInRoot()

    private fun twelveBooks() = (1..12).map { book("b$it", "Book $it", "Author $it") }

    private fun firstRowOfTiles(): List<DpRect> {
        val tiles = composeRule.onAllNodes(hasText("Book ", substring = true))
        val bounds = List(tiles.fetchSemanticsNodes().size) { tiles[it].getUnclippedBoundsInRoot() }
        val top = bounds.minOf { it.top }
        return bounds.filter { abs((it.top - top).value) < 1f }.sortedBy { it.left }
    }

    private fun plural(
        id: Int,
        count: Int,
    ): String = composeRule.activity.resources.getQuantityString(id, count, count)

    private fun syncedHoursAgo(hours: Int): HomeUiState =
        libraryOf(listOf(book("dune", "Dune", "Frank Herbert")))
            .copy(syncIndicator = SyncIndicator.Known(SyncStatus.Success(lastSyncedAtMillis = NOW - hours * HOUR_MILLIS)))

    private fun showLibrary(
        state: HomeUiState,
        onOpenAudiobook: (AudiobookUiModel) -> Unit = {},
        onOpenProfile: () -> Unit = {},
        onLibrarySelected: (String) -> Unit = {},
        availability: CatalogAvailability = CatalogAvailability(),
        onViewAction: (LibraryViewAction) -> Unit = {},
    ) = showLibrary({ state }, onOpenAudiobook, onOpenProfile, onLibrarySelected, { availability }, onViewAction)

    private fun showLibrary(
        state: () -> HomeUiState,
        onOpenAudiobook: (AudiobookUiModel) -> Unit = {},
        onOpenProfile: () -> Unit = {},
        onLibrarySelected: (String) -> Unit = {},
        availability: () -> CatalogAvailability = { CatalogAvailability() },
        onViewAction: (LibraryViewAction) -> Unit = {},
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "test-token",
                LocalCatalogAvailability provides availability(),
            ) {
                Library(
                    state = state().let { if (it.libraryView == LibraryView()) it.copy(libraryView = libraryView) else it },
                    onOpenAudiobook = onOpenAudiobook,
                    onOpenProfile = onOpenProfile,
                    onLibrarySelected = onLibrarySelected,
                    onViewAction = onViewAction,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Library(
        state: HomeUiState,
        onOpenAudiobook: (AudiobookUiModel) -> Unit = {},
        onOpenProfile: () -> Unit = {},
        onLibrarySelected: (String) -> Unit = {},
        onViewAction: (LibraryViewAction) -> Unit = {},
    ) = LibraryScreen(
        state = state,
        bottomBarPadding = 0.dp,
        nowMillis = NOW,
        onRefresh = {},
        onLibrarySelected = onLibrarySelected,
        onViewAction = onViewAction,
        onOpenProfile = onOpenProfile,
        onOpenAudiobook = onOpenAudiobook,
    )

    private fun libraryOf(
        books: List<AudiobookUiModel>,
        authorCount: Int? = null,
        durationHours: Double? = null,
    ): HomeUiState {
        val shelves = shelvesOf(books)
        return HomeUiState(
            content =
                ScreenState.Content(
                    shelves.copy(
                        authorCount = authorCount ?: shelves.authorCount,
                        durationHours = durationHours ?: shelves.durationHours,
                    ),
                ),
        ).withLibrary()
    }

    private fun HomeUiState.withLibrary(): HomeUiState =
        copy(
            libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
            selectedLibraryId = "lib-1",
            selectedLibraryName = "Shelf",
        )

    private fun book(
        id: String,
        title: String,
        author: String,
        hasAudio: Boolean = true,
    ) = AudiobookUiModel(
        id = id,
        libraryId = "lib-1",
        title = title,
        author = author,
        authorNames = listOf(author),
        coverUrl = "",
        durationInSeconds = if (hasAudio) 3_600L else 0L,
        durationLabel = if (hasAudio) "1h" else "0:00",
        progressSeconds = null,
        hasAudio = hasAudio,
    )

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val HOUR_MILLIS = 60 * 60 * 1000L
    }
}
