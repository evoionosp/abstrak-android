package org.evoionosp.abstrak.presentation.player.sheets
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import org.evoionosp.abstrak.presentation.player.NowPlayingUiState
import org.evoionosp.abstrak.presentation.player.PlayerAction
import org.evoionosp.abstrak.presentation.player.chapterTitle
import org.evoionosp.abstrak.presentation.ui.bookmark.AddBookmarkButton
import org.evoionosp.abstrak.presentation.ui.bookmark.BookmarksSheet
import org.evoionosp.abstrak.presentation.ui.chapter.ChaptersSheet

enum class PlayerSheet {
    NONE,
    SPEED,
    CHAPTERS,
    SLEEP,
    BOOKMARKS,
}

@Composable
internal fun PlayerSheets(
    openSheet: PlayerSheet,
    state: NowPlayingUiState,
    persistedSleepMinutes: Int,
    onAction: (PlayerAction) -> Unit,
    onDismiss: () -> Unit,
    chapterSnackbar: SnackbarHostState = remember { SnackbarHostState() },
    bookmarkSnackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    when (openSheet) {
        PlayerSheet.NONE -> {
            Unit
        }

        PlayerSheet.SPEED -> {
            SpeedSheet(
                speed = state.playback.playbackSpeed,
                onSpeedChange = { onAction(PlayerAction.SetSpeed(it)) },
                onDismiss = onDismiss,
            )
        }

        PlayerSheet.CHAPTERS -> {
            // the book these chapters are, so a pick made as another book loads is turned down
            val bookId = state.playback.audiobook?.id
            ChaptersSheet(
                chapters = state.chapters,
                currentChapterIndex = state.currentChapterIndex,
                positionSeconds = state.playback.currentBookPositionSeconds,
                totalSeconds = state.totalSeconds,
                isPlaying = state.playback.isPlaying,
                chapterDownloads = state.chapterDownloads,
                onChapterClick = { chapter -> bookId?.let { onAction(PlayerAction.PlayChapter(it, chapter)) } },
                onDownloadAction = { action -> bookId?.let { onAction(PlayerAction.ChapterDownload(it, action)) } },
                onDismiss = onDismiss,
                snackbarHostState = chapterSnackbar,
            )
        }

        PlayerSheet.BOOKMARKS -> {
            BookmarksSheet(
                bookmarks = state.bookmarks,
                onOpen = { onAction(PlayerAction.OpenBookmark(it)) },
                onRename = { onAction(PlayerAction.RequestRenameBookmark(it)) },
                onDelete = { onAction(PlayerAction.DeleteBookmark(it)) },
                onDismiss = onDismiss,
                snackbarHostState = bookmarkSnackbar,
                addButton = {
                    AddBookmarkButton(
                        positionSeconds = state.playback.currentBookPositionSeconds,
                        onClick = { onAction(PlayerAction.AddBookmark) },
                    )
                },
            )
        }

        PlayerSheet.SLEEP -> {
            SleepSheet(
                sleepTimer = state.playback.sleepTimer,
                sleepRemainingMs = state.playback.sleepRemainingMs,
                currentChapterTitle = state.chapterTitle(),
                endOfChapterAvailable = state.endOfChapterAvailable,
                persistedMinutes = persistedSleepMinutes,
                onAction = onAction,
                onDismiss = onDismiss,
            )
        }
    }
}
