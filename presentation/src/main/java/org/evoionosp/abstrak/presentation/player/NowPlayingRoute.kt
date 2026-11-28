package org.evoionosp.abstrak.presentation.player
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.player.sheets.PlayerSheet
import org.evoionosp.abstrak.presentation.player.sheets.PlayerSheets
import org.evoionosp.abstrak.presentation.ui.book.PlayFromDialog
import org.evoionosp.abstrak.presentation.ui.bookmark.RenameBookmarkDialog
import org.evoionosp.abstrak.presentation.ui.bookmark.ShowBookmarkMessages
import org.evoionosp.abstrak.presentation.ui.download.DeleteDownloadDialog

@Composable
internal fun NowPlayingRoute(
    audiobook: Audiobook,
    onMinimize: () -> Unit,
    onOpenBookDetails: (Audiobook) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: NowPlayingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sleepTimerMinutes by viewModel.sleepTimerMinutes.collectAsStateWithLifecycle()
    var openSheet by rememberSaveable { mutableStateOf(PlayerSheet.NONE) }
    val bookmarkSnackbar = remember { SnackbarHostState() }
    ShowBookmarkMessages(
        messages = viewModel.bookmarkMessages,
        sheetOpen = openSheet == PlayerSheet.BOOKMARKS,
        sheetSnackbar = bookmarkSnackbar,
    )
    NowPlayingScreen(
        audiobook = audiobook,
        state = uiState,
        onAction = viewModel::onPlayerAction,
        onOpenSheet = { sheet ->
            if (sheet == PlayerSheet.BOOKMARKS) viewModel.refreshBookmarks()
            openSheet = sheet
        },
        onMinimize = onMinimize,
        onOpenBookDetails = { onOpenBookDetails(audiobook) },
        modifier = modifier,
    )
    PlayerSheets(
        openSheet = openSheet,
        state = uiState,
        persistedSleepMinutes = sleepTimerMinutes,
        bookmarkSnackbar = bookmarkSnackbar,
        onAction = viewModel::onPlayerAction,
        onDismiss = { openSheet = PlayerSheet.NONE },
    )
    uiState.pendingChapterDelete?.let { target ->
        DeleteDownloadDialog(
            itemNames = listOf(target.name),
            freedBytes = target.bytes,
            onConfirm = viewModel::confirmChapterDelete,
            onDismiss = viewModel::dismissChapterDelete,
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
    // a Rename tapped on the snackbar after Now Playing closed shouldn't pop up when it opens again
    DisposableEffect(viewModel) { onDispose { viewModel.requestRenameBookmark(null) } }
}

@Composable
internal fun MiniPlayerRoute(
    audiobook: Audiobook,
    modifier: Modifier = Modifier,
    viewModel: NowPlayingViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    MiniPlayer(
        audiobook = audiobook,
        chapterTitle = uiState.chapterTitle,
        isPlaying = uiState.playback.isPlaying,
        isLoading = uiState.isLoading,
        skipBackwardSeconds = uiState.preferences.skipBackwardSeconds,
        skipForwardSeconds = uiState.preferences.skipForwardSeconds,
        onAction = viewModel::onPlayerAction,
        modifier = modifier,
    )
}

private fun NowPlayingViewModel.onPlayerAction(action: PlayerAction) {
    when (action) {
        PlayerAction.TogglePlayPause -> togglePlayPause()
        PlayerAction.SeekBackward -> seekBackward()
        PlayerAction.SeekForward -> seekForward()
        is PlayerAction.SeekTo -> seekTo(action.positionMs)
        PlayerAction.PreviousChapter -> previousChapter()
        PlayerAction.NextChapter -> nextChapter()
        is PlayerAction.PlayChapter -> playChapter(action.chapter)
        is PlayerAction.SetSpeed -> setPlaybackSpeed(action.speed)
        is PlayerAction.ArmSleepTimer -> armSleepTimer(action.minutes)
        PlayerAction.ArmSleepEndOfChapter -> armSleepEndOfChapter()
        is PlayerAction.SaveSleepTimerMinutes -> saveSleepTimerMinutes(action.minutes)
        PlayerAction.CancelSleepTimer -> cancelSleepTimer()
        PlayerAction.AddBookmark -> addBookmark()
        is PlayerAction.OpenBookmark -> openBookmark(action.bookmark)
        is PlayerAction.RequestRenameBookmark -> requestRenameBookmark(action.bookmark)
        is PlayerAction.RenameBookmark -> renameBookmark(action.bookmark, action.title)
        is PlayerAction.DeleteBookmark -> deleteBookmark(action.bookmark)
        PlayerAction.RefreshBookmarks -> refreshBookmarks()
        is PlayerAction.ChapterDownload -> onChapterDownload(action.action)
        PlayerAction.ConfirmChapterDelete -> confirmChapterDelete()
        PlayerAction.DismissChapterDelete -> dismissChapterDelete()
        PlayerAction.ConfirmPlayFrom -> confirmPlayFrom()
        PlayerAction.DismissPlayFrom -> dismissPlayFrom()
    }
}
