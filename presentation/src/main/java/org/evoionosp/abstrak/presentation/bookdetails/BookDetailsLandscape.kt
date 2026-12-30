package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.bookdetails.components.BookAbout
import org.evoionosp.abstrak.presentation.bookdetails.components.BookCredits
import org.evoionosp.abstrak.presentation.bookdetails.components.BookDetailsTopBar
import org.evoionosp.abstrak.presentation.bookdetails.components.BookHeadline
import org.evoionosp.abstrak.presentation.bookdetails.components.BookHeroCover
import org.evoionosp.abstrak.presentation.bookdetails.components.BookInfoChips
import org.evoionosp.abstrak.presentation.bookdetails.components.BookPrimaryActions
import org.evoionosp.abstrak.presentation.bookdetails.components.BookProgressSummary
import org.evoionosp.abstrak.presentation.bookdetails.components.missingDetails
import org.evoionosp.abstrak.presentation.ui.book.BookCoverBackdrop
import org.evoionosp.abstrak.presentation.ui.nowplaying.END_PANE_FRACTION
import org.evoionosp.abstrak.presentation.ui.nowplaying.miniPlayerKeepsToEndPane

private val PaneHorizontalPadding = 24.dp
private val PaneVerticalPadding = 16.dp
private val HeadlineSpacing = 20.dp

/** The most of the cover's and the title's height that the title takes, however long it is. */
private const val HEADLINE_MAX_SHARE = 0.6f

/** The book itself stays still in one pane, under the back button; its actions and details scroll in the other. */
@Composable
internal fun BookDetailsLandscape(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val coveredBelowCover = navigationBar + if (miniPlayerKeepsToEndPane()) 0.dp else miniTrailPadding
    Row(
        modifier =
            modifier
                .fillMaxSize()
                // three navigation buttons take one side of a phone in landscape
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal)),
    ) {
        // read whole by TalkBack before the other pane
        Box(modifier = Modifier.weight(1f - END_PANE_FRACTION).fillMaxHeight().semantics { isTraversalGroup = true }) {
            BookCoverBackdrop(
                coverUrl = audiobook.coverUrl,
                title = audiobook.title,
                author = audiobook.author,
                modifier = Modifier.matchParentSize(),
            )
            BookSummary(
                audiobook = audiobook,
                state = state,
                modifier =
                    Modifier
                        .fillMaxSize()
                        // no less below than the status bar takes above, so the middle is the screen's
                        .padding(top = statusBar, bottom = maxOf(statusBar, coveredBelowCover))
                        .padding(horizontal = PaneHorizontalPadding, vertical = PaneVerticalPadding),
            )
            BookDetailsTopBar(title = audiobook.title, collapsed = false, onBackClick = onBackClick)
        }
        BookDetailsSidePane(
            state = state,
            onAction = onAction,
            contentPadding =
                PaddingValues(
                    top = statusBar + PaneVerticalPadding,
                    bottom = 24.dp + miniTrailPadding + navigationBar,
                ),
            modifier = Modifier.weight(END_PANE_FRACTION).fillMaxHeight(),
        )
    }
}

/**
 * The cover, the title and the book's progress, in the middle of a pane that doesn't scroll: where they don't all fit,
 * the cover gets smaller, and a title of many lines loses the last ones.
 */
@Composable
private fun BookSummary(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // laid out after the progress, in the height it leaves
        BoxWithConstraints(modifier = Modifier.weight(1f, fill = false)) {
            val headlineMaxHeight = (maxHeight - HeadlineSpacing).coerceAtLeast(0.dp) * HEADLINE_MAX_SHARE
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                BookHeroCover(
                    audiobook = audiobook,
                    size = BookDetailsDefaults.coverSize(),
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.height(HeadlineSpacing))
                BookHeadline(
                    audiobook = audiobook,
                    info = state.info,
                    modifier = Modifier.heightIn(max = headlineMaxHeight),
                )
            }
        }
        if (state.hasProgress || state.isFinished) {
            Spacer(modifier = Modifier.height(16.dp))
            BookProgressSummary(state = state)
        }
    }
}

@Composable
private fun BookDetailsSidePane(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        item(key = "actions", contentType = "actions") {
            BookPrimaryActions(
                state = state,
                onAction = onAction,
                modifier = Modifier.padding(horizontal = PaneHorizontalPadding),
            )
        }
        item(key = "chips", contentType = "chips") {
            BookInfoChips(
                state = state,
                onChaptersClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.CHAPTERS)) },
                onBookmarksClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.BOOKMARKS)) },
                modifier = Modifier.padding(top = 16.dp),
                contentPadding = PaddingValues(horizontal = PaneHorizontalPadding),
            )
        }
        if (state.authors.isNotEmpty() || state.info.narrators.isNotEmpty()) {
            item(key = "credits", contentType = "credits") {
                BookCredits(
                    authors = state.authors,
                    narrators = state.info.narrators,
                    modifier = Modifier.padding(top = 20.dp),
                    contentPadding = PaddingValues(horizontal = PaneHorizontalPadding),
                )
            }
        }
        state.info.description?.let { description ->
            item(key = "about", contentType = "about") {
                BookAbout(
                    description = description,
                    modifier =
                        Modifier.fillMaxWidth().padding(
                            start = PaneHorizontalPadding,
                            end = PaneHorizontalPadding,
                            top = 20.dp,
                        ),
                )
            }
        }
        missingDetails(
            state = state,
            onRetry = { onAction(BookDetailsAction.Retry) },
            modifier =
                Modifier.fillMaxWidth().padding(
                    start = PaneHorizontalPadding,
                    end = PaneHorizontalPadding,
                    top = 20.dp,
                ),
        )
    }
}
