package org.evoionosp.abstrak.presentation.ui.book

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionUseCase
import org.evoionosp.abstrak.playback.PlaybackConnection

/** Where a book is: its position, and whether (and when) it was finished. */
data class BookPlace(
    val positionSeconds: Double,
    val isFinished: Boolean,
    val finishedAtMillis: Long? = null,
)

/**
 * Moves a book from outside the player (Mark finished, Reset progress, Mark not finished) and back
 * (their Undo). The work runs in the app's scope, so leaving the screen that asked neither cancels
 * the save nor turns an Undo still on the snackbar into nothing. The player stops first when it has
 * the book, so its own saves don't follow.
 */
@Singleton
class BookPlaceEditor
    @Inject
    constructor(
        private val playbackConnection: PlaybackConnection,
        private val setBookPosition: SetBookPositionUseCase,
        @param:Named("application_scope") private val scope: CoroutineScope,
    ) {
        /** Moves [audiobookId] from [from] to [place]; [onResult] hears whether the change was kept. */
        fun move(
            libraryId: String,
            audiobookId: String,
            from: BookPlace,
            place: BookPlace,
            totalSeconds: Double?,
            onResult: (SetBookPositionResult) -> Unit = {},
        ) {
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == audiobookId
            ) {
                playbackConnection.stopWithoutSaving()
            }
            scope.launch {
                // a finished book is saved at its end, so its position says so on every device
                val position = if (place.isFinished && totalSeconds != null) totalSeconds else place.positionSeconds
                val result =
                    setBookPosition(
                        libraryId = libraryId,
                        audiobookId = audiobookId,
                        positionSeconds = position,
                        totalSeconds = totalSeconds,
                        finishedAtMillis = place.finishedAtMillis.takeIf { place.isFinished },
                        // from finished back into the book (Undo of Mark finished) takes two sends
                        unfinishFirst = from.isFinished && !place.isFinished && position > 0.0,
                    )
                onResult(result)
            }
        }
    }
