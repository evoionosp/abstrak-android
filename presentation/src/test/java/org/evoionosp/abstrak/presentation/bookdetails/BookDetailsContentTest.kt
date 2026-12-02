package org.evoionosp.abstrak.presentation.bookdetails

import android.content.ClipboardManager
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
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
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        author: String = book.author,
        offline: Offline? = null,
        hasDownloadedAudio: Boolean = false,
    ) = BookDetailsUiState(
        details = DetailsState.LOADED,
        audiobook = book.copy(author = author),
        info = info,
        chapters = chapters,
        bookmarks = bookmarks,
        progressSeconds = progressSeconds,
        isFinished = isFinished,
        currentChapterIndex = if (progressSeconds > 0) (progressSeconds / 100).toInt() else -1,
        totalSeconds = 300.0,
        chapterDownloads = chapters.map { DownloadUiState() },
        bookDownload = bookDownload,
        offline = offline,
        hasDownloadedAudio = hasDownloadedAudio,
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

    /** Shows [state], setting up the screen only the first time, and waits for its loading indicator to go. */
    private fun show(
        state: BookDetailsUiState,
        themeFromCover: Boolean = true,
    ) {
        val first = shown == null
        shown = state
        coverTheme = themeFromCover
        if (first) {
            composeRule.setContent {
                CompositionLocalProvider(LocalAccessToken provides "", LocalSnackbarController provides SnackbarController()) {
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

    private fun boundsOf(text: String) = composeRule.onNodeWithText(text).getUnclippedBoundsInRoot()

    /** A line of credits, as TalkBack gets it: the line its icon, described as [descriptionId], leads. */
    private fun credits(descriptionId: Int) = composeRule.onNodeWithContentDescription(string(descriptionId))

    private fun namesIn(descriptionId: Int): List<String>? =
        credits(descriptionId)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.Text)
            ?.map { it.text }

    private fun nameAt(name: String) = composeRule.onNodeWithText(name, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun copied(): String? =
        composeRule.activity
            .getSystemService(ClipboardManager::class.java)
            .primaryClip
            ?.getItemAt(0)
            ?.text
            ?.toString()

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
        // worked out by no one ahead here, they settle in place
        composeRule.waitUntil(timeoutMillis = 10_000) { !playButtonColor().isCloseTo(appPrimary) }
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
    fun `while the book plays here, the button pauses it instead of continuing`() {
        show(state(progressSeconds = 150.0).copy(isPlayingBook = true, isPlaying = true))
        composeRule.onNodeWithText(string(R.string.book_details_continue_from, "2:30")).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.now_playing_pause)).assertIsDisplayed().performClick()
        assertEquals(listOf(BookDetailsAction.Pause), actions)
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
        composeRule.onNode(hasText("1912") and hasClickAction()).assertDoesNotExist()
        composeRule.onNode(hasText("Aesop's Fables #7")).assertExists()
        composeRule.onNode(hasText(formatStorageSize(16_186_868L)) and hasClickAction()).assertDoesNotExist()
        composeRule.onNode(hasText("15.4 MB")).assertExists()
        composeRule.onNode(hasText("3 chapters") and hasClickAction()).assertExists()
    }

    @Test
    fun `the credits name the authors and then the narrators, a line each after its icon, between the chips and About`() {
        show(
            state(
                author = "Aesop, Thomas James",
                info = BookInfo(description = "Fables.", narrators = listOf("Kim Braun", "Marian Brown")),
            ),
        )
        val authored = credits(R.string.book_details_authored_by).getUnclippedBoundsInRoot()
        val narrated = credits(R.string.book_details_narrated_by).getUnclippedBoundsInRoot()
        assertTrue(authored.top >= composeRule.onNode(hasText("3 chapters") and hasClickAction()).getUnclippedBoundsInRoot().bottom)
        assertTrue(narrated.top >= authored.bottom)
        assertTrue(boundsOf(string(R.string.book_details_about)).top >= narrated.bottom)
        // TalkBack reads a line as one, "Authored by, Aesop, Thomas James", and can scroll it
        assertEquals(listOf("Aesop", "Thomas James"), namesIn(R.string.book_details_authored_by))
        assertEquals(listOf("Kim Braun", "Marian Brown"), namesIn(R.string.book_details_narrated_by))
        credits(R.string.book_details_narrated_by).assert(hasScrollAction())
        assertEquals(nameAt("Aesop").top, nameAt("Thomas James").top)
        assertEquals(nameAt("Kim Braun").top, nameAt("Marian Brown").top)
        listOf("Aesop", "Thomas James", "Kim Braun", "Marian Brown").forEach { name ->
            composeRule.onAllNodesWithText(name, useUnmergedTree = true).assertCountEquals(1)
            composeRule.onNodeWithText(name, useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNode(hasText(name) and hasClickAction()).assertDoesNotExist()
        }
        // the icons say who's who; nothing spells it out on screen
        composeRule.onNodeWithText(string(R.string.book_details_authored_by), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNode(hasText("Read by", substring = true)).assertDoesNotExist()
    }

    @Test
    fun `many narrators stay on one row, which scrolls sideways without moving the page`() {
        val narrators = (1..12).map { "Narrator $it" }
        show(state(author = "Aesop", info = BookInfo(description = "Fables.", narrators = narrators)))
        assertEquals(1, narrators.map { nameAt(it).top }.distinct().size)
        val first = nameAt("Narrator 1")
        val about = boundsOf(string(R.string.book_details_about))
        credits(R.string.book_details_narrated_by).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertTrue(nameAt("Narrator 1").left < first.left)
        assertEquals(first.top, nameAt("Narrator 1").top)
        assertEquals(about, boundsOf(string(R.string.book_details_about)))
    }

    /** Short enough, with a long description, for the page to scroll with the credits in view. */
    @Test
    @Config(qualifiers = "w411dp-h760dp")
    fun `a long press on a name copies it, and a swipe up that starts on one scrolls the page instead`() {
        show(state(author = "Aesop", info = BookInfo(description = "Fables. ".repeat(80), narrators = listOf("Kim Braun", "Marian Brown"))))
        val credits = nameAt("Kim Braun")
        composeRule.onNodeWithText("Marian Brown", useUnmergedTree = true).performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 150f)
        }
        composeRule.waitForIdle()
        assertTrue(nameAt("Kim Braun").top < credits.top)
        assertEquals(credits.left, nameAt("Kim Braun").left)
        assertNull(copied())
        composeRule.onNodeWithText("Marian Brown", useUnmergedTree = true).performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("Marian Brown", copied())
    }

    @Test
    fun `a book without narrators has only the authors' line`() {
        show(state(author = "Aesop"))
        credits(R.string.book_details_authored_by).assertIsDisplayed()
        assertEquals(listOf("Aesop"), namesIn(R.string.book_details_authored_by))
        credits(R.string.book_details_narrated_by).assertDoesNotExist()
    }

    @Test
    fun `a book the server names no author for has only the narrators' line`() {
        show(state(author = Audiobook.UNKNOWN_AUTHOR, info = BookInfo(narrators = listOf("Kim Braun"))))
        credits(R.string.book_details_narrated_by).assertIsDisplayed()
        assertEquals(listOf("Kim Braun"), namesIn(R.string.book_details_narrated_by))
        credits(R.string.book_details_authored_by).assertDoesNotExist()
        composeRule.onNodeWithText(Audiobook.UNKNOWN_AUTHOR, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a book with neither authors nor narrators shows no credits`() {
        show(state(author = Audiobook.UNKNOWN_AUTHOR, info = BookInfo(description = "Fables.")))
        credits(R.string.book_details_authored_by).assertDoesNotExist()
        credits(R.string.book_details_narrated_by).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.book_details_about)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun `in landscape the credits are in the pane beside the header`() {
        show(state(author = "Aesop", info = BookInfo(narrators = listOf("Kim Braun"))))
        val headline = composeRule.onNodeWithText("Aesop's Fables, Volume 07").getUnclippedBoundsInRoot()
        val authored = credits(R.string.book_details_authored_by).getUnclippedBoundsInRoot()
        assertTrue(authored.left >= headline.right)
        assertTrue(credits(R.string.book_details_narrated_by).getUnclippedBoundsInRoot().top >= authored.bottom)
        composeRule.onAllNodesWithText("Aesop", useUnmergedTree = true).assertCountEquals(1)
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
    fun `offline, a book not downloaded can't play or download, says why under Play, and can still change its place`() {
        show(state(progressSeconds = 150.0, offline = Offline.NO_CONNECTION))
        composeRule.onNode(hasText("Continue", substring = true) and hasClickAction()).assertIsNotEnabled()
        composeRule.onNodeWithText(string(R.string.book_details_offline_not_downloaded)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.book_details_download_book)).assertIsNotEnabled()
        composeRule
            .onNode(
                hasText(string(R.string.book_details_mark_finished)) or hasContentDescription(string(R.string.book_details_mark_finished)),
            ).assertIsEnabled()
        show(state(progressSeconds = 150.0, offline = Offline.OFFLINE_MODE))
        composeRule.onNodeWithText(string(R.string.book_details_offline_mode_not_downloaded)).assertIsDisplayed()
    }

    @Test
    fun `offline, a book partly downloaded plays, and says why it can't download the rest`() {
        show(state(offline = Offline.NO_CONNECTION, hasDownloadedAudio = true))
        composeRule.onNode(hasText(string(R.string.play)) and hasClickAction()).assertIsEnabled()
        composeRule.onNodeWithText(string(R.string.book_details_offline_partly_downloaded)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.book_details_download_book)).assertIsNotEnabled()
    }

    @Test
    fun `offline, a download under way can still be cancelled, and a downloaded book deleted, with nothing to explain`() {
        show(state(offline = Offline.NO_CONNECTION, bookDownload = DownloadUiState(DownloadButtonStatus.DOWNLOADING, 0.4f)))
        composeRule.onNodeWithContentDescription(string(R.string.cancel_download)).assertIsEnabled()
        show(
            state(
                offline = Offline.NO_CONNECTION,
                hasDownloadedAudio = true,
                bookDownload = DownloadUiState(DownloadButtonStatus.DOWNLOADED),
            ),
        )
        composeRule.onNodeWithContentDescription(string(R.string.downloaded_delete_action)).assertIsEnabled()
        composeRule.onNode(hasText(string(R.string.play)) and hasClickAction()).assertIsEnabled()
        composeRule.onNodeWithText(string(R.string.book_details_offline_partly_downloaded)).assertDoesNotExist()
    }

    @Test
    fun `offline, the chapters can't play or download, and the sheet says why, while a bookmark can still be renamed`() {
        show(state(offline = Offline.NO_CONNECTION, bookmarks = listOf(Bookmark("book-1", 30.0, "The jewel", 1L))))
        openSheet = BookSheet.CHAPTERS
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(string(R.string.book_details_offline_not_downloaded)).assertCountEquals(2)
        composeRule.onNodeWithText("The Farmer and The Stork").performClick()
        composeRule.onAllNodesWithContentDescription(string(R.string.download_action))[2].assertIsNotEnabled()
        openSheet = BookSheet.BOOKMARKS
        composeRule.waitForIdle()
        composeRule.onNodeWithText("The jewel").performClick()
        composeRule.onNodeWithContentDescription(string(R.string.bookmark_options_desc, "The jewel")).performClick()
        composeRule.onNodeWithText(string(R.string.bookmark_rename)).performClick()
        assertEquals(listOf<BookDetailsAction>(BookDetailsAction.RenameBookmark(Bookmark("book-1", 30.0, "The jewel", 1L))), actions)
    }

    @Test
    fun `offline, details that couldn't load say they will once online, with no retry`() {
        show(BookDetailsUiState(audiobook = book, details = DetailsState.UNAVAILABLE, offline = Offline.NO_CONNECTION))
        composeRule.onNodeWithText(string(R.string.book_details_details_offline)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.retry)).assertDoesNotExist()
        show(BookDetailsUiState(loadFailed = true, offline = Offline.OFFLINE_MODE))
        composeRule.onNodeWithText(string(R.string.book_details_load_failed_offline_body)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.retry)).assertDoesNotExist()
    }

    @Test
    fun `a book that couldn't load says so, and Retry asks again`() {
        show(BookDetailsUiState(loadFailed = true))
        composeRule.onNodeWithText(string(R.string.book_details_load_failed)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.retry)).performClick()
        assertEquals(listOf<BookDetailsAction>(BookDetailsAction.Retry), actions)
    }

    @Test
    fun `a book never opened shows what the catalog has, with placeholders where its details will go`() {
        show(BookDetailsUiState(audiobook = book, details = DetailsState.LOADING))
        composeRule.onNodeWithText(book.title).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.book_details_details_loading)).assertExists()
        composeRule.onNodeWithText(string(R.string.book_details_load_failed)).assertDoesNotExist()
        // a download needs the tracks the details bring
        composeRule.onNodeWithContentDescription(string(R.string.book_details_download_book)).assertIsNotEnabled()
    }

    @Test
    fun `details that couldn't load leave the page, with a note and a retry where they'd go`() {
        show(BookDetailsUiState(audiobook = book, details = DetailsState.UNAVAILABLE))
        composeRule.onNodeWithText(book.title).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.book_details_details_loading)).assertDoesNotExist()
        composeRule.onNodeWithText(string(R.string.book_details_details_unavailable)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.retry)).performScrollTo().performClick()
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
