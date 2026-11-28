package org.evoionosp.abstrak.presentation.ui.book

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.playback.PlaybackConnection

/** Where a book is: its position, and whether (and when) it was finished. */
data class BookPlace(
    val positionSeconds: Double,
    val isFinished: Boolean,
    val finishedAtMillis: Long? = null,
)

/** What became of a move, and the sign-in it was made for: an Undo of it has to be for the same one. */
data class BookPlaceMove(
    val result: ProgressSaveResult,
    val signInKey: String?,
)

/**
 * Moves a book from outside the player (Mark finished, Reset progress, Mark not finished) and back
 * (their Undo). The work runs in the app's scope, so leaving the screen that asked neither cancels
 * the save nor turns an Undo still on the snackbar into nothing. The player stops first when it has
 * the book, so its own saves don't follow. A move is made for the sign-in current when it's asked
 * for, and an Undo passes that sign-in back, so it can't act for whoever signed in since.
 *
 * The work runs on the main thread (the use cases it calls are main-safe), so the screen hears back
 * there, where its state lives, not on the app scope's background threads.
 */
@Singleton
class BookPlaceEditor
    @Inject
    constructor(
        private val playbackConnection: PlaybackConnection,
        private val setBookPosition: SetBookPositionUseCase,
        private val getCurrentSession: GetCurrentSessionUseCase,
        @param:Named("application_scope") private val scope: CoroutineScope,
        @param:Named("main") private val mainDispatcher: CoroutineDispatcher,
    ) {
        /**
         * Moves [audiobookId] from [from] to [place], for [signInKey] (an Undo's), else for whoever is
         * signed in now; [onResult] hears on the main thread whether the change was kept, and for
         * which sign-in.
         */
        fun move(
            libraryId: String,
            audiobookId: String,
            from: BookPlace,
            place: BookPlace,
            totalSeconds: Double?,
            signInKey: String? = null,
            onResult: (BookPlaceMove) -> Unit = {},
        ) {
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == audiobookId
            ) {
                playbackConnection.stopWithoutSaving()
            }
            scope.launch(mainDispatcher) {
                val forSignIn =
                    signInKey ?: getCurrentSession()?.signInKey
                        ?: return@launch onResult(BookPlaceMove(ProgressSaveResult.NOT_SAVED, null))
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
                        expectedSignInKey = forSignIn,
                    )
                onResult(BookPlaceMove(result, forSignIn))
            }
        }
    }
