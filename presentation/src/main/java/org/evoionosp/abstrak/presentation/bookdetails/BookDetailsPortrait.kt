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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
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

private val ListHorizontalPadding = 20.dp
private val HeadlineTopSpacing = 24.dp

/**
 * One scrolling page: the header (cover on its blurred glow, title, progress and actions), the
 * book's chips and description, then its chapters or bookmarks. The top bar takes the title once
 * the header's title scrolls under it.
 */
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
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var selected by rememberSaveable { mutableStateOf(BookList.CHAPTERS) }
    val shown = if (state.bookmarks.isEmpty()) BookList.CHAPTERS else selected
    val coverSize = BookCoverDefaults.restingSize()
    var headlineHeightPx by remember { mutableIntStateOf(0) }
    val barBottomPx =
        with(density) {
            (WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + BookDetailsTopBarHeight).toPx()
        }
    // the header's title has gone under the bar once the cover, the space after it and the title have
    val titleScrolledAwayPx = with(density) { (coverSize + HeadlineTopSpacing).roundToPx() } + headlineHeightPx
    val collapsed by remember(titleScrolledAwayPx) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > titleScrolledAwayPx
        }
    }
    val hasAbout = state.info.description != null
    val switchIndex = if (hasAbout) 3 else 2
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
                    onChaptersClick = {
                        selected = BookList.CHAPTERS
                        scope.jumpToChapters(listState, state, switchIndex, barBottomPx)
                    },
                    modifier = Modifier.padding(top = 16.dp),
                    contentPadding = PaddingValues(horizontal = ListHorizontalPadding),
                )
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
            item(key = "lists", contentType = "lists") {
                BookListSwitch(
                    selected = shown,
                    bookmarkCount = state.bookmarks.size,
                    onSelect = { selected = it },
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
                )
            }
            when (shown) {
                BookList.CHAPTERS -> bookChapterItems(state, onAction, horizontalPadding = ListHorizontalPadding)
                BookList.BOOKMARKS -> bookBookmarkItems(state, onAction, horizontalPadding = ListHorizontalPadding)
            }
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

/**
 * Scrolls to the chapters in one motion, coming to rest with the chapter above the listener's own
 * right under the top bar (an offset above the item, rather than a second scroll back down).
 */
private fun CoroutineScope.jumpToChapters(
    listState: LazyListState,
    state: BookDetailsUiState,
    switchIndex: Int,
    barBottomPx: Float,
) {
    val current = state.currentChapterIndex.takeIf { state.hasProgress || state.isPlayingBook } ?: -1
    // the switch sits right above the first chapter, so switch + n is the chapter before the n-th
    val target = if (current > 0) switchIndex + current else switchIndex
    launch { listState.animateScrollToItem(index = target, scrollOffset = -barBottomPx.roundToInt()) }
}
