package org.evoionosp.abstrak.playback.connection

import androidx.media3.common.C
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressSyncPolicy
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase

/** Saves where the loaded book is, by [ProgressSyncPolicy], and only for the sign-in it loaded under. */
internal class ProgressSaver(
    private val player: BookPlayer,
    private val progressReadOrder: ProgressReadOrder,
    private val getValidSession: GetValidSessionUseCase,
    private val savePlaybackProgress: SavePlaybackProgressUseCase,
) {
    private class Place(
        val signInKey: String,
        val libraryId: String,
        val audiobookId: String,
        val seconds: Double,
        val totalSeconds: Double?,
        val takenAtMs: Long,
        /** Where this read falls among every progress read in the app ([ProgressReadOrder]). */
        val readOrder: Long,
    )

    /** Saves the place in the background; [force] saves one the book hasn't played long enough for. */
    fun save(force: Boolean = false) {
        val place = placeToSave(force) ?: return
        player.scope.launch { send(place) }
    }

    /** Saves the place, and returns once that's done. */
    suspend fun saveNow() {
        placeToSave(force = false)?.let { send(it) }
    }

    /** The book played for another second. */
    fun onPlayedSecond() {
        val book = player.book ?: return
        book.secondsPlayed++
        book.secondsSinceSave++
        if (book.secondsSinceSave < ProgressSyncPolicy.INTERVAL_SECONDS) return
        book.secondsSinceSave = 0
        save()
    }

    private fun placeToSave(force: Boolean): Place? {
        val book = player.book ?: return null
        // the player hasn't the resumed book's items yet: its place would be the empty player's
        if (book.isResuming || player.serverPlace?.holdsSaves == true) return null
        val controller = player.controller ?: return null
        if (controller.currentMediaItemIndex == C.INDEX_UNSET) return null
        if (!force && book.secondsPlayed < ProgressSyncPolicy.INTERVAL_SECONDS) return null
        val seconds = player.bookSeconds()
        val takenAtMs = player.clock.nowMillis()
        player.markPlaceUpdated(takenAtMs)
        // as it's sent: the place and the save's lastUpdate
        book.onSaved(PlaybackProgress(seconds, null, false, lastUpdateMillis = takenAtMs))
        return Place(
            signInKey = book.signInKey,
            libraryId = book.audiobook.libraryId,
            audiobookId = book.id,
            seconds = seconds,
            totalSeconds = book.totalSeconds.takeIf { it > 0 },
            takenAtMs = takenAtMs,
            readOrder = progressReadOrder.next(),
        )
    }

    private suspend fun send(place: Place) {
        val session = getValidSession() ?: return
        if (session.signInKey != place.signInKey) return
        if (session.baseUrl.isBlank() || session.accessToken.isBlank()) return
        savePlaybackProgress(
            baseUrl = session.baseUrl,
            accessToken = session.accessToken,
            libraryId = place.libraryId,
            audiobookId = place.audiobookId,
            absoluteSeconds = place.seconds,
            totalSeconds = place.totalSeconds,
            updatedAtMillis = place.takenAtMs,
            readOrder = place.readOrder,
        )
    }
}
