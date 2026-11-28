package org.evoionosp.abstrak.domain.audiobook.usecase

import javax.inject.Inject
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.time.WallClock

/**
 * Puts a book at a place as if it was listened to just now: Mark finished (at its end), Reset
 * progress and Mark not finished (at its start), and their Undo. It saves like any progress save,
 * on the device first and queued for the server when it can't be reached, and, being the newest,
 * wins over older progress on either side. The book should not be loaded in the player, whose own
 * saves would follow it.
 */
class SetBookPositionUseCase
    @Inject
    constructor(
        private val savePlaybackProgress: SavePlaybackProgressUseCase,
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val clock: WallClock,
    ) {
        /**
         * False when no one is signed in, so nothing could be saved. [finishedAtMillis] keeps an
         * earlier finish time when finishing it again (Undo); by default it finished now.
         */
        suspend operator fun invoke(
            libraryId: String,
            audiobookId: String,
            positionSeconds: Double,
            totalSeconds: Double?,
            finishedAtMillis: Long? = null,
        ): Boolean {
            val session = getValidSessionUseCase() ?: return false
            savePlaybackProgress(
                baseUrl = session.baseUrl,
                accessToken = session.accessToken,
                libraryId = libraryId,
                audiobookId = audiobookId,
                absoluteSeconds = positionSeconds.coerceAtLeast(0.0),
                totalSeconds = totalSeconds,
                updatedAtMillis = clock.nowMillis(),
                finishedAtMillis = finishedAtMillis,
            )
            return true
        }
    }
