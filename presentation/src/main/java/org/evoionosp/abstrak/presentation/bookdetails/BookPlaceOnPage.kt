package org.evoionosp.abstrak.presentation.bookdetails

import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.book.BookPlace
import org.evoionosp.abstrak.presentation.ui.book.BookPlaceEditor
import org.evoionosp.abstrak.presentation.ui.message.ShownErrors
import org.evoionosp.abstrak.presentation.ui.message.SnackbarAction
import org.evoionosp.abstrak.presentation.ui.message.SnackbarController
import org.evoionosp.abstrak.presentation.ui.message.SnackbarMessage
import org.evoionosp.abstrak.presentation.ui.message.UiText

/** The place the page shows for the book when the player has none newer. */
internal data class ShownPlace(
    val seconds: Double = 0.0,
    val isFinished: Boolean = false,
    val finishedAtMillis: Long? = null,
    /** When it's from: the record's lastUpdate, or the page's own change. */
    val updatedAtMillis: Long = 0L,
)

/**
 * Where the listener is in the book as its page shows it: the device's record, or a change made on the page (Mark
 * finished, Reset progress, an Undo), which shows at once and saves behind it. [editor] saves in the app's scope, so
 * leaving the page cancels neither a change nor its Undo.
 */
internal class BookPlaceOnPage(
    private val libraryId: String,
    private val audiobookId: String,
    private val editor: BookPlaceEditor,
    private val snackbar: SnackbarController,
    private val clock: WallClock,
) {
    private val _place = MutableStateFlow(ShownPlace())
    val place: StateFlow<ShownPlace> = _place.asStateFlow()

    /** The page's current change, dated, so an older record of the book can't replace it. */
    private var pageChange: PlaybackProgress? = null

    /** Shows the device's [record] of the book, unless it's older than the page's own change: then it returns false. */
    fun showRecord(record: PlaybackProgress?): Boolean {
        val change = pageChange
        if (change != null && (record == null || ProgressMerge.isDeviceNewer(change, record))) return false
        val isFinished = record?.isFinished == true
        _place.value =
            ShownPlace(
                seconds = record?.resumeSeconds ?: 0.0,
                isFinished = isFinished,
                finishedAtMillis = record?.finishedAtMillis?.takeIf { isFinished },
                updatedAtMillis = record?.lastUpdateMillis ?: 0L,
            )
        return true
    }

    /** Moves the book [from] where it shows [to] a place, then says [message], with Undo. The job is done once saved. */
    fun change(
        from: BookPlace,
        to: BookPlace,
        totalSeconds: Double?,
        @StringRes message: Int,
    ): Job {
        val changeBefore = pageChange
        val change = to.changedNow(totalSeconds)
        show(to, change)
        return editor.move(libraryId, audiobookId, from = from, place = to, totalSeconds) { moved ->
            if (moved.result == ProgressSaveResult.NOT_SAVED) {
                show(from, changeBefore)
                ShownErrors.error("NOT_SAVED", "Book Details change")
                snackbar.error(R.string.book_details_change_not_saved)
                return@move
            }
            val undo =
                SnackbarAction(UiText.Resource(R.string.undo)) {
                    undo(from, to, change, totalSeconds, moved.signInKey)
                }
            snackbar.show(SnackbarMessage(UiText.Resource(message), duration = SnackbarDuration.Long, action = undo))
        }
    }

    /** For the sign-in that made the [change], or not at all. */
    private fun undo(
        from: BookPlace,
        to: BookPlace,
        change: PlaybackProgress,
        totalSeconds: Double?,
        signInKey: String?,
    ) {
        show(from, from.changedNow(totalSeconds))
        editor.move(libraryId, audiobookId, from = to, place = from, totalSeconds, signInKey) { undone ->
            if (undone.result == ProgressSaveResult.NOT_SAVED) {
                show(to, change)
                ShownErrors.error("NOT_SAVED", "Book Details undo")
                snackbar.error(R.string.book_details_undo_not_saved)
            }
        }
    }

    /** Shows [place], which [change] made: null once the page has no change of its own. */
    private fun show(
        place: BookPlace,
        change: PlaybackProgress?,
    ) {
        pageChange = change
        _place.value =
            ShownPlace(
                seconds = place.positionSeconds,
                isFinished = place.isFinished,
                finishedAtMillis = place.finishedAtMillis,
                updatedAtMillis = change?.lastUpdateMillis ?: _place.value.updatedAtMillis,
            )
    }

    private fun BookPlace.changedNow(totalSeconds: Double?): PlaybackProgress =
        PlaybackProgress(
            currentTimeSeconds = positionSeconds,
            durationSeconds = totalSeconds,
            isFinished = isFinished,
            lastUpdateMillis = clock.nowMillis(),
            finishedAtMillis = finishedAtMillis,
        )
}
