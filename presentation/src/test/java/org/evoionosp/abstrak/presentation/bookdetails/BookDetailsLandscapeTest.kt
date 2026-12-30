package org.evoionosp.abstrak.presentation.bookdetails

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import coil.Coil
import coil.ImageLoader
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakTheme
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState
import org.evoionosp.abstrak.presentation.player.overlay.MINI_SIDE_PADDING
import org.evoionosp.abstrak.presentation.player.overlay.NowPlayingOverlay
import org.evoionosp.abstrak.presentation.testing.assertDpEquals
import org.evoionosp.abstrak.presentation.testing.assertLabelShowsWhole
import org.evoionosp.abstrak.presentation.testing.textLayout
import org.evoionosp.abstrak.presentation.ui.image.LocalAccessToken
import org.evoionosp.abstrak.presentation.ui.image.newCoverArtInterceptor
import org.evoionosp.abstrak.presentation.ui.message.LocalSnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Book Details in landscape: the cover, the title and the progress stay still in the middle of one pane, the back
 * button taking no room from them, and the play buttons lead what scrolls in the other.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w914dp-h411dp-land-xxhdpi")
class BookDetailsLandscapeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var view: View

    @Before
    fun setUpImages() {
        Coil.setImageLoader(ImageLoader.Builder(composeRule.activity).components { add(newCoverArtInterceptor()) }.build())
    }

    @After
    fun tearDownImages() = Coil.reset()

    private fun state(
        title: String = TITLE,
        subtitle: String? = null,
        progressSeconds: Double = 150.0,
    ) = BookDetailsUiState(
        details = DetailsState.LOADED,
        audiobook = Audiobook("book-1", "lib-1", title, "Arthur Conan Doyle", "", null, 300L),
        info = BookInfo(subtitle = subtitle, description = "Fables. ".repeat(80), narrators = listOf("Kim Braun")),
        chapters = (0 until 3).map { AudiobookChapter("Chapter ${it + 1}", it * 100L, (it + 1) * 100L) },
        progressSeconds = progressSeconds,
        currentChapterIndex = if (progressSeconds > 0) (progressSeconds / 100).toInt() else -1,
        totalSeconds = 300.0,
    )

    /** Shows [state] under a status bar, over a mini player and a navigation bar below, or navigation buttons at a side. */
    private fun show(
        state: BookDetailsUiState,
        miniPlayer: Dp = 0.dp,
        barBelow: Dp = 0.dp,
        buttonsAtSide: Dp = 0.dp,
        fontScale: Float = 1f,
        over: @Composable () -> Unit = {},
    ) {
        composeRule.setContent {
            view = LocalView.current
            CompositionLocalProvider(
                LocalAccessToken provides "",
                LocalSnackbarController provides SnackbarController(),
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) {
                AbstrakTheme(themePreference = ThemePreference.LIGHT, animateColors = false) {
                    BookDetailsScreen(
                        state = state,
                        onBackClick = {},
                        onAction = {},
                        miniTrailPadding = miniPlayer,
                        themeFromCover = false,
                    )
                    over()
                }
            }
        }
        val insets =
            WindowInsetsCompat
                .Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(STATUS_BAR), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, px(buttonsAtSide), px(barBelow)))
                .build()
        composeRule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(view, insets) }
        composeRule.waitForIdle()
    }

    private fun px(size: Dp): Int = with(composeRule.density) { size.roundToPx() }

    private fun string(id: Int) = composeRule.activity.getString(id)

    private val window get() = composeRule.onRoot().getUnclippedBoundsInRoot()
    private val list get() = composeRule.onNode(hasScrollToIndexAction())
    private val play get() = composeRule.onNode(hasText("Continue", substring = true) and hasClickAction())
    private val progress get() = composeRule.onNodeWithText("50% · Chapter 2 of 3")

    private fun text(text: String) = composeRule.onNodeWithText(text)

    private fun SemanticsNodeInteraction.bounds(): DpRect = getUnclippedBoundsInRoot()

    /** The cover at its full size, the title and what's under it, down to [bottom], in the middle of the first pane. */
    private fun assertInTheMiddle(bottom: Dp) {
        val title = text(TITLE).bounds()
        val top = title.top - HEADLINE_SPACING - BookDetailsDefaults.coverSize(window.width, window.height)
        assertDpEquals("As much room above the cover as under the last line", window.height - bottom, top)
        assertDpEquals("The title's middle", window.width * PANE_SHARE / 2, (title.left + title.right) / 2)
    }

    @Test
    fun `the play buttons lead the pane that scrolls, and the cover's pane has nothing to scroll`() {
        show(state())
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).assertCountEquals(1)
        val pane = list.bounds()
        assertDpEquals("Where the pane that scrolls starts", window.width * PANE_SHARE, pane.left)
        assertTrue("the title is beside it", text(TITLE).bounds().right <= pane.left)
        assertTrue("the progress is beside it", progress.bounds().right <= pane.left)
        assertTrue("Play is in it", play.assertIsDisplayed().bounds().left >= pane.left)
        val chapters = composeRule.onNode(hasText("3 chapters") and hasClickAction()).bounds()
        val reset = composeRule.onNode(hasText(string(R.string.book_details_reset_progress))).assertIsDisplayed().bounds()
        assertTrue("the chips come after the play buttons", chapters.top >= reset.bottom)
    }

    @Test
    fun `the cover, the title and the progress sit in the middle of the screen, the back button taking no room from them`() {
        show(state())
        composeRule.onNodeWithContentDescription(string(R.string.navigate_back)).assertIsDisplayed()
        assertInTheMiddle(bottom = progress.bounds().bottom)
    }

    @Test
    fun `a book not started has no progress, and its cover and title sit in the middle`() {
        show(state(progressSeconds = 0.0), barBelow = GESTURE_BAR)
        composeRule.onNode(hasText("Chapter", substring = true)).assertDoesNotExist()
        assertInTheMiddle(bottom = text(TITLE).bounds().bottom)
    }

    /** The app's own mini player, over the page. */
    @Composable
    private fun MiniPlayerOver() {
        val scope = rememberCoroutineScope()
        NowPlayingOverlay(
            targetExpanded = false,
            sheetDrag = remember { SheetDragState(scope = scope, onCollapsed = {}, onExpanded = {}) },
            playingAudiobook = Audiobook("book-2", "lib-1", "Dracula", "Bram Stoker", "", null, 300L),
            themeFromCover = false,
            bottomInset = { GESTURE_BAR },
            miniHeight = 64.dp,
            onMinimize = {},
            onExpandMini = {},
            onDismissMini = {},
            miniPlayer = { Box(Modifier.fillMaxSize().testTag(MINI)) },
            fullPlayer = {},
        )
    }

    private fun assertMiniPlayerInTheOtherPane() {
        val pane = list.bounds()
        val mini = composeRule.onNodeWithTag(MINI, useUnmergedTree = true).bounds()
        assertDpEquals("The mini player's left", pane.left + MINI_SIDE_PADDING, mini.left)
        assertDpEquals("The mini player's right", pane.right - MINI_SIDE_PADDING, mini.right)
    }

    @Test
    fun `the mini player lies in the pane that scrolls, and leaves the cover's pane in the middle of the screen`() {
        show(state(), miniPlayer = MINI_PLAYER, barBelow = GESTURE_BAR) { MiniPlayerOver() }
        assertMiniPlayerInTheOtherPane()
        assertInTheMiddle(bottom = progress.bounds().bottom)
    }

    @Test
    fun `the mini player lies in the pane that scrolls beside navigation buttons too`() {
        show(state(), miniPlayer = MINI_PLAYER, buttonsAtSide = NAVIGATION_BUTTONS) { MiniPlayerOver() }
        assertMiniPlayerInTheOtherPane()
    }

    /** Too narrow for the mini player to keep to one pane. */
    @Test
    @Config(qualifiers = "w452dp-h411dp-land-xhdpi")
    fun `in half of a split screen, over the mini player, the cover gives way so the title and the progress show`() {
        show(state(subtitle = SUBTITLE), miniPlayer = MINI_PLAYER, barBelow = GESTURE_BAR)
        text(TITLE).assertLabelShowsWhole("the title")
        val progress = composeRule.onNode(hasText("50%", substring = true)).assertIsDisplayed()
        val miniPlayerTop = window.height - GESTURE_BAR - MINI_PLAYER
        assertDpEquals("Where the progress ends, over the mini player", miniPlayerTop - PANE_PADDING, progress.bounds().bottom)
        // the cover starts as far under the status bar, and ends over the title
        val cover = text(TITLE).bounds().top - HEADLINE_SPACING - (STATUS_BAR + PANE_PADDING)
        val full = BookDetailsDefaults.coverSize(window.width, window.height)
        assertTrue("the cover is smaller than $full, but not lost: $cover", cover in SMALLEST_COVER..full - 1.dp)
    }

    /** As little height as a phone has in landscape, with the text at its largest. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    fun `at twice the text size on a small phone, the cover, whole lines of the title and the progress still show`() {
        show(state(title = LONG_TITLE, subtitle = SUBTITLE), miniPlayer = LARGE_TEXT_MINI_PLAYER, barBelow = GESTURE_BAR, fontScale = 2f)
        val title = text(LONG_TITLE)
        val lines = title.textLayout()
        val linesHeight = with(composeRule.density) { lines.getLineBottom(lines.lineCount - 1).toDp() }
        assertDpEquals("The title, in whole lines", linesHeight, title.bounds().height)
        text(SUBTITLE).assertIsNotDisplayed()
        val label = composeRule.onNode(hasText("50%", substring = true)).assertIsDisplayed().bounds()
        assertTrue("the progress is over the navigation bar: $label", label.bottom <= window.height - GESTURE_BAR)
        val cover = title.bounds().top - HEADLINE_SPACING - (STATUS_BAR + PANE_PADDING)
        assertTrue("the cover still shows: $cover", cover >= SMALLEST_COVER)
    }

    /** Side by side, two panes read row by row unless each is a group of its own. */
    @Test
    fun `TalkBack reads the cover's pane whole before the play buttons`() {
        show(state())
        val first = text(TITLE).traversalGroup()
        val back = composeRule.onNodeWithContentDescription(string(R.string.navigate_back))
        assertEquals(first.id, progress.traversalGroup().id)
        assertEquals(first.id, back.traversalGroup().id)
        assertNotEquals(first.id, play.traversalGroup().id)
        assertTrue(first.boundsInRoot.right <= play.traversalGroup().boundsInRoot.left)
    }

    private fun SemanticsNodeInteraction.traversalGroup(): SemanticsNode =
        generateSequence(fetchSemanticsNode()) { it.parent }.first { it.config.getOrNull(SemanticsProperties.IsTraversalGroup) == true }

    @Test
    fun `navigation buttons at the side cover neither pane`() {
        show(state(), buttonsAtSide = NAVIGATION_BUTTONS)
        val uncovered = window.width - NAVIGATION_BUTTONS
        val download = composeRule.onNodeWithContentDescription(string(R.string.book_details_download_book)).bounds()
        assertTrue("Download ends at ${download.right}, of $uncovered", download.right <= uncovered)
        val title = text(TITLE).bounds()
        assertDpEquals("The title's middle", uncovered * PANE_SHARE / 2, (title.left + title.right) / 2)
    }

    private companion object {
        const val TITLE = "The Hound of the Baskervilles"
        const val LONG_TITLE = "The Hound of the Baskervilles, and Other Adventures of Sherlock Holmes"
        const val SUBTITLE = "Another Adventure of Sherlock Holmes"
        const val MINI = "mini"
        const val PANE_SHARE = 0.42f
        val STATUS_BAR = 24.dp
        val PANE_PADDING = 16.dp
        val HEADLINE_SPACING = 20.dp
        val GESTURE_BAR = 24.dp
        val SMALLEST_COVER = 72.dp
        val MINI_PLAYER = 72.dp
        val LARGE_TEXT_MINI_PLAYER = 88.dp
        val NAVIGATION_BUTTONS = 48.dp
    }
}
