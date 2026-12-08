package org.evoionosp.abstrak.presentation.ui.book

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.SetBookPositionUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetCurrentSessionUseCase
import org.evoionosp.abstrak.playback.PlaybackConnection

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
 * Moves a book from outside the player and back (Undo) in the app's scope, so leaving the screen cancels neither.
 * The work runs on the main thread (the use cases are main-safe), so the screen hears back where its state lives.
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
         * Acts for [signInKey] (an Undo's), else for whoever is signed in now; [onResult] runs on the main thread.
         * The job it returns is done once [onResult] has run.
         */
        fun move(
            libraryId: String,
            audiobookId: String,
            from: BookPlace,
            place: BookPlace,
            totalSeconds: Double?,
            signInKey: String? = null,
            onResult: (BookPlaceMove) -> Unit = {},
        ): Job {
            if (playbackConnection.playbackState.value.audiobook
                    ?.id == audiobookId
            ) {
                playbackConnection.stopWithoutSaving()
            }
            return scope.launch(mainDispatcher) {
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
