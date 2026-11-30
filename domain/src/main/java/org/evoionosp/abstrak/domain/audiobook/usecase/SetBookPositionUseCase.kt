package org.evoionosp.abstrak.domain.audiobook.usecase

import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock

/**
 * Puts a book at a place as if it was listened to just now: Mark finished, Reset progress and their Undo.
 * The player should stop the book first, or its own saves follow.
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
         * [finishedAtMillis] keeps an earlier finish time (Undo), and [unfinishFirst] takes back a finished book.
         * [expectedSignInKey] is the sign-in the change was made for: after any other sign-in, nothing is saved.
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
