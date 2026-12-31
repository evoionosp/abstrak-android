package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.session.LoginSession

/**
 * The book in the player, and what has come of it since it loaded. All of it goes when another book loads or the
 * player stops ([release]), so nothing of the last book is left for the next.
 */
internal class LoadedBook(
    val audiobook: Audiobook,
    detail: AudiobookDetail,
    val totalSeconds: Double,
    /** The tracks the player plays from the device, with their files. */
    var localTracks: Map<Int, String>,
    session: LoginSession,
    connectionScope: CoroutineScope,
) {
    /** For the work that is about this book alone. */
    val scope = CoroutineScope(connectionScope.coroutineContext + SupervisorJob(connectionScope.coroutineContext.job))
    val id: String = audiobook.id
    val chapters: List<AudiobookChapter> = detail.chapters
    val tracks: List<AudiobookTrack> = detail.tracks
    val accountKey: String = session.accountKey

    /** The sign-in it loaded under: its place is saved for no other. */
    val signInKey: String = session.signInKey

    /**
     * The device's place it starts from for a controller outside the app, from when the session is handed the book
     * until its player has it.
     */
    var resumesFrom: PlaybackProgress? = null
    val isResuming: Boolean get() = resumesFrom != null
    var secondsPlayed = 0
    var secondsSinceSave = 0

    /** When it last stopped playing. */
    var pausedAtMs: Long? = null

    /** After a long pause another device may have moved the book on. */
    fun isPausedLongAgo(nowMs: Long): Boolean =
        pausedAtMs?.let { nowMs - it > ResolveResumePositionUseCase.LONG_PAUSE_MILLIS } == true

    /** A place picked while paused is the newest there is: the pause counts from there. */
    fun restartPause(nowMs: Long) {
        if (pausedAtMs != null) pausedAtMs = nowMs
    }

    private val latestSaves = ArrayDeque<PlaybackProgress>()

    /** The latest places saved for it: this phone's own, should they come back from the server. */
    val ownSaves: List<PlaybackProgress> get() = latestSaves.toList()

    fun onSaved(place: PlaybackProgress) {
        latestSaves.addLast(place)
        while (latestSaves.size > MAX_OWN_SAVES) latestSaves.removeFirst()
    }

    fun release() = scope.cancel()

    private companion object {
        /** Saves at most this far back can come back from the server, the rest being older than the place since. */
        const val MAX_OWN_SAVES = 64
    }
}
