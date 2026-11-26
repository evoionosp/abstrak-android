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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.bookdetails.components.BookAbout
import org.evoionosp.abstrak.presentation.bookdetails.components.BookDetailsTopBar
import org.evoionosp.abstrak.presentation.bookdetails.components.BookDetailsTopBarHeight
import org.evoionosp.abstrak.presentation.bookdetails.components.BookHeadline
import org.evoionosp.abstrak.presentation.bookdetails.components.BookHeroCover
import org.evoionosp.abstrak.presentation.bookdetails.components.BookInfoChips
import org.evoionosp.abstrak.presentation.bookdetails.components.BookList
import org.evoionosp.abstrak.presentation.bookdetails.components.BookListSwitch
import org.evoionosp.abstrak.presentation.bookdetails.components.BookPrimaryActions
import org.evoionosp.abstrak.presentation.bookdetails.components.BookProgressSummary
import org.evoionosp.abstrak.presentation.bookdetails.components.bookBookmarkItems
import org.evoionosp.abstrak.presentation.bookdetails.components.bookChapterItems
import org.evoionosp.abstrak.presentation.ui.book.BookCoverBackdrop
import org.evoionosp.abstrak.presentation.ui.book.BookCoverDefaults

private val PaneHorizontalPadding = 24.dp

/**
 * Two panes: the header on its glow at the start, scrolling on its own if it must, and the
 * book's chips, description and chapters or bookmarks beside it.
 */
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
                BookHeroCover(audiobook = audiobook, size = BookCoverDefaults.restingSize())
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
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var selected by rememberSaveable { mutableStateOf(BookList.CHAPTERS) }
    val shown = if (state.bookmarks.isEmpty()) BookList.CHAPTERS else selected
    val switchIndex = if (state.info.description != null) 2 else 1
    LazyColumn(
        state = listState,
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
                onChaptersClick = {
                    selected = BookList.CHAPTERS
                    val current = state.currentChapterIndex.takeIf { state.hasProgress || state.isPlayingBook } ?: -1
                    scope.launch {
                        listState.animateScrollToItem(
                            if (current >
                                0
                            ) {
                                switchIndex + current
                            } else {
                                switchIndex
                            },
                        )
                    }
                },
                contentPadding = PaddingValues(horizontal = PaneHorizontalPadding),
            )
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
        item(key = "lists", contentType = "lists") {
            BookListSwitch(
                selected = shown,
                bookmarkCount = state.bookmarks.size,
                onSelect = { selected = it },
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
            )
        }
        when (shown) {
            BookList.CHAPTERS -> bookChapterItems(state, onAction, horizontalPadding = PaneHorizontalPadding)
            BookList.BOOKMARKS -> bookBookmarkItems(state, onAction, horizontalPadding = PaneHorizontalPadding)
        }
    }
}
