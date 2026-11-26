package org.evoionosp.abstrak.presentation.bookdetails.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsAction
import org.evoionosp.abstrak.presentation.bookdetails.BookDetailsUiState
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarkRow
import org.evoionosp.abstrak.presentation.ui.chapter.ChapterRow
import org.evoionosp.abstrak.presentation.ui.chapter.ChapterRowDefaults
import org.evoionosp.abstrak.presentation.ui.chapter.chapterProgressLabel
import org.evoionosp.abstrak.presentation.ui.download.DownloadIconButton
import org.evoionosp.abstrak.presentation.ui.download.DownloadUiState

/** The lists under a book's details. */
internal enum class BookList {
    CHAPTERS,
    BOOKMARKS,
}

/**
 * Chapters or bookmarks, as connected toggle buttons, once the book has bookmarks; until then a
 * plain Chapters heading.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BookListSwitch(
    selected: BookList,
    bookmarkCount: Int,
    onSelect: (BookList) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bookmarkCount == 0) {
        Text(
            text = stringResource(R.string.now_playing_chapters),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = modifier.padding(vertical = 8.dp),
        )
        return
    }
    val description = stringResource(R.string.book_details_lists_desc)
    Row(
        modifier = modifier.fillMaxWidth().semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        ToggleButton(
            checked = selected == BookList.CHAPTERS,
            onCheckedChange = { onSelect(BookList.CHAPTERS) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                contentDescription = null,
                modifier = Modifier.size(ToggleButtonDefaults.IconSize),
            )
            Spacer(modifier = Modifier.size(ToggleButtonDefaults.IconSpacing))
            Text(text = stringResource(R.string.now_playing_chapters), maxLines = 1)
        }
        ToggleButton(
            checked = selected == BookList.BOOKMARKS,
            onCheckedChange = { onSelect(BookList.BOOKMARKS) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Rounded.Bookmarks,
                contentDescription = null,
                modifier = Modifier.size(ToggleButtonDefaults.IconSize),
            )
            Spacer(modifier = Modifier.size(ToggleButtonDefaults.IconSpacing))
            Text(text = stringResource(R.string.book_details_bookmarks_count, bookmarkCount), maxLines = 1)
        }
    }
}

/** The chapters, the listener's own marked, each with its download button. */
internal fun LazyListScope.bookChapterItems(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    horizontalPadding: Dp,
) {
    if (state.chapters.isEmpty()) {
        item(key = "no-chapters", contentType = "empty") {
            EmptyListText(
                text = stringResource(R.string.now_playing_chapters_empty),
                horizontalPadding = horizontalPadding,
            )
        }
        return
    }
    itemsIndexed(
        items = state.chapters,
        key = { index, _ -> "chapter-$index" },
        contentType = { _, _ -> "chapter" },
    ) { index, chapter ->
        val isCurrent = index == state.currentChapterIndex && (state.hasProgress || state.isPlayingBook)
        ChapterRow(
            chapter = chapter,
            isCurrent = isCurrent,
            onPlay = { onAction(BookDetailsAction.PlayChapter(chapter)) },
            contentPadding = ChapterRowDefaults.contentPadding(horizontal = horizontalPadding),
            supporting =
                if (isCurrent) {
                    chapterProgressLabel(state.chapters, index, state.progressSeconds, state.totalSeconds)
                } else {
                    null
                },
            trailing = {
                DownloadIconButton(
                    state = state.chapterDownloads.getOrElse(index) { DownloadUiState() },
                    onDownload = { onAction(BookDetailsAction.DownloadChapter(index)) },
                    onCancel = { onAction(BookDetailsAction.CancelChapterDownload(index)) },
                    onDelete = { onAction(BookDetailsAction.DeleteChapterDownload(index)) },
                )
            },
        )
    }
}

/** The book's bookmarks: tap to play from one, or rename or delete it from its menu. */
internal fun LazyListScope.bookBookmarkItems(
    state: BookDetailsUiState,
    onAction: (BookDetailsAction) -> Unit,
    horizontalPadding: Dp,
) {
    items(
        items = state.bookmarks,
        key = { "bookmark-${it.timeSeconds}" },
        contentType = { "bookmark" },
    ) { bookmark ->
        BookmarkRow(
            bookmark = bookmark,
            onClick = { onAction(BookDetailsAction.PlayBookmark(bookmark)) },
            onRename = { onAction(BookDetailsAction.RenameBookmark(bookmark)) },
            onDelete = { onAction(BookDetailsAction.DeleteBookmark(bookmark)) },
            contentPadding = ChapterRowDefaults.contentPadding(horizontal = horizontalPadding),
        )
    }
}

@Composable
private fun EmptyListText(
    text: String,
    horizontalPadding: Dp,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 12.dp),
    )
}
