package org.evoionosp.abstrak.presentation.ui.names

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.playback.PlaybackState
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsScreen
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.bookdetails.BookInfo
import org.evoionosp.abstrak.presentation.bookdetails.DetailsState
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.downloads.DownloadedBookStatus
import org.evoionosp.abstrak.presentation.downloads.DownloadedBookUiModel
import org.evoionosp.abstrak.presentation.downloads.DownloadsRoute
import org.evoionosp.abstrak.presentation.downloads.DownloadsUiState
import org.evoionosp.abstrak.presentation.downloads.DownloadsViewModel
import org.evoionosp.abstrak.presentation.downloads.PendingDownloadsDelete
import org.evoionosp.abstrak.presentation.downloads.components.DownloadedBookRow
import org.evoionosp.abstrak.presentation.library.components.LibraryPicker
import org.evoionosp.abstrak.presentation.player.MiniPlayer
import org.evoionosp.abstrak.presentation.player.NowPlayingScreen
import org.evoionosp.abstrak.presentation.player.chapterTitle
import org.evoionosp.abstrak.presentation.player.nowPlayingUiState
import org.evoionosp.abstrak.presentation.search.SearchResultUiModel
import org.evoionosp.abstrak.presentation.search.SearchResults
import org.evoionosp.abstrak.presentation.search.SearchScreen
import org.evoionosp.abstrak.presentation.search.SearchUiState
import org.evoionosp.abstrak.presentation.settings.StorageDownloadsRoute
import org.evoionosp.abstrak.presentation.settings.StorageDownloadsUiState
import org.evoionosp.abstrak.presentation.settings.StorageDownloadsViewModel
import org.evoionosp.abstrak.presentation.ui.book.PlayFrom
import org.evoionosp.abstrak.presentation.ui.book.PlayFromDialog
import org.evoionosp.abstrak.presentation.ui.catalog.AudiobookGridCard
import org.evoionosp.abstrak.presentation.ui.catalog.CardSubtitle
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryNotSynced
import org.evoionosp.abstrak.presentation.ui.catalog.LibraryPickerSheet
import org.evoionosp.abstrak.presentation.ui.chapter.ChaptersSheet
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTarget
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTargetDialog
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.model.toUiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A book, a chapter and a library the server has no name for, wherever the app names one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ShownNamesTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val nameless = Audiobook("item-1", "lib-1", null, null, "", null, durationInSeconds = 1_200L)
    private val library = AudiobookLibrary("lib-1", name = null, isSelected = true).toUiModel()
    private val chapters = listOf(AudiobookChapter("Prologue", 0L, 600L), AudiobookChapter(null, 600L, 1_200L))
    private val nowPlaying =
        nowPlayingUiState(
            PlaybackState(audiobook = nameless, currentBookPositionSeconds = 700.0),
            totalSeconds = 1_200.0,
            chapters = chapters,
            positionCalculator = PlaybackPositionCalculator(),
        )

    @Test
    fun `cards and rows say the book has no title and no author`() {
        show {
            Column {
                AudiobookGridCard(audiobook = nameless.toUiModel(), subtitle = CardSubtitle.Author, onClick = {})
                DownloadedBookRow(
                    book = DownloadedBookUiModel(nameless.toUiModel(), sizeBytes = 0L, DownloadedBookStatus.DOWNLOADED, null),
                    selectionMode = false,
                    selected = false,
                    onClick = {},
                    onLongClick = {},
                    onDelete = {},
                )
            }
        }
        assertEquals(listOf("Untitled", "Unknown Author"), texts().take(2))
        assertEquals(listOf("Untitled", "Unknown Author"), texts().drop(2).take(2))
        composeRule.onNodeWithContentDescription(string(R.string.downloads_more_options, "Untitled")).assertExists()
    }

    @Test
    fun `Book Details titles its page so, and credits no one`() {
        show {
            BookDetailsScreen(
                state = BookDetailsUiState(audiobook = nameless, chapters = chapters, details = DetailsState.LOADED),
                onBackClick = {},
                onAction = {},
                themeFromCover = false,
            )
        }
        composeRule.onNodeWithText("Untitled").assertExists()
        composeRule.onNodeWithText("Unknown Author").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `scrolled past its headline, Book Details' bar has the title the headline had`() {
        val about = BookInfo(description = "A long tale. ".repeat(400))
        show {
            BookDetailsScreen(
                state = BookDetailsUiState(audiobook = nameless, info = about, details = DetailsState.LOADED),
                onBackClick = {},
                onAction = {},
                themeFromCover = false,
            )
        }
        val page = composeRule.onNode(hasScrollToIndexAction())
        val showMore = string(R.string.book_details_show_more)
        page.performScrollToNode(hasText(showMore))
        composeRule.onNodeWithText(showMore).performClick()
        page.performTouchInput { repeat(3) { swipeUp() } }
        composeRule.onNode(hasText("Untitled") and hasAnyAncestor(hasScrollToIndexAction())).assertDoesNotExist()
        composeRule.onNodeWithText("Untitled").assertIsDisplayed()
    }

    @Test
    fun `the mini player and Now Playing name the book, and the chapter by its number`() {
        show {
            Column {
                MiniPlayer(
                    audiobook = nameless,
                    chapterTitle = nowPlaying.chapterTitle(),
                    isPlaying = false,
                    isLoading = false,
                    skipBackwardSeconds = 15,
                    skipForwardSeconds = 30,
                    onAction = {},
                )
                NowPlayingScreen(nameless, nowPlaying, onAction = {}, onOpenSheet = {}, onMinimize = {}, onOpenBookDetails = {})
            }
        }
        val texts = texts()
        assertEquals(listOf("Chapter 2", "Untitled - Unknown Author"), texts.take(2))
        assertEquals(1, texts.drop(2).count { it == "Untitled" })
        assertEquals(1, texts.drop(2).count { it == "Unknown Author" })
        assertEquals(1, texts.drop(2).count { it == "Chapter 2" })
    }

    @Test
    fun `with no chapter to be in, there's none to name`() {
        var title: String? = "not read"
        show { title = nowPlaying.copy(chapters = emptyList(), currentChapterIndex = -1).chapterTitle() }
        assertNull(title)
    }

    @Test
    fun `the chapters sheet numbers a chapter without a title by its place in the book`() {
        show {
            ChaptersSheet(
                chapters = chapters,
                currentChapterIndex = 0,
                positionSeconds = 0.0,
                totalSeconds = 1_200.0,
                isPlaying = false,
                chapterDownloads = emptyList(),
                onChapterClick = {},
                onDownloadAction = {},
                onDismiss = {},
            )
        }
        composeRule.onNodeWithText("Prologue").assertExists()
        composeRule.onNodeWithText("Chapter 2").assertExists()
    }

    @Test
    fun `playing from a chapter without a title asks by its number`() {
        show { PlayFromDialog(PlayFrom.Chapter("item-1", chapters[1], index = 1), onConfirm = {}, onDismiss = {}) }
        composeRule.onNodeWithText(string(R.string.play_from_title, "Chapter 2")).assertExists()
    }

    @Test
    fun `deleting a chapter's download asks by its number`() {
        show { DeleteDownloadTargetDialog(DeleteDownloadTarget.Chapter(1, null, 0L), onConfirm = {}, onDismiss = {}) }
        composeRule.onNodeWithText("Chapter 2", substring = true).assertExists()
    }

    @Test
    fun `deleting a book's downloads says it has no title`() {
        show { DeleteDownloadTargetDialog(DeleteDownloadTarget.Book(null, 0L), onConfirm = {}, onDismiss = {}) }
        composeRule.onNodeWithText("Untitled", substring = true).assertExists()
    }

    @Test
    fun `the Downloads tab and the storage page ask before deleting by the title they show`() {
        val downloads = mockk<DownloadsViewModel>(relaxed = true)
        every { downloads.uiState } returns
            MutableStateFlow(DownloadsUiState(pendingDelete = PendingDownloadsDelete(titles = listOf(null), bytes = 0L)))
        val storage = mockk<StorageDownloadsViewModel>(relaxed = true)
        every { storage.uiState } returns
            MutableStateFlow(StorageDownloadsUiState(downloadedBookTitles = listOf(null), showClearAllDialog = true))
        show {
            DownloadsRoute(onOpenStorageSettings = {}, onOpenAudiobook = {}, bottomBarPadding = 0.dp, viewModel = downloads)
            StorageDownloadsRoute(onBackClick = {}, viewModel = storage)
        }
        val question = string(R.string.delete_download_message, "Untitled", "").substringBefore("\n")
        composeRule.onAllNodesWithText(question, substring = true).assertCountEquals(2)
    }

    @Test
    fun `a library without a name is the library, and with none picked the picker names none`() {
        show {
            Column {
                for (selected in listOf(library.id, null)) {
                    LibraryPicker(
                        libraries = listOf(library),
                        selectedLibraryId = selected,
                        selectedLibraryName = null,
                        hasBooks = true,
                        onLibrarySelected = {},
                        onOpenOptions = {},
                    )
                }
            }
        }
        assertEquals(listOf("Library"), texts().filter { it.isNotEmpty() })
    }

    @Test
    fun `the sheet of libraries and a search result name it the same`() {
        val found = SearchResults.Found(listOf(SearchResultUiModel(nameless.toUiModel(), libraryName = null)))
        show {
            SearchScreen(SearchUiState(results = found), TextFieldState("dune"), 0.dp, onOpenSettings = {}, onOpenAudiobook = {})
            LibraryPickerSheet(listOf(library), selectedLibraryId = null, onLibrarySelected = {}, onDismiss = {})
        }
        composeRule.onAllNodesWithText("Library", useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun `a library without a name that hasn't synced says so, and with no library it couldn't load says that`() {
        show {
            Column {
                for (selected in listOf(library.id, null)) {
                    LibraryNotSynced(
                        libraryName = null,
                        reason = CatalogError.CONNECTIVITY_UNAVAILABLE,
                        isOfflineMode = false,
                        libraries = listOf(library),
                        selectedLibraryId = selected,
                        onLibrarySelected = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText(string(R.string.catalog_not_synced_title, "Library")).assertExists()
        composeRule.onNodeWithText(string(R.string.startup_catalog_error_title)).assertExists()
    }

    private fun show(content: @Composable () -> Unit) {
        composeRule.setContent {
            CompositionLocalProvider(LocalSnackbarController provides SnackbarController()) { AbstrakTheme { content() } }
        }
        composeRule.waitForIdle()
    }

    /** Every text on screen, in reading order. */
    private fun texts(): List<String> =
        composeRule
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            .map { it.text }

    private fun string(
        id: Int,
        vararg args: Any,
    ): String = composeRule.activity.getString(id, *args)
}
