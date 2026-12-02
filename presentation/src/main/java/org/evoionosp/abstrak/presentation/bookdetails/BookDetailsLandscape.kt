package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.bookdetails.components.BookAbout
import org.evoionosp.abstrak.presentation.bookdetails.components.BookCredits
import org.evoionosp.abstrak.presentation.bookdetails.components.BookDetailsTopBar
import org.evoionosp.abstrak.presentation.bookdetails.components.BookDetailsTopBarHeight
import org.evoionosp.abstrak.presentation.bookdetails.components.BookHeadline
import org.evoionosp.abstrak.presentation.bookdetails.components.BookHeroCover
import org.evoionosp.abstrak.presentation.bookdetails.components.BookInfoChips
import org.evoionosp.abstrak.presentation.bookdetails.components.BookPrimaryActions
import org.evoionosp.abstrak.presentation.bookdetails.components.BookProgressSummary
import org.evoionosp.abstrak.presentation.bookdetails.components.missingDetails
import org.evoionosp.abstrak.presentation.ui.book.BookCoverBackdrop

private val PaneHorizontalPadding = 24.dp

@Composable
internal fun BookDetailsLandscape(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Row(modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(0.42f).fillMaxHeight()) {
            BookCoverBackdrop(
                coverUrl = audiobook.coverUrl,
                title = audiobook.title,
                author = audiobook.author,
                modifier = Modifier.matchParentSize(),
            )
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .statusBarsPadding()
                        .padding(top = BookDetailsTopBarHeight, bottom = 24.dp + navigationBottom)
                        .padding(horizontal = PaneHorizontalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BookHeroCover(audiobook = audiobook, size = BookDetailsDefaults.coverSize())
                Spacer(modifier = Modifier.height(20.dp))
                BookHeadline(audiobook = audiobook, info = state.info)
                if (state.hasProgress || state.isFinished) {
                    Spacer(modifier = Modifier.height(16.dp))
                    BookProgressSummary(state = state)
                }
                Spacer(modifier = Modifier.height(16.dp))
                BookPrimaryActions(state = state, onAction = onAction)
            }
            BookDetailsTopBar(title = audiobook.title, collapsed = false, onBackClick = onBackClick)
        }
        BookDetailsSidePane(
            state = state,
            onAction = onAction,
            bottomPadding = 24.dp + miniTrailPadding + navigationBottom,
            modifier = Modifier.weight(0.58f).fillMaxHeight(),
        )
    }
}

@Composable
private fun BookDetailsSidePane(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding =
            PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
                bottom = bottomPadding,
            ),
    ) {
        item(key = "chips", contentType = "chips") {
            BookInfoChips(
                state = state,
                onChaptersClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.CHAPTERS)) },
                onBookmarksClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.BOOKMARKS)) },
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
