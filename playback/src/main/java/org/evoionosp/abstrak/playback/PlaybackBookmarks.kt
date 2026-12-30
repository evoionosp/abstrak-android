package org.evoionosp.abstrak.playback

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.media3.session.SessionCommand
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveAudiobookDetailUseCase
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkUseCase
import timber.log.Timber

object PlaybackCommands {
    const val ACTION_ADD_BOOKMARK = "org.evoionosp.abstrak.playback.ADD_BOOKMARK"

    val ADD_BOOKMARK = SessionCommand(ACTION_ADD_BOOKMARK, Bundle.EMPTY)
}

/** Bookmarks the playing book from outside the app's screens: the notification, lock screen or other controllers. */
@Singleton
class PlaybackBookmarks
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val playbackConnection: PlaybackConnection,
        private val observeAudiobookDetail: ObserveAudiobookDetailUseCase,
        private val addBookmark: AddBookmarkUseCase,
    ) {
        /** Null when no book is loaded, or one is still loading (which says so). */
        suspend fun addAtPlaybackPosition(): AddBookmarkResult? {
            val state = playbackConnection.playbackState.value
            if (state.isPreparing) {
                Timber.i("Showed warning BOOK_LOADING on Add bookmark")
                Toast.makeText(context, R.string.playback_bookmark_book_loading, Toast.LENGTH_SHORT).show()
                return null
            }
            val audiobook = state.audiobook ?: return null
            val positionSeconds = playbackConnection.currentBookPositionSeconds() ?: state.currentBookPositionSeconds
            val chapters = observeAudiobookDetail(audiobook.libraryId, audiobook.id).first()?.chapters.orEmpty()
            val result = addBookmark(audiobook.id, audiobook.title, chapters, positionSeconds)
            val message =
                when (result) {
                    is AddBookmarkResult.Added -> {
                        context.getString(
                            R.string.playback_bookmark_added,
                            result.bookmark.title,
                        )
                    }

                    is AddBookmarkResult.AlreadyBookmarked -> {
                        context.getString(R.string.playback_bookmark_already_here)
                    }

                    is AddBookmarkResult.Failed -> {
                        Timber.w(result.cause, "Adding a bookmark to %s failed", audiobook.id)
                        Timber.i("Showed error NOT_SAVED on Add bookmark")
                        context.getString(R.string.playback_bookmark_not_saved)
                    }
                }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            return result
        }
    }
