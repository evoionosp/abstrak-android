package org.evoionosp.abstrak.presentation.player
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.presentation.ui.download.ChapterDownloadAction

sealed interface PlayerAction {
    data object TogglePlayPause : PlayerAction

    data object SeekBackward : PlayerAction

    data object SeekForward : PlayerAction

    data class SeekTo(
        val positionMs: Long,
    ) : PlayerAction

    data object PreviousChapter : PlayerAction

    data object NextChapter : PlayerAction

    /** A chapter picked in the chapters sheet showing [audiobookId]'s chapters. */
    data class PlayChapter(
        val audiobookId: String,
        val chapter: AudiobookChapter,
    ) : PlayerAction

    data class SetSpeed(
        val speed: Float,
    ) : PlayerAction

    data class ArmSleepTimer(
        val minutes: Int,
    ) : PlayerAction

    data object ArmSleepEndOfChapter : PlayerAction

    data class SaveSleepTimerMinutes(
        val minutes: Int,
    ) : PlayerAction

    data object CancelSleepTimer : PlayerAction

    /** Bookmarks where playback is now. */
    data object AddBookmark : PlayerAction

    /** Goes to a bookmark, keeping play or pause as it was. */
    data class OpenBookmark(
        val bookmark: Bookmark,
    ) : PlayerAction

    /** Opens the rename dialog for a bookmark, or closes it with null. */
    data class RequestRenameBookmark(
        val bookmark: Bookmark?,
    ) : PlayerAction

    data class RenameBookmark(
        val bookmark: Bookmark,
        val title: String,
    ) : PlayerAction

    data class DeleteBookmark(
        val bookmark: Bookmark,
    ) : PlayerAction

    /** Reads bookmarks made on other devices (the bookmarks sheet opening). */
    data object RefreshBookmarks : PlayerAction

    /** A chapter's download button in the chapters sheet showing [audiobookId]'s chapters. */
    data class ChapterDownload(
        val audiobookId: String,
        val action: ChapterDownloadAction,
    ) : PlayerAction

    data object ConfirmChapterDelete : PlayerAction

    /** The listener confirmed going to the chapter or bookmark they picked. */
    data object ConfirmPlayFrom : PlayerAction

    data object DismissPlayFrom : PlayerAction

    data object DismissChapterDelete : PlayerAction
}
