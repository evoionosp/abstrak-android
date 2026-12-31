package org.evoionosp.abstrak.playback.connection

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoredBook
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import timber.log.Timber

/**
 * Hands the session the last book, from the device alone, when a controller outside the app (a headset, the system's
 * media controls) plays with nothing loaded. Each wait on the way can outlast the sign-in or the book itself, so both
 * are read again after it.
 */
@OptIn(UnstableApi::class)
internal class LastBookResumption(
    private val player: BookPlayer,
    private val lastBook: ShownLastBook,
    private val loader: BookLoader,
    private val sources: TrackSources,
    private val items: BookMediaItems,
    private val serverPlaces: ServerPlaceRequests,
    private val connect: suspend () -> Player?,
    private val observeSession: ObserveSessionUseCase,
    private val resolveLocalTracks: ResolveLocalTracksUseCase,
    private val coverArtCache: CoverArtCache,
) {
    private val requests = mutableSetOf<Job>()

    /** See [PlaybackConnection.resumeLastBook][org.evoionosp.abstrak.playback.PlaybackConnection.resumeLastBook]. */
    suspend fun resume(forPlayback: Boolean): MediaItemsWithStartPosition? =
        coroutineScope {
            val request = coroutineContext.job
            requests += request
            try {
                val session = observeSession().first() ?: return@coroutineScope null
                lastBook.awaitBroughtBack(session.signInKey)
                if (forPlayback) itemsToPlay(session) else itemToShow(session)
            } finally {
                requests -= request
            }
        }

    /** A stop ends even a resumption whose player is still empty and already idle. */
    fun cancel() = requests.toList().forEach { it.cancel() }

    private suspend fun itemToShow(session: LoginSession): MediaItemsWithStartPosition? {
        val book = startableBook(session) ?: return null
        val cover = coverArtCache.cachedCover(book.audiobook.coverUrl)
        val latest = sameBookNow(session, book) ?: return null
        val detail = latest.detail ?: return null
        val start = player.calculator.resolveSeekPosition(latest.positionSeconds, detail.tracks)
        val track = detail.tracks[start.trackIndex]
        val item = items.forResumptionControls(latest.audiobook, detail, track, latest.positionSeconds, cover)
        return MediaItemsWithStartPosition(listOf(item), 0, start.offsetMs)
    }

    /** The book is the loaded one from here on, though the session's player gets its items only after this. */
    private suspend fun itemsToPlay(session: LoginSession): MediaItemsWithStartPosition? {
        val book = startableBook(session) ?: return null
        // the book is followed, and saved, through the app's own controller
        connect() ?: return null
        if (!isCurrent(session)) return null
        val localTracks = resolveLocalTracks(book.audiobook.id, book.detail?.tracks.orEmpty())
        val latest = sameBookNow(session, book) ?: return null
        val detail = latest.detail ?: return null
        val startSeconds = latest.positionSeconds
        val start = player.calculator.resolveSeekPosition(startSeconds, detail.tracks)
        loader.cancel()
        val loaded =
            loader.take(latest.audiobook, detail, localTracks, session, startSeconds, latest.placeUpdatedAtMillis)
        loaded.resumesFrom = lastBook.placeOf(latest)
        player.state.update {
            it.copy(
                audiobook = latest.audiobook,
                isRestored = false,
                isPreparing = true,
                isBuffering = false,
                currentBookPositionSeconds = startSeconds,
            )
        }
        return MediaItemsWithStartPosition(items.of(loaded), start.trackIndex, start.offsetMs)
    }

    /**
     * The session's player has the book's items now: it's loaded, as a load leaves it, and the server is asked whether
     * it has a newer place.
     */
    fun finish() {
        val book = player.book ?: return
        val startedFrom = book.resumesFrom ?: return
        book.resumesFrom = null
        player.state.update { it.copy(isPreparing = false) }
        player.refresh()
        sources.follow(book)
        serverPlaces.ask(book.id)?.let { player.serverPlace?.followLate(startedFrom, it) }
    }

    /** The last book, if it can start without asking the server for its tracks. */
    private suspend fun startableBook(session: LoginSession): RestoredBook? {
        if (!canResume(session)) return null
        val book = lastBook.onDevice() ?: return null
        if (!canResume(session)) return null
        if (book.canStartAtOnce) return book
        Timber.i("Book %s can't resume: the device doesn't know its tracks", book.audiobook.id)
        return null
    }

    /** [book] as the device has it after a wait; null when it's another one now, or can't resume any more. */
    private suspend fun sameBookNow(
        session: LoginSession,
        book: RestoredBook,
    ): RestoredBook? {
        val latest = lastBook.onDevice() ?: return null
        if (!canResume(session)) return null
        return latest.takeIf { it.audiobook.id == book.audiobook.id && it.detail?.tracks == book.detail?.tracks }
    }

    /** Not once another sign-in took over, nor with a book in the player, or on its way: a play plays that. */
    private suspend fun canResume(session: LoginSession): Boolean =
        isCurrent(session) && player.state.value.let { it.audiobook == null || it.isRestored }

    private suspend fun isCurrent(session: LoginSession): Boolean {
        val now = observeSession().first()
        currentCoroutineContext().ensureActive()
        return now?.signInKey == session.signInKey
    }
}
