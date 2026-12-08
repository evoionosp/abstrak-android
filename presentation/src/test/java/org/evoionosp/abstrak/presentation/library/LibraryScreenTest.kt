package org.evoionosp.abstrak.presentation.library
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.home.HomeUiState
import org.evoionosp.abstrak.presentation.home.shelvesOf
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private var isGridView by mutableStateOf(true)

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
    fun `audiobooks and ebooks show in their own sections`() {
        val opened = mutableListOf<String>()
        showLibrary(
            libraryOf(
                listOf(book("dune", "Dune", "Frank Herbert"), book("manual", "Field Manual", "Anon", hasAudio = false)),
            ),
            onOpenAudiobook = { opened += it.id },
        )
        val audiobooksHeader = boundsOf(composeRule.activity.getString(R.string.library_audiobooks))
        composeRule.onNodeWithText(plural(R.plurals.library_audiobooks_count, 1)).assertExists()
        val booksHeader = boundsOf(plural(R.plurals.library_books_count, 1))
        assertTrue(boundsOf("Dune").top > audiobooksHeader.bottom)
        assertTrue(booksHeader.top > boundsOf("Dune").bottom)
        assertTrue(boundsOf("Field Manual").top > booksHeader.bottom)
        composeRule.onNodeWithText("Field Manual").performClick()
        assertEquals(listOf("manual"), opened)
    }

    @Test
    fun `a library of only ebooks shows the books section with the layout toggle`() {
        showLibrary(libraryOf(listOf(book("manual", "Field Manual", "Anon", hasAudio = false))))
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.library_audiobooks)).assertDoesNotExist()
        composeRule.onNodeWithText(plural(R.plurals.library_books_count, 1)).assertExists()
        composeRule
            .onNodeWithContentDescription(composeRule.activity.getString(R.string.library_show_list))
            .assertExists()
    }

    @Test
    fun `in the list an ebook reads Ebook in place of a duration`() {
        isGridView = false
        showLibrary(libraryOf(listOf(book("manual", "Field Manual", "Anon", hasAudio = false))))
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.catalog_ebook)).assertExists()
        composeRule.onNodeWithText("0:00").assertDoesNotExist()
    }

    @Test
    fun `switching between tiles and list keeps the books header in place`() {
        showLibrary(libraryOf((1..6).map { book("b$it", "Book $it", "Author $it") }))
        val header = composeRule.activity.getString(R.string.library_audiobooks)
        val tilesTop = composeRule.onNodeWithText(header).getUnclippedBoundsInRoot().top
        isGridView = false
        composeRule.waitForIdle()
        val listTop = composeRule.onNodeWithText(header).getUnclippedBoundsInRoot().top
        assertEquals(tilesTop, listTop)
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
        isGridView = false
        showLibrary(libraryOf(twelveBooks()))
        val first = boundsOf("Book 1")
        val second = boundsOf("Book 2")
        assertTrue(second.top >= first.bottom)
        assertEquals((891 - 32).toFloat(), (first.right - first.left).value, 1f)
    }

    @Test
    fun `the sync chip sits centered between the header and the books`() {
        showLibrary(syncedHoursAgo(3))
        val chip = composeRule.onNodeWithText(plural(R.plurals.library_sync_hours_ago, 3)).getUnclippedBoundsInRoot()
        assertTrue(chip.top >= profileButtonBounds().bottom)
        val booksHeader = composeRule.activity.getString(R.string.library_audiobooks)
        assertTrue(chip.bottom <= composeRule.onNodeWithText(booksHeader).getUnclippedBoundsInRoot().top)
        val root = composeRule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(((root.left + root.right) / 2).value, ((chip.left + chip.right) / 2).value, 1f)
    }

    @Test
    fun `in offline mode the chip says so`() {
        showLibrary(
            syncedHoursAgo(3).copy(isOfflineMode = true),
            availability = CatalogAvailability(isOnline = false, isOfflineMode = true),
        )
        val status = plural(R.plurals.library_sync_hours_ago, 3)
        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.library_sync_offline_label, status))
            .assertExists()
    }

    @Test
    fun `without a network a recent sync reads offline rather than synced`() {
        showLibrary(syncedHoursAgo(3), availability = CatalogAvailability(isOnline = false))
        val status = plural(R.plurals.library_sync_hours_ago, 3)
        composeRule
            .onNodeWithText(composeRule.activity.getString(R.string.library_sync_offline_label, status))
            .assertExists()
        composeRule.onNodeWithText(status).assertDoesNotExist()
    }

    @Test
    fun `tapping the sync chip opens the sync sheet, whose switch turns offline mode on`() {
        val offlineModeChanges = mutableListOf<Boolean>()
        showLibrary(syncedHoursAgo(3), onOfflineModeChange = { offlineModeChanges += it })
        val offlineMode = composeRule.activity.getString(R.string.library_sync_offline_mode)
        composeRule.onNodeWithText(offlineMode).assertDoesNotExist()
        composeRule.onNodeWithText(plural(R.plurals.library_sync_hours_ago, 3)).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(plural(R.plurals.library_sync_hours_ago, 3)).assertCountEquals(2)
        composeRule.onNodeWithText(offlineMode).assertIsOff().performClick()
        assertEquals(listOf(true), offlineModeChanges)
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
    fun `while the library loads, the tab draws the books' shapes, with no count, no empty copy and no cloud`() {
        showLibrary(HomeUiState())
        val activity = composeRule.activity
        composeRule.onNodeWithContentDescription(activity.getString(R.string.catalog_loading)).assertExists()
        composeRule
            .onNodeWithText(activity.resources.getQuantityString(R.plurals.library_audiobooks_count, 0, 0))
            .assertDoesNotExist()
        composeRule.onNodeWithText(activity.getString(R.string.home_no_books)).assertDoesNotExist()
        composeRule.onNodeWithText(activity.getString(R.string.library_sync_never)).assertDoesNotExist()
        isGridView = false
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

    private fun profileButtonBounds() =
        composeRule
            .onNodeWithContentDescription(composeRule.activity.getString(R.string.profile_icon_desc))
            .getUnclippedBoundsInRoot()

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
        onOfflineModeChange: (Boolean) -> Unit = {},
        onOpenProfile: () -> Unit = {},
        onLibrarySelected: (String) -> Unit = {},
        availability: CatalogAvailability = CatalogAvailability(),
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "test-token",
                LocalCatalogAvailability provides availability,
            ) {
                LibraryScreen(
                    state = state,
                    isGridView = isGridView,
                    bottomBarPadding = 0.dp,
                    nowMillis = NOW,
                    onRefresh = {},
                    onLibrarySelected = onLibrarySelected,
                    onToggleLayout = {},
                    onOfflineModeChange = onOfflineModeChange,
                    onOpenProfile = onOpenProfile,
                    onOpenAudiobook = onOpenAudiobook,
                )
            }
        }
        composeRule.waitForIdle()
    }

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
