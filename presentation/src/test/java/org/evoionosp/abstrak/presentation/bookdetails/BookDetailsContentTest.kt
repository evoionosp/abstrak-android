package org.evoionosp.abstrak.presentation.bookdetails

import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import coil.Coil
import coil.ImageLoader
import kotlin.math.abs
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.components.BookAbout
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction
import org.evoionosp.abstrak.presentation.ui.download.DownloadButtonStatus
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState
import org.evoionosp.abstrak.presentation.ui.format.formatStorageSize
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.newCoverArtInterceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class BookDetailsContentTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val actions = mutableListOf<BookDetailsAction>()
    private val book =
        Audiobook(
            id = "book-1",
            libraryId = "lib-1",
            title = "Aesop's Fables, Volume 07",
            author = "Aesop",
            coverUrl = "",
            series = null,
            durationInSeconds = 300L,
        )
    private val chapters =
        listOf(
            AudiobookChapter(title = "The Cock and The Jewel", startInSeconds = 0, endInSeconds = 100),
            AudiobookChapter(title = "The Wolf and The Shepherd", startInSeconds = 100, endInSeconds = 200),
            AudiobookChapter(title = "The Farmer and The Stork", startInSeconds = 200, endInSeconds = 300),
        )

    private fun state(
        progressSeconds: Double = 0.0,
        isFinished: Boolean = false,
        bookDownload: DownloadUiState = DownloadUiState(),
        bookmarks: List<Bookmark> = emptyList(),
        info: BookInfo = BookInfo(),
    ) = BookDetailsUiState(
        audiobook = book,
        info = info,
        chapters = chapters,
        bookmarks = bookmarks,
        progressSeconds = progressSeconds,
        isFinished = isFinished,
        currentChapterIndex = if (progressSeconds > 0) (progressSeconds / 100).toInt() else -1,
        totalSeconds = 300.0,
        chapterDownloads = chapters.map { DownloadUiState() },
        bookDownload = bookDownload,
    )

    private var shown by mutableStateOf<BookDetailsUiState?>(null)
    private var coverTheme by mutableStateOf(true)
    private var openSheet by mutableStateOf(BookSheet.NONE)
    private var appPrimary = Color.Unspecified

    /** Covers drawn the app's way (a generated cover for a book without one), as the app sets up Coil. */
    @Before
    fun setUpImages() {
        Coil.setImageLoader(ImageLoader.Builder(composeRule.activity).components { add(newCoverArtInterceptor()) }.build())
    }

    @After
    fun tearDownImages() {
        Coil.reset()
    }

    /**
     * Shows [state], the first time setting up the screen and after that changing what it shows,
     * and waits for the page to be ready (its loading indicator gone).
     */
    private fun show(
        state: BookDetailsUiState,
        themeFromCover: Boolean = true,
    ) {
        val first = shown == null
        shown = state
        coverTheme = themeFromCover
        if (first) {
            composeRule.setContent {
                CompositionLocalProvider(LocalAccessToken provides "") {
                    AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                        appPrimary = MaterialTheme.colorScheme.primary
                        shown?.let {
                            BookDetailsScreen(
                                state = it,
                                onBackClick = {},
                                onAction = { action ->
                                    actions += action
                                    // the sheet opens and closes as the route has it
                                    if (action is BookDetailsAction.OpenSheet) openSheet = action.sheet
                                },
                                themeFromCover = coverTheme,
                                openSheet = openSheet,
                            )
                        }
                    }
                }
            }
        }
        val loading = string(R.string.loading)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithContentDescription(loading).fetchSemanticsNodes().isEmpty()
        }
        composeRule.waitForIdle()
    }

    private val page get() = composeRule.onNode(hasScrollToIndexAction())

    private fun string(
        id: Int,
        vararg args: Any,
    ) = composeRule.activity.getString(id, *args)

    /** The play button's color, sampled inside its rounded start, clear of its icon. */
    private fun playButtonColor(): Color {
        val image = composeRule.onNodeWithText(string(R.string.play)).captureToImage().toPixelMap()
        val density = composeRule.density.density
        return image[(12 * density).toInt(), image.height / 2]
    }

    private fun Color.isCloseTo(other: Color) =
        abs(red - other.red) < 0.02f && abs(green - other.green) < 0.02f && abs(blue - other.blue) < 0.02f

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `with the book cover theme off the page keeps the app's colors, on it takes the cover's`() {
        show(state(), themeFromCover = false)
        assertTrue("expected the app's primary ${playButtonColor()} vs $appPrimary", playButtonColor().isCloseTo(appPrimary))
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `with the book cover theme on the page takes the cover's colors`() {
        show(state(), themeFromCover = true)
        assertTrue("expected the cover's colors, got the app's $appPrimary", !playButtonColor().isCloseTo(appPrimary))
    }

    @Test
    fun `the play button continues from the listener's place`() {
        show(state(progressSeconds = 150.0))
        composeRule.onNodeWithText(string(R.string.book_details_continue_from, "2:30")).performClick()
        assertEquals(listOf(BookDetailsAction.Play), actions)
        composeRule.onNodeWithText("50% · Chapter 2 of 3").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.book_details_time_left, "3 min")).assertIsDisplayed()
    }

    @Test
    fun `TalkBack hears lengths in words, not as 9h 12m`() {
        show(state(progressSeconds = 150.0).copy(totalSeconds = 9 * 3_600.0 + 12 * 60))
        composeRule.onNodeWithText("9h 12m").assertExists()
        composeRule.onNodeWithContentDescription("9 hours, 12 minutes").assertExists()
        composeRule.onNodeWithContentDescription(string(R.string.book_details_time_left, "9 hours, 10 minutes")).assertExists()
        show(state(progressSeconds = 150.0))
        composeRule.onNodeWithContentDescription("5 minutes").assertExists()
        composeRule.onNodeWithContentDescription(string(R.string.book_details_time_left, "3 minutes")).assertExists()
    }

    @Test
    fun `a new book plays, with no progress shown and nothing to reset`() {
        show(state())
        composeRule.onNodeWithText(string(R.string.play)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.book_details_reset_progress)).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.book_details_mark_finished)).assertIsEnabled().performClick()
        assertEquals(listOf(BookDetailsAction.MarkFinished), actions)
    }

    @Test
    fun `a finished book says when, plays again and can be marked not finished`() {
        val finishedAt = 1_795_000_000_000L
        show(state(isFinished = true).copy(finishedAtMillis = finishedAt))
        val finishedText =
            DateUtils.formatDateTime(
                composeRule.activity,
                finishedAt,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
            )
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.book_details_finished_on, finishedText)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.book_details_listen_again)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.book_details_mark_not_finished)).performClick()
        assertEquals(listOf(BookDetailsAction.ResetProgress), actions)
    }

    @Test
    fun `the play button's other half downloads the book, cancels the download, or deletes it`() {
        show(state())
        composeRule.onNodeWithContentDescription(string(R.string.book_details_download_book)).performClick()
        show(state(bookDownload = DownloadUiState(DownloadButtonStatus.DOWNLOADING, 0.4f)))
        composeRule.onNodeWithContentDescription(string(R.string.cancel_download)).performClick()
        show(state(bookDownload = DownloadUiState(DownloadButtonStatus.DOWNLOADED)))
        composeRule.onNodeWithContentDescription(string(R.string.downloaded_delete_action)).performClick()
        assertEquals(
            listOf(BookDetailsAction.DownloadBook, BookDetailsAction.CancelBookDownload, BookDetailsAction.DeleteBookDownload),
            actions,
        )
    }

    @Test
    fun `chips show the book's facts, and only the chapters chip does something`() {
        show(
            state(
                info =
                    BookInfo(
                        narrators = listOf("Kim Braun", "Marian Brown", "Mike Phillips", "Gail"),
                        seriesName = "Aesop's Fables",
                        seriesSequence = "7",
                        genres = listOf("Satire"),
                        publishedYear = "1912",
                        sizeBytes = 16_186_868L,
                    ),
            ),
        )
        composeRule.onNodeWithText(string(R.string.book_details_read_by, "Kim Braun, Marian Brown +2")).assertIsDisplayed()
        composeRule.onNode(hasText("1912") and hasClickAction()).assertDoesNotExist()
        composeRule.onNode(hasText("Aesop's Fables #7")).assertExists()
        // its unit picked for its size: about 15.4 megabytes
        composeRule.onNode(hasText(formatStorageSize(16_186_868L)) and hasClickAction()).assertDoesNotExist()
        composeRule.onNode(hasText("15.4 MB")).assertExists()
        composeRule.onNode(hasText("3 chapters") and hasClickAction()).assertExists()
    }

    @Test
    fun `the chapters chip opens the chapters sheet, where a chapter plays and downloads`() {
        show(state(progressSeconds = 150.0))
        composeRule.onNode(hasText("3 chapters") and hasClickAction()).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<BookDetailsAction>(BookDetailsAction.OpenSheet(BookSheet.CHAPTERS)), actions)
        // the listener's chapter, the second, says how far into it they are
        composeRule.onNodeWithText("1:40 · 0:50\u202F/\u202F1:40").assertIsDisplayed()
        composeRule.onAllNodesWithContentDescription(string(R.string.download_action))[2].performClick()
        composeRule.onNodeWithText("The Farmer and The Stork").performClick()
        assertEquals(
            listOf(
                BookDetailsAction.OpenSheet(BookSheet.CHAPTERS),
                BookDetailsAction.ChapterDownload(ChapterDownloadAction.Download(2)),
                BookDetailsAction.PlayChapter(chapters[2]),
            ),
            actions,
        )
    }

    @Test
    fun `with bookmarks, a bookmarks chip opens their sheet, without an add button`() {
        show(state())
        composeRule.onNode(hasText("1 bookmark")).assertDoesNotExist()
        val bookmark = Bookmark("book-1", 42.0, "Grasshopper's lesson", 1L)
        show(state(bookmarks = listOf(bookmark)))
        composeRule.onNode(hasText("1 bookmark") and hasClickAction()).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(string(R.string.bookmarks_add, "0:00")).assertDoesNotExist()
        composeRule.onNode(hasText("Grasshopper's lesson") and hasClickAction()).performClick()
        assertEquals(
            listOf(BookDetailsAction.OpenSheet(BookSheet.BOOKMARKS), BookDetailsAction.PlayBookmark(bookmark)),
            actions,
        )
    }

    @Test
    fun `a book that couldn't load says so, and Retry asks again`() {
        show(BookDetailsUiState(loadFailed = true))
        composeRule.onNodeWithText(string(R.string.book_details_load_failed)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.retry)).performClick()
        assertEquals(listOf<BookDetailsAction>(BookDetailsAction.Retry), actions)
    }

    /** Real text measuring, so a long description wraps past its few lines. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `a long description shows a few lines, and the rest behind Show more`() {
        val description = List(30) { "Line $it of a long description." }.joinToString(" ")
        show(state(info = BookInfo(description = description)))
        page.performScrollToNode(hasText(string(R.string.book_details_show_more)))
        composeRule.onNodeWithText(string(R.string.book_details_show_more)).performClick()
        composeRule.onNodeWithText(string(R.string.book_details_show_less)).assertExists()
    }

    /** The description's Show more is there from its first frame, so nothing under it shifts a frame later. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `a long description has its Show more from its first frame`() {
        val description = List(30) { "Line $it of a long description." }.joinToString(" ")
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                BookAbout(description = description)
            }
        }
        // before any further frame: Show more came with the description's first layout
        composeRule.onNode(hasText(string(R.string.book_details_show_more))).assertExists()
        composeRule.mainClock.autoAdvance = true
    }
}
