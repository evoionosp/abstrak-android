package org.evoionosp.abstrak.presentation.bookdetails
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.presentation.ui.book.PlayFromDialog
import org.evoionosp.abstrak.presentation.ui.bookmark.RenameBookmarkDialog
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadTargetDialog
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents
import org.evoionosp.abstrak.presentation.ui.message.ShowSheetMessages

@Composable
fun BookDetailsRoute(
    onBackClick: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    themeFromCover: Boolean = true,
    viewModel: BookDetailsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var openSheet by rememberSaveable { mutableStateOf(BookSheet.NONE) }
    val chapterSnackbar = remember { SnackbarHostState() }
    val bookmarkSnackbar = remember { SnackbarHostState() }
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            BookDetailsUiEvent.OpenPlayer -> {
                // a sheet is a window of its own, and would sit over the player
                openSheet = BookSheet.NONE
                onOpenPlayer()
            }
        }
    }
    ShowSheetMessages(
        messages = viewModel.chapterDownloadMessages,
        sheetOpen = openSheet == BookSheet.CHAPTERS,
        sheetSnackbar = chapterSnackbar,
    )
    ShowSheetMessages(
        messages = viewModel.bookmarkMessages,
        sheetOpen = openSheet == BookSheet.BOOKMARKS,
        sheetSnackbar = bookmarkSnackbar,
    )
    BookDetailsScreen(
        state = uiState,
        onBackClick = onBackClick,
        onAction = { action ->
            when (action) {
                BookDetailsAction.Play -> {
                    viewModel.playBook()
                }

                BookDetailsAction.Pause -> {
                    viewModel.pause()
                }

                is BookDetailsAction.PlayChapter -> {
                    viewModel.playChapter(action.chapter)
                }

                BookDetailsAction.DownloadBook -> {
                    viewModel.downloadBook()
                }

                BookDetailsAction.CancelBookDownload -> {
                    viewModel.cancelBookDownload()
                }

                BookDetailsAction.DeleteBookDownload -> {
                    viewModel.requestDeleteBook()
                }

                is BookDetailsAction.ChapterDownload -> {
                    viewModel.onChapterDownload(action.action)
                }

                is BookDetailsAction.OpenSheet -> {
                    if (action.sheet == BookSheet.BOOKMARKS) viewModel.refreshBookmarks()
                    openSheet = action.sheet
                }

                BookDetailsAction.MarkFinished -> {
                    viewModel.markFinished()
                }

                BookDetailsAction.ResetProgress -> {
                    viewModel.resetProgress()
                }

                BookDetailsAction.Retry -> {
                    viewModel.retry()
                }

                is BookDetailsAction.PlayBookmark -> {
                    viewModel.playBookmark(action.bookmark)
                }

                is BookDetailsAction.RenameBookmark -> {
                    viewModel.requestRenameBookmark(action.bookmark)
                }

                is BookDetailsAction.DeleteBookmark -> {
                    viewModel.deleteBookmark(action.bookmark)
                }
            }
        },
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
        themeFromCover = themeFromCover,
        openSheet = openSheet,
        chapterSnackbar = chapterSnackbar,
        bookmarkSnackbar = bookmarkSnackbar,
        overlays = { BookDetailsDialogs(uiState, viewModel) },
    )
}

@Composable
private fun BookDetailsDialogs(
    uiState: BookDetailsUiState,
    viewModel: BookDetailsViewModel,
) {
    uiState.pendingDelete?.let { target ->
        DeleteDownloadTargetDialog(
            target = target,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::dismissDelete,
            isDeleting = uiState.isDeletingDownload,
        )
    }
    uiState.pendingPlayFrom?.let { target ->
        PlayFromDialog(target = target, onConfirm = viewModel::confirmPlayFrom, onDismiss = viewModel::dismissPlayFrom)
    }
    uiState.bookmarkToRename?.let { bookmark ->
        RenameBookmarkDialog(
            bookmark = bookmark,
            onConfirm = { title -> viewModel.renameBookmark(bookmark, title) },
            onDismiss = { viewModel.requestRenameBookmark(null) },
        )
    }
}
