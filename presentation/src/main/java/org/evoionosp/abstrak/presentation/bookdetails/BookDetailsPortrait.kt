package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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

private val ListHorizontalPadding = 20.dp
private val HeadlineTopSpacing = 24.dp

@Composable
internal fun BookDetailsPortrait(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val coverSize = BookDetailsDefaults.coverSize()
    var headlineHeightPx by remember { mutableIntStateOf(0) }
    // the header's title has gone under the bar once the cover, the space after it and the title have
    val titleScrolledAwayPx = with(density) { (coverSize + HeadlineTopSpacing).roundToPx() } + headlineHeightPx
    val collapsed by remember(titleScrolledAwayPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > titleScrolledAwayPx
        }
    }
    val bottomPadding =
        24.dp + miniTrailPadding + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding),
        ) {
            item(key = "header", contentType = "header") {
                BookHeader(
                    audiobook = audiobook,
                    state = state,
                    coverSize = coverSize,
                    onAction = onAction,
                    onHeadlineHeight = { headlineHeightPx = it },
                )
            }
            item(key = "chips", contentType = "chips") {
                BookInfoChips(
                    state = state,
                    onChaptersClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.CHAPTERS)) },
                    onBookmarksClick = { onAction(BookDetailsAction.OpenSheet(BookSheet.BOOKMARKS)) },
                    modifier = Modifier.padding(top = 16.dp),
                    contentPadding = PaddingValues(horizontal = ListHorizontalPadding),
                )
            }
            if (state.authors.isNotEmpty() || state.info.narrators.isNotEmpty()) {
                item(key = "credits", contentType = "credits") {
                    BookCredits(
                        authors = state.authors,
                        narrators = state.info.narrators,
                        modifier = Modifier.padding(top = 20.dp),
                        contentPadding = PaddingValues(horizontal = ListHorizontalPadding),
                    )
                }
            }
            state.info.description?.let { description ->
                item(key = "about", contentType = "about") {
                    BookAbout(
                        description = description,
                        modifier =
                            Modifier.padding(
                                start = ListHorizontalPadding,
                                end = ListHorizontalPadding,
                                top = 20.dp,
                            ),
                    )
                }
            }
            missingDetails(
                state = state,
                onRetry = { onAction(BookDetailsAction.Retry) },
                modifier =
                    Modifier.padding(
                        start = ListHorizontalPadding,
                        end = ListHorizontalPadding,
                        top = 20.dp,
                    ),
            )
        }
        BookDetailsTopBar(title = audiobook.title, collapsed = collapsed, onBackClick = onBackClick)
    }
}

@Composable
private fun BookHeader(
    audiobook: Audiobook,
    state: BookDetailsUiState,
    coverSize: Dp,
    onAction: (BookDetailsAction) -> Unit,
    onHeadlineHeight: (Int) -> Unit,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        BookCoverBackdrop(
            coverUrl = audiobook.coverUrl,
            title = audiobook.title,
            author = audiobook.author,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = BookDetailsTopBarHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BookHeroCover(audiobook = audiobook, size = coverSize)
            Spacer(modifier = Modifier.height(HeadlineTopSpacing))
            BookHeadline(
                audiobook = audiobook,
                info = state.info,
                modifier =
                    Modifier
                        .padding(horizontal = 24.dp)
                        .onSizeChanged { onHeadlineHeight(it.height) },
            )
            if (state.hasProgress || state.isFinished) {
                Spacer(modifier = Modifier.height(20.dp))
                BookProgressSummary(state = state, modifier = Modifier.padding(horizontal = ListHorizontalPadding))
            }
            Spacer(modifier = Modifier.height(16.dp))
            BookPrimaryActions(state = state, onAction = onAction, modifier = Modifier.padding(horizontal = 16.dp))
        }
    }
}
