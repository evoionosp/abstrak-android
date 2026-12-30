package org.evoionosp.abstrak.presentation.home
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.testing.testListeningHistory
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.testing.horizontalScroll
import org.evoionosp.abstrak.presentation.testing.isHorizontallyScrollable
import org.evoionosp.abstrak.presentation.ui.catalog.BookGroupUiModel
import org.evoionosp.abstrak.presentation.ui.catalog.CatalogAvailability
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryShelves
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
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
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a long name keeps the greeting on one ellipsized line`() {
        val name = "Maximilian".repeat(6)
        composeRule.setContent {
            HomeScreen(
                state = HomeUiState(username = name),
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
        val greeting = textLayoutResult("Hi, $name")
        assertEquals(1, greeting.lineCount)
        assertTrue(greeting.isLineEllipsized(0))
    }

    @Test
    fun `the sync status icon follows the greeting and opens the sync sheet`() {
        val offlineModeChanges = mutableListOf<Boolean>()
        showHome(syncedHoursAgo(3), onOfflineModeChange = { offlineModeChanges += it })
        val status = plural(R.plurals.library_sync_hours_ago, 3)
        val icon = composeRule.onNodeWithContentDescription(string(R.string.library_sync_status_desc, status))
        val greeting = composeRule.onNodeWithText("Hi, demo").getUnclippedBoundsInRoot()
        val iconBounds = icon.getUnclippedBoundsInRoot()
        assertTrue(iconBounds.left >= greeting.right - 1.dp && iconBounds.left <= greeting.right + 16.dp)
        icon.performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(string(R.string.library_sync_offline_mode)).performClick()
        assertEquals(listOf(true), offlineModeChanges)
    }

    @Test
    fun `offline the sync status icon says so`() {
        showHome(syncedHoursAgo(3), availability = CatalogAvailability(isOnline = false))
        val offline = string(R.string.library_sync_offline_label, plural(R.plurals.library_sync_hours_ago, 3))
        composeRule.onNodeWithContentDescription(string(R.string.library_sync_status_desc, offline)).assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h2000dp")
    fun `below Discover, a card says how much was listened to this week and opens the stats`() {
        var opened = 0
        val today = Instant.ofEpochMilli(NOW).atZone(ZoneId.systemDefault()).toLocalDate()
        var state by mutableStateOf(content(shelvesOf(books = listOf(book("b0", "Dune")))))
        showHome({ state }, onOpenStats = { opened++ })
        composeRule.onNodeWithText("Your Stats").assertDoesNotExist()
        state = state.copy(listening = testListeningHistory(today to 84L, today.minusDays(6) to 476L, today.minusDays(7) to 30L))
        composeRule.waitForIdle()
        val card = composeRule.onNode(hasClickAction() and hasText("Your Stats") and hasText("in the last 7 days"))
        card.assert(hasText("560 min") and hasContentDescription("560 minutes"))
        assertTrue(card.getUnclippedBoundsInRoot().top > composeRule.onNodeWithText("Discover").getUnclippedBoundsInRoot().bottom)
        card.performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `before the network is read there is no sync status icon`() {
        showHome(syncedHoursAgo(3), availability = CatalogAvailability.Unknown)
        composeRule.onNodeWithText("Hi, demo").assertExists()
        composeRule.onNode(hasContentDescription(string(R.string.library_sync_status_desc, ""), substring = true)).assertDoesNotExist()
    }

    @Test
    fun `without a library there is no sync status icon`() {
        showHome(HomeUiState(username = "demo"))
        composeRule.onNodeWithText("Hi, demo").assertExists()
        composeRule
            .onNodeWithContentDescription(string(R.string.library_sync_status_desc, string(R.string.library_sync_never)))
            .assertDoesNotExist()
    }

    @Test
    fun `while the library loads, Home draws its shelves' shapes, read as one label, with no empty copy or cloud`() {
        showHome(HomeUiState(username = "demo"))
        composeRule.onNodeWithContentDescription(string(R.string.catalog_loading)).assertExists()
        listOf(R.string.home_continue_empty, R.string.home_no_libraries, R.string.home_no_books).forEach {
            composeRule.onNodeWithText(string(it)).assertDoesNotExist()
        }
        composeRule.onNode(hasContentDescription(string(R.string.library_sync_status_desc, ""), substring = true)).assertDoesNotExist()
    }

    @Test
    fun `a finished sync that found nothing says whether it found no library or no book`() {
        var state by mutableStateOf(HomeUiState(content = ScreenState.Empty))
        showHome({ state })
        composeRule.onNodeWithText(string(R.string.home_no_libraries)).assertExists()
        state = HomeUiState(libraries = LIBRARIES, selectedLibraryId = "lib-1", selectedLibraryName = "Shelf", content = ScreenState.Empty)
        composeRule.onNodeWithText(string(R.string.home_no_books)).assertExists()
        composeRule.onNodeWithText(string(R.string.home_no_libraries)).assertDoesNotExist()
    }

    @Test
    fun `offline, a library that never synced says so, and another library can be chosen`() {
        val selected = mutableListOf<String>()
        showHome({ notSynced(CatalogError.CONNECTIVITY_UNAVAILABLE) }, onLibrarySelected = { selected += it })
        composeRule.onNodeWithText(string(R.string.catalog_not_synced_title, "Shelf")).assertExists()
        composeRule.onNodeWithText(string(R.string.catalog_not_synced_offline)).assertExists()
        composeRule.onNodeWithContentDescription(string(R.string.catalog_loading)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.catalog_choose_library)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Attic").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("lib-2"), selected)
    }

    @Test
    fun `a library that never synced says what would sync it, offline mode off or another try`() {
        var state by mutableStateOf(notSynced(CatalogError.CONNECTIVITY_UNAVAILABLE).copy(isOfflineMode = true))
        showHome({ state })
        composeRule.onNodeWithText(string(R.string.catalog_not_synced_offline_mode)).assertExists()
        state = notSynced(CatalogError.NETWORK)
        composeRule.onNodeWithText(string(R.string.catalog_not_synced_failed)).assertExists()
    }

    @Test
    fun `with one library there is no other to choose`() {
        showHome({ notSynced(CatalogError.CONNECTIVITY_UNAVAILABLE).copy(libraries = LIBRARIES.take(1)) })
        composeRule.onNodeWithText(string(R.string.catalog_not_synced_title, "Shelf")).assertExists()
        composeRule.onNodeWithText(string(R.string.catalog_choose_library)).assertDoesNotExist()
    }

    private fun notSynced(reason: CatalogError) =
        HomeUiState(
            libraries = LIBRARIES,
            selectedLibraryId = "lib-1",
            selectedLibraryName = "Shelf",
            syncIndicator = SyncIndicator.Known(SyncStatus.Failed(reason)),
            content = ScreenState.Error(reason),
        )

    private fun showHome(
        state: HomeUiState,
        onOfflineModeChange: (Boolean) -> Unit = {},
        availability: CatalogAvailability = CatalogAvailability(),
    ) = showHome({ state }, onOfflineModeChange, availability)

    private fun showHome(
        state: () -> HomeUiState,
        onOfflineModeChange: (Boolean) -> Unit = {},
        availability: CatalogAvailability = CatalogAvailability(),
        onLibrarySelected: (String) -> Unit = {},
        onOpenStats: () -> Unit = {},
    ) {
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAccessToken provides "",
                LocalCatalogAvailability provides availability,
            ) {
                HomeScreen(
                    state = state(),
                    bottomBarPadding = 0.dp,
                    nowMillis = NOW,
                    onRefresh = {},
                    onOfflineModeChange = onOfflineModeChange,
                    onOpenProfile = {},
                    onOpenAudiobook = {},
                    onPlayAudiobook = {},
                    onLibrarySelected = onLibrarySelected,
                    onOpenStats = onOpenStats,
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun syncedHoursAgo(hours: Int) =
        HomeUiState(
            username = "demo",
            libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
            syncIndicator = SyncIndicator.Known(SyncStatus.Success(lastSyncedAtMillis = NOW - hours * 3_600_000L)),
        )

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(id, *args)

    private fun plural(
        id: Int,
        count: Int,
    ): String = composeRule.activity.resources.getQuantityString(id, count, count)

    @Test
    fun `a Continue Listening book plays and opens the full player`() {
        val book = continueListeningBook(title = "Dune Messiah")
        val viewModel = mockk<HomeViewModel>(relaxed = true)
        every { viewModel.uiState } returns
            MutableStateFlow(
                HomeUiState(
                    libraries = listOf(LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true)),
                    content = ScreenState.Content(shelvesOf(continueListening = listOf(book))),
                ),
            )
        every { viewModel.events } returns MutableSharedFlow()
        var playerOpened = 0
        composeRule.setContent {
            CompositionLocalProvider(
                LocalSnackbarController provides SnackbarController(),
                LocalAccessToken provides "",
            ) {
                HomeRoute(
                    onOpenProfile = {},
                    onSessionExpired = {},
                    onOpenAudiobook = {},
                    onOpenPlayer = { playerOpened++ },
                    onOpenStats = {},
                    bottomBarPadding = 0.dp,
                    viewModel = viewModel,
                )
            }
        }
        composeRule.onNodeWithText("Dune Messiah").performClick()
        verify { viewModel.playAudiobook(book) }
        assertEquals(1, playerOpened)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun `Recently Added and Discover show every book's author under its title, started or not`() {
        val books = listOf(book("b0", "Dune", started = true), book("b1", "Emma"), book("b2", "Ubik", started = true), book("b3", "Kim"))
        showHome(content(shelvesOf(books = books)))
        books.forEach { book ->
            val cards = cardTexts(book.title)
            assertEquals("${book.title} in Recently Added and Discover", 2, cards.size)
            cards.forEach { assertEquals(listOf(book.title, book.author), it) }
        }
        composeRule.onAllNodesWithText("left", substring = true).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun `with no book left to discover, Home shows no Discover section`() {
        val books = listOf(book("b0", "Dune", started = true), book("b1", "Emma", started = true))
        showHome(content(shelvesOf(books = books, continueListening = books).copy(discover = emptyList())))
        composeRule.onNodeWithText(string(R.string.home_recently_added)).assertIsDisplayed()
        composeRule.onAllNodesWithText(string(R.string.home_discover)).assertCountEquals(0)
        books.forEach { assertEquals("${it.title} on two shelves", 2, cardTexts(it.title).size) }
    }

    @Test
    fun `an ebook-only library shows no Recently Added section`() {
        val ebook = book("b0", "Emma").copy(hasAudio = false, durationInSeconds = null, durationLabel = "")
        showHome(content(shelvesOf(books = listOf(ebook)).copy(recentlyAdded = emptyList(), discover = emptyList())))
        composeRule.onNodeWithText(string(R.string.home_continue_listening)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.home_recently_added)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h1200dp")
    fun `Continue Listening shows every book's time left under its title, and no other shelf does`() {
        val started = listOf(book("b0", "Dune", started = true), book("b1", "Ubik", started = true), book("b2", "Kim", started = true))
        showHome(content(shelvesOf(books = started, continueListening = started)))
        started.forEach { book ->
            // in order: Continue Listening, Recently Added, Discover
            val expected =
                listOf(
                    listOf(book.title, "50m left"),
                    listOf(book.title, book.author),
                    listOf(book.title, book.author),
                )
            assertEquals(expected, cardTexts(book.title))
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun `switching library starts every shelf at its beginning`() {
        var state by mutableStateOf(library("lib-1"))
        showHome({ state })
        repeat(SHELVES) { shelf(it).performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(900f, 0f) } }
        composeRule.waitForIdle()
        repeat(SHELVES) { assertTrue("Shelf $it scrolled", shelf(it).horizontalScroll() > 0f) }

        state = library("lib-2")
        composeRule.waitForIdle()

        repeat(SHELVES) { assertEquals("Shelf $it", 0f, shelf(it).horizontalScroll(), 0f) }
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp")
    fun `coming back from a book keeps every shelf where it was`() {
        lateinit var navController: NavHostController
        composeRule.setContent {
            val controller = rememberNavController()
            navController = controller
            CompositionLocalProvider(LocalAccessToken provides "") {
                NavHost(navController = controller, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            state = library("lib-1"),
                            bottomBarPadding = 0.dp,
                            nowMillis = NOW,
                            onRefresh = {},
                            onOfflineModeChange = {},
                            onOpenProfile = {},
                            onOpenAudiobook = { controller.navigate("book") },
                            onPlayAudiobook = { controller.navigate("book") },
                            onLibrarySelected = {},
                            onOpenStats = {},
                        )
                    }
                    composable("book") { Text("A book") }
                }
            }
        }
        composeRule.waitForIdle()
        repeat(SHELVES) { shelf(it).performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(300f * (it + 1), 0f) } }
        composeRule.waitForIdle()
        val scrolled = List(SHELVES) { shelf(it).horizontalScroll() }
        assertTrue("The shelves scrolled: $scrolled", scrolled.all { it > 0f })

        composeRule.runOnUiThread { navController.navigate("book") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("A book").assertIsDisplayed()
        composeRule.runOnUiThread { navController.popBackStack() }
        composeRule.waitForIdle()

        assertEquals(scrolled, List(SHELVES) { shelf(it).horizontalScroll() })
    }

    /** What TalkBack reads of each card titled [title], from the top of the screen down. */
    private fun cardTexts(title: String) =
        composeRule
            .onAllNodes(hasClickAction() and hasText(title))
            .fetchSemanticsNodes()
            .sortedBy { it.boundsInRoot.top }
            .map { node -> node.config[SemanticsProperties.Text].map { it.text } }

    /** In order: Continue Listening, Recently Added, Discover. */
    private fun shelf(index: Int) = composeRule.onAllNodes(isHorizontallyScrollable)[index]

    private fun content(shelves: LibraryShelves) =
        HomeUiState(
            libraries = LIBRARIES,
            selectedLibraryId = "lib-1",
            selectedLibraryName = "Shelf",
            content = ScreenState.Content(shelves),
        )

    /** [libraryId] selected, with a dozen books on every shelf, started ones on Continue Listening. */
    private fun library(libraryId: String): HomeUiState {
        val books = List(12) { book("$libraryId-$it", "$libraryId book $it") }
        return HomeUiState(
            libraries = LIBRARIES,
            selectedLibraryId = libraryId,
            selectedLibraryName = LIBRARIES.first { it.id == libraryId }.name,
            content =
                ScreenState.Content(
                    shelvesOf(books = books, continueListening = books.map { it.copy(progressSeconds = 600.0, minutesLeft = 60L) }),
                ),
        )
    }

    private fun book(
        id: String,
        title: String,
        started: Boolean = false,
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

    private fun continueListeningBook(title: String) =
        AudiobookUiModel(
            id = "book-1",
            libraryId = "lib-1",
            title = title,
            author = "Frank Herbert",
            authorNames = listOf("Frank Herbert"),
            coverUrl = "",
            durationInSeconds = 3_600L,
            durationLabel = "1h",
            progressSeconds = 600.0,
            minutesLeft = 50L,
        )

    private fun textLayoutResult(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        composeRule
            .onNodeWithText(text)
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action
            ?.invoke(results)
        return results.first()
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val SHELVES = 3
        val LIBRARIES =
            listOf(
                LibraryUiModel(id = "lib-1", name = "Shelf", isSelected = true),
                LibraryUiModel(id = "lib-2", name = "Attic", isSelected = false),
            )
    }
}

private fun ungrouped(books: List<AudiobookUiModel>) = listOf(BookGroupUiModel(series = null, books)).filter { it.books.isNotEmpty() }

/** Shelves made of [books], with [continueListening] on its own shelf. */
internal fun shelvesOf(
    books: List<AudiobookUiModel> = emptyList(),
    continueListening: List<AudiobookUiModel> = emptyList(),
) = LibraryShelves(
    audiobooks = ungrouped(books.filter { it.hasAudio }),
    ebooks = ungrouped(books.filterNot { it.hasAudio }),
    continueListening = continueListening,
    recentlyAdded = books,
    discover = books,
    bookCount = books.size,
    authorCount = books.flatMap { it.authorNames }.distinct().size,
    durationHours = books.sumOf { it.durationInSeconds ?: 0L } / 3600.0,
)
