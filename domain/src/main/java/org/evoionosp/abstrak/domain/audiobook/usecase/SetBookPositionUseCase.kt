package org.evoionosp.abstrak.domain.audiobook.usecase

import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock

/**
 * Puts a book at a place as if it was listened to just now: Mark finished (at its end), Reset
 * progress and Mark not finished (at its start), and their Undo. It saves like any progress save,
 * on the device first and queued for the server when it can't be reached, and, being the newest,
 * wins over older progress on either side. The player should stop the book first, or its own saves
 * follow.
 */
class SetBookPositionUseCase
    @Inject
    constructor(
        private val savePlaybackProgress: SavePlaybackProgressUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val readOrder: ProgressReadOrder,
        private val clock: WallClock,
    ) {
        /**
         * [finishedAtMillis] keeps an earlier finish time when finishing it again (Undo); by default
         * it finished now. [unfinishFirst]: the book is finished and this puts it back at a place in
         * it (Undo of Mark finished), which Audiobookshelf takes only in two steps.
         * [expectedSignInKey] ties the change to the sign-in it was made for (an Undo of a change made
         * earlier): signed in since as anyone else, even the same account again, nothing is saved.
         */
        suspend operator fun invoke(
            libraryId: String,
            audiobookId: String,
            positionSeconds: Double,
            totalSeconds: Double?,
            finishedAtMillis: Long? = null,
            unfinishFirst: Boolean = false,
            expectedSignInKey: String? = null,
        ): ProgressSaveResult {
            // the moment it was asked for: a playback save read before it can't follow it
            val askedAtMillis = clock.nowMillis()
            val askedInOrder = readOrder.next()
            val session = getValidSessionUseCase() ?: return ProgressSaveResult.NOT_SAVED
            if (expectedSignInKey != null &&
                session.signInKey != expectedSignInKey
            ) {
                return ProgressSaveResult.NOT_SAVED
            }
            return savePlaybackProgress(
                baseUrl = session.baseUrl,
                accessToken = session.accessToken,
                libraryId = libraryId,
                audiobookId = audiobookId,
                absoluteSeconds = positionSeconds.coerceAtLeast(0.0),
                totalSeconds = totalSeconds,
                updatedAtMillis = askedAtMillis,
                readOrder = askedInOrder,
                finishedAtMillis = finishedAtMillis,
                unfinishFirst = unfinishFirst,
            )
        }
    }
