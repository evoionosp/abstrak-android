package org.evoionosp.abstrak.playback.connection

import androidx.media3.common.Player
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.playback.PlaybackFailure
import org.evoionosp.abstrak.playback.PlaybackNotice
import org.evoionosp.abstrak.playback.StreamHealth
import timber.log.Timber

/** Where a book starts: a place picked, or where it was left, from [Resume.devicePlace] when that's at hand. */
internal sealed interface BookStart {
    data class At(
        val seconds: Double,
    ) : BookStart

    data class Resume(
        val devicePlace: PlaybackProgress? = null,
    ) : BookStart
}

/**
 * Loads a book into the player and plays it: its details, its tracks from the device or the server, and the place it
 * starts from. One at a time: the next one asked for takes over from one still on its way.
 */
internal class BookLoader(
    private val player: BookPlayer,
    private val saver: ProgressSaver,
    private val lastBook: ShownLastBook,
    private val sources: TrackSources,
    private val items: BookMediaItems,
    private val serverPlaces: ServerPlaceRequests,
    private val sleepTimer: SleepTimer,
    private val tell: (PlaybackNotice) -> Unit,
    private val connect: suspend () -> Player?,
    private val observeSession: ObserveSessionUseCase,
    private val preparePlayback: PreparePlaybackUseCase,
    private val resolveLocalTracks: ResolveLocalTracksUseCase,
    private val observeBookProgress: ObserveBookProgressUseCase,
    private val connectivityObserver: ConnectivityObserver,
    private val streamHealth: StreamHealth,
) {
    private var loading: Job? = null

    /** A place (book, seconds) picked while that book prepares: where it starts instead of where it was left. */
    private var pickedStart: Pair<String, Double>? = null

    fun play(
        audiobook: Audiobook,
        start: BookStart,
    ) {
        val shownAt =
            when (start) {
                is BookStart.At -> start.seconds
                is BookStart.Resume -> start.devicePlace?.currentTimeSeconds ?: audiobook.progressSeconds ?: 0.0
            }
        player.state.update {
            it.copy(
                audiobook = audiobook,
                isRestored = false,
                isPreparing = true,
                isBuffering = false,
                currentPositionMs = 0L,
                durationMs = 0L,
                currentBookPositionSeconds = shownAt,
            )
        }
        lastBook.stepAside()
        cancel()
        loading = player.scope.launch { if (!load(audiobook, start)) backToTheLastOne() }
    }

    fun pickStart(
        audiobookId: String,
        seconds: Double,
    ) {
        pickedStart = audiobookId to seconds
        player.state.update { it.copy(currentBookPositionSeconds = seconds) }
    }

    fun cancel() {
        loading?.cancel()
        loading = null
        pickedStart = null
    }

    /** What the player had before stands: the book in it, or else the last book, shown again. */
    private fun backToTheLastOne() {
        pickedStart = null
        if (player.book == null && lastBook.comeBack()) return
        player.state.update { it.copy(audiobook = player.book?.audiobook, isPreparing = false) }
        player.refresh()
    }

    private suspend fun load(
        audiobook: Audiobook,
        start: BookStart,
    ): Boolean {
        val controller = connect() ?: return couldNotPlay(audiobook, PlaybackFailure.UNKNOWN, "no playback service")
        player.pause()
        // queued on the device at once; its sending doesn't hold this book up
        saver.save()
        // a sleep timer set while the last book showed is for this book
        if (!lastBook.isBook(audiobook.id)) sleepTimer.cancel()
        // the session as the device has it: an expired token is renewed by the requests that need it, not here
        val session = observeSession().first()
        if (session == null) {
            Timber.i("Book %s can't play: no one is signed in", audiobook.id)
            return false
        }
        val detail = detailOf(audiobook, session) ?: return false
        val localTracks = resolveLocalTracks(audiobook.id, detail.tracks)
        val resume = (start as? BookStart.Resume)?.let { serverPlaces.resumePlace(audiobook, it.devicePlace) }
        // read after the last wait, so a chapter or bookmark picked while the book prepared counts
        val picked = pickedStart?.takeIf { it.first == audiobook.id }?.second
        pickedStart = null
        val startSeconds =
            picked
                ?: resume?.let { ResolveResumePositionUseCase.startSeconds(it.place) }
                ?: (start as BookStart.At).seconds
        val startAt = player.calculator.resolveSeekPosition(startSeconds, detail.tracks)
        val startTrack = detail.tracks.getOrNull(startAt.trackIndex)
        if (startTrack != null && startTrack.index !in localTracks && !connectivityObserver.isConnected()) {
            resume?.later?.cancel()
            return couldNotPlay(audiobook, PlaybackFailure.OFFLINE, "its track ${startTrack.index} isn't downloaded")
        }
        // a place picked, here or while it prepared, is the device's newest; a resumed one is its record's
        val placeDatedAtMs =
            resume?.place?.lastUpdateMillis?.takeIf { picked == null } ?: player.clock.nowMillis()
        val book = take(audiobook, detail, localTracks, session, startSeconds, placeDatedAtMs)
        controller.setMediaItems(items.of(book), startAt.trackIndex, startAt.offsetMs)
        controller.prepare()
        controller.play()
        player.state.update { it.copy(audiobook = audiobook, isPreparing = false) }
        player.refresh()
        sources.follow(book)
        resume?.later?.let { answer ->
            // a place picked while it prepared is where the listener wants to be
            if (picked == null) player.serverPlace?.followLate(resume.place, answer) else answer.cancel()
        }
        lastBook.remember(book, startSeconds, placeDatedAtMs)
        return true
    }

    /** The details the book plays by; null, once it said why, when it can't play. */
    private suspend fun detailOf(
        audiobook: Audiobook,
        session: LoginSession,
    ): AudiobookDetail? =
        when (
            val prepared =
                preparePlayback(session.baseUrl, session.accessToken, audiobook.libraryId, audiobook.id)
        ) {
            is PlaybackPreparation.Ready -> {
                prepared.detail
            }

            PlaybackPreparation.NoAudio -> {
                couldNotPlay(audiobook, PlaybackFailure.NO_AUDIO, "no tracks")
                null
            }

            is PlaybackPreparation.Failed -> {
                val failure = prepared.error.toPlaybackFailure()
                couldNotPlay(audiobook, failure, "loading its details: ${prepared.error}")
                null
            }
        }

    /** Makes [audiobook] the loaded book, starting at [startSeconds], a place from [placeDatedAtMs]. */
    fun take(
        audiobook: Audiobook,
        detail: AudiobookDetail,
        localTracks: Map<Int, String>,
        session: LoginSession,
        startSeconds: Double,
        placeDatedAtMs: Long,
    ): LoadedBook {
        lastBook.clear()
        val totalSeconds = player.calculator.totalDurationSeconds(audiobook, detail.tracks)
        val book = LoadedBook(audiobook, detail, totalSeconds, localTracks, session, player.scope)
        val serverPlace = ServerPlace(book, player, saver, serverPlaces, tell)
        player.take(book, serverPlace, startSeconds, placeDatedAtMs)
        streamHealth.onBookLoaded()
        serverPlace.followRecords(observeBookProgress(book.id).filterNotNull())
        Timber.i(
            "Book %s loaded at %d s, track %s: %d tracks, %d on the device",
            book.id,
            startSeconds.toLong(),
            detail.tracks
                .getOrNull(
                    player.calculator.resolveSeekPosition(startSeconds, detail.tracks).trackIndex,
                )?.index,
            detail.tracks.size,
            localTracks.size,
        )
        return book
    }

    private fun couldNotPlay(
        audiobook: Audiobook,
        failure: PlaybackFailure,
        why: String,
    ): Boolean {
        Timber.i("Book %s can't play: %s, %s", audiobook.id, failure, why)
        // gone from the server: it doesn't come back
        if (failure == PlaybackFailure.NOT_FOUND) lastBook.forget(audiobook.id)
        tell(PlaybackNotice.CouldNotPlay(failure))
        return false
    }

    private fun CatalogError.toPlaybackFailure(): PlaybackFailure =
        when (this) {
            CatalogError.CONNECTIVITY_UNAVAILABLE -> PlaybackFailure.OFFLINE
            CatalogError.LOCAL_NETWORK_ACCESS -> PlaybackFailure.LOCAL_NETWORK_ACCESS
            CatalogError.NOT_FOUND -> PlaybackFailure.NOT_FOUND
            CatalogError.AUTH, CatalogError.NETWORK, CatalogError.UNKNOWN -> PlaybackFailure.SERVER
            CatalogError.NO_AUDIOBOOK_LIBRARIES, CatalogError.SUPERSEDED -> PlaybackFailure.UNKNOWN
        }
}
