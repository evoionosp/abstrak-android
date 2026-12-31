package org.evoionosp.abstrak.presentation.bookdetails

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarksSheet
import org.evoionosp.abstrak.presentation.ui.chapter.ChaptersSheet

enum class BookSheet {
    NONE,
    CHAPTERS,
    BOOKMARKS,
}

/** The chapters and bookmarks sheets Now Playing shows too; bookmarks can be added only in Now Playing. */
@Composable
internal fun BookDetailsSheets(
    openSheet: BookSheet,
    state: BookDetailsUiState,
    chapterSnackbar: SnackbarHostState,
    bookmarkSnackbar: SnackbarHostState,
    onAction: (BookDetailsAction) -> Unit,
) {
    val dismiss = { onAction(BookDetailsAction.OpenSheet(BookSheet.NONE)) }
    when (openSheet) {
        BookSheet.NONE -> {
            Unit
        }

        BookSheet.CHAPTERS -> {
            ChaptersSheet(
                chapters = state.chapters,
                // a book not started has no chapter of the listener's yet
                currentChapterIndex =
                    state.currentChapterIndex.takeIf { state.hasProgress || state.isPlayingBook } ?: -1,
                positionSeconds = state.progressSeconds,
                totalSeconds = state.totalSeconds,
                isPlaying = state.isPlaying,
                chapterDownloads = state.chapterDownloads,
                onChapterClick = { onAction(BookDetailsAction.PlayChapter(it)) },
                onDownloadAction = { onAction(BookDetailsAction.ChapterDownload(it)) },
                onDismiss = dismiss,
                snackbarHostState = chapterSnackbar,
                notice = offlineNotice(state),
                canPlay = state.canPlay,
                canDownload = state.canDownload,
            )
        }

        BookSheet.BOOKMARKS -> {
            BookmarksSheet(
                bookmarks = state.bookmarks,
                onOpen = { onAction(BookDetailsAction.PlayBookmark(it)) },
                onRename = { onAction(BookDetailsAction.RenameBookmark(it)) },
                onDelete = { onAction(BookDetailsAction.DeleteBookmark(it)) },
                onDismiss = dismiss,
                snackbarHostState = bookmarkSnackbar,
                // what's partly downloaded still plays from its bookmarks, as Play plays it
                notice = offlineNotice(state).takeIf { !state.canPlay },
                canPlay = state.canPlay,
            )
        }
    }
}
