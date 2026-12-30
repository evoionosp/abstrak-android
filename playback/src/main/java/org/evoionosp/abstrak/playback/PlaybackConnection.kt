package org.evoionosp.abstrak.playback
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.LateServerPlace
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressSyncPolicy
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.sync.SignOutFlush
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoredBook
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.model.Heard
import org.evoionosp.abstrak.domain.stats.usecase.RecordListeningUseCase
import timber.log.Timber

interface MediaControllerConnector {
    /** Throws when it can't connect; after [onDisconnected] runs, a new connection is needed. */
    suspend fun connect(onDisconnected: () -> Unit = {}): Player?
}

class SessionMediaControllerConnector
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : MediaControllerConnector {
        override suspend fun connect(onDisconnected: () -> Unit): Player? =
            suspendCancellableCoroutine { continuation ->
                val sessionToken =
                    SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val controllerFuture =
                    MediaController
                        .Builder(context, sessionToken)
                        .setListener(
                            object : MediaController.Listener {
                                override fun onDisconnected(controller: MediaController) = onDisconnected()
                            },
                        ).buildAsync()
                controllerFuture.addListener({
                    // a failed connection fails the call instead of leaving it waiting forever
                    continuation.resumeWith(runCatching { controllerFuture.get() })
                }, MoreExecutors.directExecutor())
                continuation.invokeOnCancellation { controllerFuture.cancel(true) }
            }
    }

@Singleton
class PlaybackConnection
    @Inject
    constructor(
        private val getValidSessionUseCase: GetValidSessionUseCase,
        private val calculator: PlaybackPositionCalculator,
        private val preparePlayback: PreparePlaybackUseCase,
        private val resolveResumePosition: ResolveResumePositionUseCase,
        private val savePlaybackProgress: SavePlaybackProgressUseCase,
        private val recordListening: RecordListeningUseCase,
        private val controllerConnector: MediaControllerConnector,
        private val connectionScope: CoroutineScope,
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val clock: PlaybackClock,
        private val appSettingsStore: AppSettingsStore,
        private val deleteFinishedChapterDownloads: DeleteFinishedChapterDownloadsUseCase,
        private val resolveLocalTracks: ResolveLocalTracksUseCase,
        private val observeBookDownloads: ObserveBookDownloadsUseCase,
        private val observeBookProgress: ObserveBookProgressUseCase,
        private val connectivityObserver: ConnectivityObserver,
        private val progressReadOrder: ProgressReadOrder,
        private val restoreLastBook: RestoreLastBookUseCase,
        private val lastBookStore: LastBookStore,
        private val chapterNavigator: ChapterNavigator,
        private val coverArtCache: CoverArtCache,
        private val localNetworkAccess: LocalNetworkAccess,
        private val streamHealth: StreamHealth,
    ) : LastBookRestore {
        private val _playbackState = MutableStateFlow(PlaybackState())
        val playbackState = _playbackState.asStateFlow()
        private val _notices = Channel<PlaybackNotice>(Channel.BUFFERED)

        /** News of the moment, a place from another device: dropped when nothing shows it, never told later. */
        private val momentaryNotices = MutableSharedFlow<PlaybackNotice>(extraBufferCapacity = MOMENTARY_NOTICE_BUFFER)
        val notices: Flow<PlaybackNotice> = merge(_notices.receiveAsFlow(), momentaryNotices)
        private var mediaController: Player? = null
        private var currentAudiobookId: String? = null
        private var currentSignInKey: String? = null
        private var currentLibraryId: String? = null
        private var currentChapters: List<AudiobookChapter> = emptyList()
        private var currentTracks: List<AudiobookTrack> = emptyList()
        private var currentTotalDurationSeconds: Double = 0.0
        private var listening: ListeningMeter? = null
        private var secondsSinceServerSave: Int = 0
        private var secondsPlayedSinceLoad: Int = 0
        private var sleepJob: Job? = null
        private var prepareJob: Job? = null
        private var retryJob: Job? = null
        private var loadedAudiobook: Audiobook? = null
        private var localTrackPaths: Map<Int, String> = emptyMap()
        private var localTracksJob: Job? = null
        private var lastTickBookSeconds: Double = 0.0
        private var lastTickAtMs: Long = 0L

        /** Whether the last sample came from listening: only then does playing off the end finish the last chapter. */
        private var sampledWhileListening = false

        /**
         * When the loaded book's place is from, on the clock that stamps each save's lastUpdate: the record it started
         * from, this device's last listening, seek or save, or the server's place it moved to. A record from elsewhere
         * is compared with it the way ProgressMerge compares records. [PlaybackState.placeUpdatedAtMillis] shows it.
         */
        private var positionUpdatedAtMs: Long = 0L
            set(value) {
                field = value
                _playbackState.update { it.copy(placeUpdatedAtMillis = value) }
            }

        /** True while this class pauses the player itself and saves for that pause on its own. */
        private var pausingHere = false

        /** True while this class seeks the player itself and saves for that seek on its own (or not at all). */
        private var seekingHere = false

        /** Own seeks (track, position) until the session reports them again; a controller reports each seek twice. */
        private val ownSeekLandings = ArrayDeque<Pair<Int, Long>>()

        /** The book is where the server's place put it, unmoved since: saving would only echo it, stamped now. */
        private var atPulledPlace = false

        /** A place (book, seconds) picked while that book prepares: where it starts instead of where it was left. */
        private var pickedStart: Pair<String, Double>? = null
        private val finishedChapters = mutableSetOf<Int>()
        private var autoDeleteFinishedDownloads: Boolean = false

        /** The last book, shown paused where it was left; nothing is loaded for it until it plays. */
        private var restored: RestoredBook? = null

        /** The shown place, including a seek's Finished flag, before its store write completes. */
        private var restoredProgress: PlaybackProgress? = null

        /** While the last book shows: follows Continue Listening's place for it, and the catalog in case it goes. */
        private var restoredJob: Job? = null

        /** True from handing the session the last book for a controller outside the app until the player has it. */
        private var resuming = false
        private val resumptionJobs = mutableSetOf<Job>()

        /** Where the book resumed for a controller outside the app started: the device's place, until the player has it. */
        private var resumedFrom: PlaybackProgress? = null

        /** The server's place, asked for as the book started from the device's, and what it does when it comes. */
        private var lateServerPlace: Job? = null

        /** When the server was last asked for the loaded book's place: a save since may have replaced it there. */
        private var lateAskedAtMs: Long = 0L

        /** The latest places saved for the loaded book since it loaded: this phone's own, should they come back. */
        private val ownSaves = ArrayDeque<PlaybackProgress>()

        /** The loaded book's record on the device, followed for a newer place from another device. */
        private var recordJob: Job? = null

        /** When the loaded book last stopped playing: after a long pause another device may have moved on. */
        private var pausedAtMs: Long? = null

        /** A seek skip made after a long pause, landed but not saved until the server has answered. */
        private var staleSkip: StaleSkip? = null

        /** A seek skip [from] a place the book paused at, dated as then, saved once [answer] comes: [settled] then. */
        private class StaleSkip(
            val from: PlaybackProgress,
            val answer: Deferred<PlaybackProgress?>,
            val settled: Job,
        )

        /** The server's place, asked for by a play after a long pause, while its answer is still to come. */
        private var longPauseAsk: LongPauseAsk? = null

        /**
         * The server's [answer] to a play after a long pause, asked as the book was at [startedFrom]. A seek skip made
         * before it comes takes it over, as its [skip] ([skipFromStalePlace]).
         */
        private class LongPauseAsk(
            val startedFrom: PlaybackProgress,
            val answer: Deferred<PlaybackProgress?>,
        ) {
            var skip: StaleSkip? = null
        }

        /** Play's wait for the server's place after a long pause; a pause or a place picked ends it. */
        private var resumeWait: Job? = null

        /** True while Play waits for the server's place: the player shows it as buffering. */
        private var waitingForServer = false

        /** True while this class plays the player itself, so its listener leaves that play to it. */
        private var playingHere = false

        /** The sign-in whose last book has come back, or is known not to: the startup and a resumption wait for it. */
        private val restoredFor = MutableStateFlow<String?>(null)

        private val connectMutex = Mutex()

        init {
            connectionScope.launch { controller() }
            followSignIns()
            startProgressUpdateLoop()
            observeAutoDeleteSetting()
            followStreamTrouble()
        }

        /** Loads that keep failing while the book plays on from what it has: news of the moment. */
        private fun followStreamTrouble() {
            connectionScope.launch {
                streamHealth.troubled.collect {
                    val controller = mediaController ?: return@collect
                    if (currentAudiobookId == null || controller.playbackState == Player.STATE_IDLE) return@collect
                    Timber.i("Book %s plays on, but more of it can't load", currentAudiobookId)
                    momentaryNotices.tryEmit(PlaybackNotice.StreamTrouble)
                }
            }
        }

        private fun observeAutoDeleteSetting() {
            connectionScope.launch {
                appSettingsStore.settings
                    .map { it.autoDeleteFinishedDownloads }
                    .distinctUntilChanged()
                    .collect { autoDeleteFinishedDownloads = it }
            }
        }

        /**
         * The loaded book's record on the device as it changes: a newer place that a refresh, or a queued save's
         * check, brings from another device moves the book while it's paused, by the rule of a late place
         * ([LateServerPlace]), this phone's own saves coming back excepted. Playing, it's the newest listening.
         */
        private fun followLoadedRecord(audiobookId: String) {
            recordJob?.cancel()
            recordJob =
                connectionScope.launch {
                    observeBookProgress(audiobookId).filterNotNull().collect { followRecord(audiobookId, it) }
                }
        }

        private fun followRecord(
            audiobookId: String,
            record: PlaybackProgress,
        ) {
            val controller = mediaController ?: return
            if (audiobookId != currentAudiobookId || currentTracks.isEmpty() || resuming) return
            if (_playbackState.value.isPreparing || controller.playWhenReady || controller.isPlaying) return
            // the server's answer to a skip after a long pause settles the place
            if (staleSkip != null) return
            val here = placeHere(controller)
            val late = LateServerPlace.of(here, record, ownSaves.toList(), isPlaying = false, here.currentTimeSeconds)
            if (late !is LateServerPlace.Move) return
            moveToServerPlace(controller, audiobookId, late.seconds)
            markPositionUpdated(record.lastUpdateMillis)
            momentaryNotices.tryEmit(PlaybackNotice.MovedToServerProgress(late.seconds))
        }

        /** Where the loaded book is, dated when that place is from. */
        private fun placeHere(controller: Player): PlaybackProgress =
            PlaybackProgress(
                currentTimeSeconds = currentAbsoluteSeconds(controller),
                durationSeconds = currentTotalDurationSeconds.takeIf { it > 0 },
                isFinished = false,
                lastUpdateMillis = positionUpdatedAtMs,
            )

        /** Moves the loaded book to a place the server has already, dated when it was listened to: nothing is saved. */
        private fun moveToServerPlace(
            controller: Player,
            audiobookId: String,
            seconds: Double,
        ) {
            val position = calculator.resolveSeekPosition(seconds, currentTracks)
            seekHere(position.trackIndex to position.offsetMs) {
                controller.seekTo(position.trackIndex, position.offsetMs)
            }
            atPulledPlace = true
            restartListeningSample(seconds)
            _playbackState.update { it.copy(currentBookPositionSeconds = seconds) }
            Timber.i("Book %s moved to the server's place, %d s", audiobookId, seconds.toLong())
        }

        /**
         * Asks the server where [audiobookId] is, in the background, while it starts from the device's place; null
         * offline, where there's no asking.
         */
        private fun askServerPlace(audiobookId: String): Deferred<PlaybackProgress?>? {
            if (!connectivityObserver.isConnected()) return null
            return connectionScope.async {
                try {
                    val session = getValidSessionUseCase() ?: return@async null
                    resolveResumePosition.fromServer(session.baseUrl, session.accessToken, audiobookId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Asking the server where book %s is failed", audiobookId)
                    null
                }
            }
        }

        /**
         * The server's place for the book loaded from [startedFrom], the device's, when it comes after the start. It
         * counts while the book is where it started or has played on from there, however slow the server is: a seek, a
         * skip or another book ends it ([lateServerPlace] is cancelled). Asked by a play after a long pause
         * ([longPause]), a seek skip takes it over instead.
         */
        private fun followLateServerPlace(
            audiobookId: String,
            startedFrom: PlaybackProgress,
            serverPlace: Deferred<PlaybackProgress?>,
            askedAtMs: Long = clock.nowMs(),
            longPause: LongPauseAsk? = null,
        ) {
            lateServerPlace?.cancel()
            lateServerPlace =
                connectionScope.launch {
                    try {
                        serverPlace.await()?.let { applyLateServerPlace(audiobookId, startedFrom, it, askedAtMs) }
                    } finally {
                        // a skip that took the answer over settles the place with it
                        if (longPause?.skip == null) serverPlace.cancel()
                    }
                }
        }

        private fun applyLateServerPlace(
            audiobookId: String,
            startedFrom: PlaybackProgress,
            server: PlaybackProgress,
            askedAtMs: Long,
        ) {
            val controller = mediaController ?: return
            if (audiobookId != currentAudiobookId || _playbackState.value.isPreparing || resuming) return
            val here = currentAbsoluteSeconds(controller)
            val saved = ownSaves.toList()
            // a save sent since the server was asked replaced its place there
            val savedOverIt = saved.any { it.lastUpdateMillis >= askedAtMs }
            when (val late = LateServerPlace.of(startedFrom, server, saved, controller.isPlaying, here)) {
                LateServerPlace.Ignore -> {
                    return
                }

                is LateServerPlace.Move -> {
                    moveToLateServerPlace(controller, audiobookId, late.seconds, savedOverIt)
                    momentaryNotices.tryEmit(PlaybackNotice.MovedToServerProgress(late.seconds))
                }

                is LateServerPlace.JumpAhead -> {
                    moveToLateServerPlace(controller, audiobookId, late.seconds, savedOverIt)
                    momentaryNotices.tryEmit(PlaybackNotice.JumpedAheadToServerPlace(late.seconds))
                }

                is LateServerPlace.OfferBehind -> {
                    Timber.i("Book %s stays ahead of the server's place, %d s", audiobookId, late.seconds.toLong())
                    momentaryNotices.tryEmit(PlaybackNotice.ServerPlaceBehind(audiobookId, late.seconds))
                }
            }
            markPositionUpdated(server.lastUpdateMillis)
        }

        /**
         * Moves to the server's late place. When this phone saved the book after the server read that place, its save
         * replaced the place there, so the place is saved again from here, or it would be lost.
         */
        private fun moveToLateServerPlace(
            controller: Player,
            audiobookId: String,
            seconds: Double,
            savedOverIt: Boolean,
        ) {
            moveToServerPlace(controller, audiobookId, seconds)
            if (!savedOverIt) return
            atPulledPlace = false
            saveCurrentProgressAsync()
        }

        /**
         * Signed out, the player stops, and the last book stays the account's: an expired session keeps the account's
         * data, and a logout forgets it itself. At each sign-in, the app's start included, the account's last book comes
         * back.
         */
        private fun followSignIns() {
            connectionScope.launch {
                var signedIn = false
                observeSessionUseCase()
                    .map { it?.signInKey }
                    .distinctUntilChanged()
                    .collectLatest { signInKey ->
                        if (signedIn) {
                            // a sign-in replaced with no sign-out seen ends too, but saves nothing under the next one
                            if (signInKey == null) saveCurrentProgressAsync()
                            stopNow()
                        }
                        signedIn = signInKey != null
                        if (signInKey == null) return@collectLatest
                        showLastBook()
                        restoredFor.value = signInKey
                    }
            }
        }

        /** Brings back the last book, paused where it was left, from the device alone: no network, nothing loaded. */
        private suspend fun showLastBook() {
            val book = lastBookOnDevice() ?: return
            // a book in the player, asked for meanwhile or playing, comes first
            if (_playbackState.value.audiobook != null) return
            showRestored(book)
            Timber.i("Last book %s restored at %d s", book.audiobook.id, book.positionSeconds.toLong())
        }

        override suspend fun awaitLastBook(signInKey: String) {
            // a sign-in replaced or gone meanwhile brings nothing more back
            combine(restoredFor, observeSessionUseCase()) { restored, session ->
                restored == signInKey || session?.signInKey != signInKey
            }.first { it }
        }

        private suspend fun lastBookOnDevice(): RestoredBook? =
            try {
                restoreLastBook { audiobookId ->
                    if (restoredShowing()?.audiobook?.id == audiobookId) restoredProgress else null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Restoring the last book failed")
                null
            }

        private fun showRestored(
            book: RestoredBook,
            place: PlaybackProgress = book.place(),
        ) {
            restored = book
            restoredProgress = place
            markPositionUpdated(book.placeUpdatedAtMillis)
            val tracks = book.detail?.tracks.orEmpty()
            chapterNavigator.use(
                NavigableBook(
                    book.audiobook.id,
                    book.detail?.chapters.orEmpty(),
                    tracks,
                    calculator.totalDurationSeconds(book.audiobook, tracks),
                ),
            )
            val at = calculator.resolveSeekPosition(book.positionSeconds, tracks)
            // the seek bar shows its track, as for a book the player has
            val track = tracks.getOrNull(at.trackIndex)
            val trackSeconds = track?.durationInSeconds ?: book.audiobook.durationInSeconds ?: 0L
            _playbackState.update {
                it.copy(
                    audiobook = book.audiobook,
                    isRestored = true,
                    isPlaying = false,
                    isPreparing = false,
                    isBuffering = false,
                    currentPositionMs = if (track == null) (book.positionSeconds * 1000).toLong() else at.offsetMs,
                    durationMs = trackSeconds * 1000L,
                    currentBookPositionSeconds = book.positionSeconds,
                )
            }
            if (restoredJob?.isActive != true) restoredJob = connectionScope.launch { followRestored(book) }
        }

        /** The last book, while it shows with nothing loaded. */
        private fun restoredShowing(): RestoredBook? = restored?.takeIf { _playbackState.value.isRestored }

        /** While the last book shows: a newer place from the server moves it; once it's gone it's hidden. */
        private suspend fun followRestored(book: RestoredBook) {
            coroutineScope {
                launch { restoreLastBook.observeShelfPlace(book).collect(::followServerPlace) }
                restoreLastBook.awaitGone(book)
                Timber.i("Last book %s is gone from the catalog", book.audiobook.id)
                if (restoredShowing() != null) {
                    restored = null
                    restoredProgress = null
                    positionUpdatedAtMs = 0L
                    chapterNavigator.clear()
                    _playbackState.value = PlaybackState()
                }
                restoredJob = null
                coroutineContext.cancelChildren()
            }
        }

        /** A newer place from the server moves a paused book, as for a book in the player, and the last book is paused. */
        private fun followServerPlace(place: PlaybackProgress) {
            val book = restoredShowing() ?: return
            if (place.lastUpdateMillis <= positionUpdatedAtMs) return
            val seconds = place.resumeSeconds ?: return
            positionUpdatedAtMs = place.lastUpdateMillis
            if (abs(seconds - book.positionSeconds) < SAME_POSITION_SECONDS) return
            showRestored(book.copy(positionSeconds = seconds, placeUpdatedAtMillis = place.lastUpdateMillis), place)
            Timber.i("Book %s moved to the server's place, %d s", book.audiobook.id, seconds.toLong())
            momentaryNotices.tryEmit(PlaybackNotice.MovedToServerProgress(seconds))
        }

        /** A place picked while the last book shows: it shows there and the device keeps it; nothing is sent yet. */
        private fun seekRestored(
            book: RestoredBook,
            seconds: Double,
        ) {
            val total = calculator.totalDurationSeconds(book.audiobook, book.detail?.tracks.orEmpty()).takeIf { it > 0 }
            val target = seconds.coerceIn(0.0, total ?: Double.MAX_VALUE)
            val nowMs = clock.nowMs()
            val place = PlaybackProgress(target, total, calculator.isFinished(target, total), nowMs)
            markPositionUpdated(nowMs)
            showRestored(book.copy(positionSeconds = target, placeUpdatedAtMillis = nowMs), place)
            connectionScope.launch { lastBookStore.recordPlace(book.audiobook.id, place) }
        }

        /** Stopped by the listener, or gone: [audiobookId] doesn't come back. */
        private fun forgetLastBook(audiobookId: String) {
            if (restored?.audiobook?.id == audiobookId) {
                restored = null
                restoredProgress = null
            }
            connectionScope.launch { lastBookStore.forget(audiobookId) }
        }

        /** The book the player has now is the account's last book, from where it starts. */
        private suspend fun rememberLastBook(
            accountKey: String,
            audiobook: Audiobook,
            startSeconds: Double,
            placeDatedAtMs: Long,
        ) {
            val total = currentTotalDurationSeconds.takeIf { it > 0 }
            val place =
                PlaybackProgress(startSeconds, total, calculator.isFinished(startSeconds, total), placeDatedAtMs)
            lastBookStore.put(LastBook(accountKey, audiobook.libraryId, audiobook.id, place))
        }

        /**
         * The last book as the session's player takes it when a controller outside the app (a headset, the system's
         * media controls) plays with nothing loaded, from the device alone; null when there's none to resume. With
         * [forPlayback] false the system only asks what it is, for its resumption controls, and nothing is loaded.
         */
        @OptIn(UnstableApi::class)
        suspend fun resumeLastBook(forPlayback: Boolean): MediaSession.MediaItemsWithStartPosition? =
            coroutineScope {
                val request = coroutineContext.job
                resumptionJobs += request
                try {
                    resumeLastBookIfCurrent(forPlayback)
                } finally {
                    resumptionJobs -= request
                }
            }

        @OptIn(UnstableApi::class)
        private suspend fun resumeLastBookIfCurrent(forPlayback: Boolean): MediaSession.MediaItemsWithStartPosition? {
            val session = observeSessionUseCase().first() ?: return null
            awaitLastBook(session.signInKey)
            if (!resumptionIsCurrent(session.signInKey) || somethingElseIsLoaded()) return null
            val book = lastBookOnDevice() ?: return null
            if (!resumptionIsCurrent(session.signInKey) || somethingElseIsLoaded()) return null
            val detail =
                book.detail?.takeIf { book.canStartAtOnce } ?: return null.also {
                    Timber.i("Book %s can't resume: the device doesn't know its tracks", book.audiobook.id)
                }
            if (!forPlayback) {
                val cover = coverArtCache.cachedCover(book.audiobook.coverUrl)
                val latest = resumptionBookAfterWait(session.signInKey, book) ?: return null
                val start = calculator.resolveSeekPosition(latest.positionSeconds, detail.tracks)
                val item =
                    resumptionItem(
                        latest.audiobook,
                        detail.tracks[start.trackIndex],
                        detail.chapters,
                        latest.positionSeconds,
                        cover,
                    )
                return MediaSession.MediaItemsWithStartPosition(listOf(item), 0, start.offsetMs)
            }
            // the book is followed, and saved, through this class's own controller
            controller() ?: return null
            if (!resumptionIsCurrent(session.signInKey)) return null
            val localTracks = resolveLocalTracks(book.audiobook.id, detail.tracks)
            val latest = resumptionBookAfterWait(session.signInKey, book) ?: return null
            val start = calculator.resolveSeekPosition(latest.positionSeconds, detail.tracks)
            val startTrack = detail.tracks[start.trackIndex]
            prepareJob?.cancel()
            pickedStart = null
            val items =
                takeBook(
                    latest.audiobook,
                    detail.chapters,
                    detail.tracks,
                    localTracks,
                    latest.positionSeconds,
                    placeDatedAtMs = latest.placeUpdatedAtMillis,
                    session = session,
                )
            resuming = true
            resumedFrom = latest.place()
            _playbackState.update {
                it.copy(
                    audiobook = latest.audiobook,
                    isRestored = false,
                    isPreparing = true,
                    isBuffering = false,
                    currentBookPositionSeconds = latest.positionSeconds,
                )
            }
            logLoaded(latest.audiobook.id, latest.positionSeconds, startTrack, detail.tracks.size, localTracks.size)
            return MediaSession.MediaItemsWithStartPosition(items, start.trackIndex, start.offsetMs)
        }

        private suspend fun resumptionBookAfterWait(
            signInKey: String,
            book: RestoredBook,
        ): RestoredBook? {
            val latest = lastBookOnDevice() ?: return null
            if (!resumptionIsCurrent(signInKey) || somethingElseIsLoaded()) return null
            if (latest.audiobook.id != book.audiobook.id || latest.detail?.tracks != book.detail?.tracks) return null
            return latest
        }

        private suspend fun resumptionIsCurrent(signInKey: String): Boolean {
            val session = observeSessionUseCase().first()
            currentCoroutineContext().ensureActive()
            return session?.signInKey == signInKey
        }

        /** A stop ends even a resumption whose player is still empty and already idle. */
        internal fun cancelResumption() {
            resumptionJobs.toList().forEach { it.cancel() }
        }

        /** Another book is in the player, or on its way: a play plays that, with no resumption. */
        private fun somethingElseIsLoaded(): Boolean =
            _playbackState.value.let { it.audiobook != null && !it.isRestored }

        /**
         * The session's player has the resumed book's items now: it's the loaded book, as a load leaves it, and the
         * server is asked whether it has a newer place.
         */
        private fun finishResuming() {
            resuming = false
            val startedFrom = resumedFrom
            resumedFrom = null
            val audiobook = loadedAudiobook ?: return
            _playbackState.update { it.copy(isPreparing = false) }
            updateState()
            followLoadedDownloads(audiobook.id)
            if (startedFrom == null) return
            askServerPlace(audiobook.id)?.let { followLateServerPlace(audiobook.id, startedFrom, it) }
        }

        /** The last book's place as the device has it, dated when it was recorded. */
        private fun RestoredBook.place(): PlaybackProgress {
            val total = calculator.totalDurationSeconds(audiobook, detail?.tracks.orEmpty()).takeIf { it > 0 }
            return PlaybackProgress(positionSeconds, total, isFinished = false, lastUpdateMillis = placeUpdatedAtMillis)
        }

        /** The connected controller, connecting first when there's none; null when it can't connect now. */
        private suspend fun controller(): Player? {
            mediaController?.let { return it }
            return connectMutex.withLock {
                mediaController ?: try {
                    controllerConnector
                        .connect(
                            onDisconnected = { connectionScope.launch { onControllerLost() } },
                        )?.also { controller ->
                            mediaController = controller
                            controller.addListener(PlayerListener())
                            updateState()
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Connecting to the playback service failed")
                    null
                }
            }
        }

        /** Media3 has already released the lost controller: no release() is needed after onDisconnected. */
        private fun onControllerLost() {
            Timber.i("The playback service disconnected")
            mediaController = null
            cancelResumption()
            // the last book, shown with nothing loaded, lost nothing
            if (_playbackState.value.isRestored) return
            stopNow()
        }

        /**
         * Plays [audiobook] from [startPositionSeconds], or where it was left: the device's place, or the server's when
         * it answers within [ResolveResumePositionUseCase.SERVER_WAIT_MILLIS] with a newer one.
         */
        fun playAudiobook(
            audiobook: Audiobook,
            startPositionSeconds: Double? = null,
        ) = playAudiobook(audiobook, startPositionSeconds?.let(Start::At) ?: Start.Resume(devicePlace = null))

        /** Where a book loads: a place picked, or where it was left, from [devicePlace] when the caller has it. */
        private sealed interface Start {
            data class At(
                val seconds: Double,
            ) : Start

            data class Resume(
                val devicePlace: PlaybackProgress?,
            ) : Start
        }

        private fun playAudiobook(
            audiobook: Audiobook,
            start: Start,
        ) {
            val shownAt =
                when (start) {
                    is Start.At -> start.seconds
                    is Start.Resume -> start.devicePlace?.currentTimeSeconds ?: audiobook.progressSeconds ?: 0.0
                }
            _playbackState.update {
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
            // the last book stays to go back to if this one can't play; it stops following while this one loads
            restoredJob?.cancel()
            restoredJob = null
            prepareJob?.cancel()
            pickedStart = null
            prepareJob =
                connectionScope.launch {
                    if (!load(audiobook, start)) {
                        pickedStart = null
                        val lastBook = restored
                        if (loadedAudiobook == null && lastBook != null) {
                            showRestored(lastBook, restoredProgress ?: lastBook.place())
                        } else {
                            _playbackState.update { it.copy(audiobook = loadedAudiobook, isPreparing = false) }
                            updateState()
                        }
                    }
                }
        }

        private suspend fun load(
            audiobook: Audiobook,
            start: Start,
        ): Boolean {
            val controller =
                controller() ?: return couldNotPlay(audiobook, PlaybackFailure.UNKNOWN, "no playback service")
            pauseHere(controller)
            // queued on the device at once; its sending doesn't hold this book up
            saveCurrentProgressAsync()
            // a sleep timer set while the last book showed is for this book
            if (restored?.audiobook?.id != audiobook.id) cancelSleepTimer()
            // the session as the device has it: an expired token is renewed by the requests that need it, not here
            val session =
                observeSessionUseCase().first() ?: run {
                    Timber.i("Book %s can't play: no one is signed in", audiobook.id)
                    return false
                }
            val detail =
                when (
                    val prepared =
                        preparePlayback(
                            baseUrl = session.baseUrl,
                            accessToken = session.accessToken,
                            libraryId = audiobook.libraryId,
                            audiobookId = audiobook.id,
                        )
                ) {
                    is PlaybackPreparation.Ready -> prepared.detail

                    PlaybackPreparation.NoAudio -> return couldNotPlay(audiobook, PlaybackFailure.NO_AUDIO, "no tracks")

                    is PlaybackPreparation.Failed -> return couldNotPlay(
                        audiobook,
                        prepared.error.toPlaybackFailure(),
                        "loading its details: ${prepared.error}",
                    )
                }
            val localTracks = resolveLocalTracks(audiobook.id, detail.tracks)
            val resume = (start as? Start.Resume)?.let { resumePlace(audiobook, it.devicePlace) }
            val resumeSeconds =
                resume?.let { ResolveResumePositionUseCase.startSeconds(it.place) } ?: (start as Start.At).seconds
            // read after the last wait, so a chapter or bookmark picked while the book prepared counts
            val picked = pickedStart?.takeIf { it.first == audiobook.id }?.second
            val startSeconds = picked ?: resumeSeconds
            pickedStart = null
            val startAt = calculator.resolveSeekPosition(startSeconds, detail.tracks)
            val startTrack = detail.tracks.getOrNull(startAt.trackIndex)
            if (startTrack != null && startTrack.index !in localTracks && !connectivityObserver.isConnected()) {
                resume?.later?.cancel()
                return couldNotPlay(
                    audiobook,
                    PlaybackFailure.OFFLINE,
                    "its track ${startTrack.index} isn't downloaded",
                )
            }
            // a place picked, here or while it prepared, is the device's newest; a resumed one is its record's
            val placeDatedAtMs = resume?.place?.lastUpdateMillis?.takeIf { picked == null } ?: clock.nowMs()
            val mediaItems =
                takeBook(
                    audiobook,
                    detail.chapters,
                    detail.tracks,
                    localTracks,
                    startSeconds,
                    placeDatedAtMs,
                    session,
                )
            controller.setMediaItems(mediaItems, startAt.trackIndex, startAt.offsetMs)
            controller.prepare()
            controller.play()
            _playbackState.update { it.copy(audiobook = audiobook, isPreparing = false) }
            updateState()
            followLoadedDownloads(audiobook.id)
            logLoaded(audiobook.id, startSeconds, startTrack, detail.tracks.size, localTracks.size)
            resume?.later?.let { serverPlace ->
                // a place picked while it prepared is where the listener wants to be
                if (picked == null) {
                    followLateServerPlace(audiobook.id, resume.place, serverPlace)
                } else {
                    serverPlace.cancel()
                }
            }
            rememberLastBook(session.accountKey, audiobook, startSeconds, placeDatedAtMs)
            return true
        }

        /** Where a book resumes from: [place], and the server's answer still on its way when it came too late. */
        private class ResumePlace(
            val place: PlaybackProgress,
            val later: Deferred<PlaybackProgress?>?,
        )

        /** The server's answer, none included, as it came in time. */
        private class ServerAnswer(
            val place: PlaybackProgress?,
        )

        /**
         * Where [audiobook] resumes: the device's place, [devicePlace] or its own record, or the server's newer one when
         * it answers within [ResolveResumePositionUseCase.serverWaitMillis]. Offline, or with the server out of reach,
         * the device's at once.
         */
        private suspend fun resumePlace(
            audiobook: Audiobook,
            devicePlace: PlaybackProgress?,
        ): ResumePlace {
            val serverPlace = askServerPlace(audiobook.id)
            try {
                val onDevice = devicePlace ?: resolveResumePosition.onDevice(audiobook)
                serverPlace ?: return ResumePlace(onDevice, later = null)
                val answer =
                    withTimeoutOrNull(resolveResumePosition.serverWaitMillis()) {
                        ServerAnswer(serverPlace.await())
                    } ?: return ResumePlace(onDevice, later = serverPlace)
                return ResumePlace(ProgressMerge.newest(onDevice, answer.place) ?: onDevice, later = null)
            } catch (e: CancellationException) {
                serverPlace?.cancel()
                throw e
            }
        }

        /**
         * Makes [audiobook] the loaded book, starting at [startSeconds], a place from [placeDatedAtMs]; returns its
         * items for the player.
         */
        private fun takeBook(
            audiobook: Audiobook,
            chapters: List<AudiobookChapter>,
            tracks: List<AudiobookTrack>,
            localTracks: Map<Int, String>,
            startSeconds: Double,
            placeDatedAtMs: Long,
            session: LoginSession,
        ): List<MediaItem> {
            endListening()
            listening = ListeningMeter(session.accountKey, audiobook.libraryId, audiobook.id)
            restored = null
            restoredProgress = null
            restoredJob?.cancel()
            restoredJob = null
            resuming = false
            resumedFrom = null
            lateServerPlace?.cancel()
            longPauseAsk = null
            currentAudiobookId = audiobook.id
            currentSignInKey = session.signInKey
            currentLibraryId = audiobook.libraryId
            currentChapters = chapters
            currentTracks = tracks
            localTrackPaths = localTracks
            currentTotalDurationSeconds = calculator.totalDurationSeconds(audiobook, tracks)
            chapterNavigator.use(NavigableBook(audiobook.id, chapters, tracks, currentTotalDurationSeconds))
            restartListeningSample(startSeconds)
            positionUpdatedAtMs = placeDatedAtMs
            atPulledPlace = false
            streamHealth.onBookLoaded()
            ownSaves.clear()
            pausedAtMs = null
            dropStaleSkip()
            endResumeWait(thenPlay = false)
            followLoadedRecord(audiobook.id)
            ownSeekLandings.clear()
            finishedChapters.clear()
            secondsSinceServerSave = 0
            secondsPlayedSinceLoad = 0
            loadedAudiobook = audiobook
            return tracks.map { track -> mediaItem(audiobook, track, chapters, localTracks[track.index]) }
        }

        private fun logLoaded(
            audiobookId: String,
            startSeconds: Double,
            startTrack: AudiobookTrack?,
            tracks: Int,
            onDevice: Int,
        ) {
            Timber.i(
                "Book %s loaded at %d s, track %s: %d tracks, %d on the device",
                audiobookId,
                startSeconds.toLong(),
                startTrack?.index,
                tracks,
                onDevice,
            )
        }

        private fun couldNotPlay(
            audiobook: Audiobook,
            failure: PlaybackFailure,
            why: String,
        ): Boolean {
            Timber.i("Book %s can't play: %s, %s", audiobook.id, failure, why)
            // gone from the server: it doesn't come back
            if (failure == PlaybackFailure.NOT_FOUND) forgetLastBook(audiobook.id)
            _notices.trySend(PlaybackNotice.CouldNotPlay(failure))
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

        /** The controller gets a stream's error without what caused it: the clients' refusals tell local network access. */
        private fun failureOf(error: PlaybackException): PlaybackFailure =
            when {
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlaybackFailure.UNKNOWN
                error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlaybackFailure.UNKNOWN
                error.errorCode !in IO_ERROR_CODES -> PlaybackFailure.UNKNOWN
                localNetworkAccess.refusing.value -> PlaybackFailure.LOCAL_NETWORK_ACCESS
                connectivityObserver.isConnected() -> PlaybackFailure.SERVER
                else -> PlaybackFailure.OFFLINE
            }

        private fun mediaItem(
            audiobook: Audiobook,
            track: AudiobookTrack,
            chapters: List<AudiobookChapter>,
            localPath: String?,
        ): MediaItem =
            MediaItem
                .Builder()
                .setMediaId(track.index.toString())
                .setUri(localPath?.let { File(it).toURI().toString() } ?: track.remoteUrl)
                .setMediaMetadata(
                    metadata(
                        audiobook,
                        chapterTitle = calculator.chapterTitleForTrack(track, chapters),
                        artworkUri = audiobook.coverUrl.takeIf { it.isNotBlank() }?.let(Uri::parse),
                    ),
                ).build()

        /**
         * What the system's resumption controls show of the book, the cover only from the device's own copy, [cover]:
         * those controls ask before the network may be there, and the server's address would be no use to them.
         */
        private fun resumptionItem(
            audiobook: Audiobook,
            track: AudiobookTrack,
            chapters: List<AudiobookChapter>,
            positionSeconds: Double,
            cover: ByteArray?,
        ): MediaItem {
            val chapterTitle = chapters.getOrNull(calculator.chapterIndexAt(positionSeconds, chapters))?.title
            val metadata =
                metadata(audiobook, chapterTitle ?: track.title, artworkUri = null)
                    .buildUpon()
                    .apply { cover?.let { setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) } }
                    .build()
            return MediaItem
                .Builder()
                .setMediaId(track.index.toString())
                .setMediaMetadata(metadata)
                .build()
        }

        private fun metadata(
            audiobook: Audiobook,
            chapterTitle: String,
            artworkUri: Uri?,
        ): MediaMetadata =
            MediaMetadata
                .Builder()
                .setTitle(audiobook.title)
                .setArtist(chapterTitle)
                .setAlbumTitle(audiobook.title)
                .setAlbumArtist(audiobook.author)
                .setDisplayTitle(audiobook.title)
                .setSubtitle(chapterTitle)
                .apply { artworkUri?.let(::setArtworkUri) }
                .build()

        /**
         * Deleted tracks stream instead, and downloaded ones play from the device, except the one playing now,
         * which keeps streaming so playback doesn't skip.
         */
        private fun followLoadedDownloads(audiobookId: String) {
            localTracksJob?.cancel()
            localTracksJob =
                connectionScope.launch {
                    observeBookDownloads(audiobookId)
                        .map { rows ->
                            rows.filter { it.status == DownloadStatus.COMPLETED }.map { it.trackIndex }.toSet()
                        }.distinctUntilChanged()
                        .collect { onDevice ->
                            val deleted = localTrackPaths.keys - onDevice
                            if (deleted.isNotEmpty()) streamInstead(deleted)
                            val added = onDevice - localTrackPaths.keys
                            if (added.isNotEmpty()) playFromDevice(audiobookId, added)
                        }
                }
        }

        private suspend fun playFromDevice(
            audiobookId: String,
            added: Set<Int>,
        ) {
            val resolved = resolveLocalTracks(audiobookId, currentTracks.filter { it.index in added })
            if (currentAudiobookId != audiobookId) return
            val controller = mediaController ?: return
            val audiobook = loadedAudiobook ?: return
            resolved.forEach { (trackIndex, path) ->
                val position = currentTracks.indexOfFirst { it.index == trackIndex }
                if (position < 0 || position == controller.currentMediaItemIndex) return@forEach
                localTrackPaths = localTrackPaths + (trackIndex to path)
                controller.replaceMediaItem(
                    position,
                    mediaItem(audiobook, currentTracks[position], currentChapters, path),
                )
            }
        }

        private fun streamInstead(deleted: Set<Int>) {
            val controller = mediaController ?: return
            val audiobook = loadedAudiobook ?: return
            localTrackPaths = localTrackPaths - deleted
            val positions = currentTracks.indices.filter { currentTracks[it].index in deleted }
            val current = controller.currentMediaItemIndex
            if (current in positions) {
                val items = currentTracks.map { mediaItem(audiobook, it, currentChapters, localTrackPaths[it.index]) }
                controller.setMediaItems(items, current, controller.currentPosition)
                controller.prepare()
            } else {
                positions.forEach { position ->
                    controller.replaceMediaItem(
                        position,
                        mediaItem(audiobook, currentTracks[position], currentChapters, null),
                    )
                }
            }
        }

        private fun currentAbsoluteSeconds(controller: Player): Double {
            val index = controller.currentMediaItemIndex
            if (index == C.INDEX_UNSET) return 0.0
            return calculator.absolutePosition(index, controller.currentPosition, currentTracks)
        }

        private fun saveCurrentProgressAsync(force: Boolean = false) {
            val snapshot = progressToSave(force) ?: return
            connectionScope.launch { save(snapshot) }
        }

        private fun deleteFinishedChapters(finishedChapterIndexes: Set<Int>) {
            val libraryId = currentLibraryId ?: return
            val audiobookId = currentAudiobookId ?: return
            connectionScope.launch {
                try {
                    deleteFinishedChapterDownloads(
                        libraryId = libraryId,
                        audiobookId = audiobookId,
                        finishedChapterIndexes = finishedChapterIndexes,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Deleting finished chapters of %s failed", audiobookId)
                }
            }
        }

        private suspend fun saveCurrentProgressNow() {
            progressToSave(force = false)?.let { save(it) }
        }

        private data class ProgressSnapshot(
            val signInKey: String,
            val libraryId: String,
            val audiobookId: String,
            val absoluteSeconds: Double,
            val totalSeconds: Double?,
            val takenAtMs: Long,
            /** Where this read falls among every progress read in the app ([ProgressReadOrder]). */
            val readOrder: Long,
        )

        private fun progressToSave(force: Boolean): ProgressSnapshot? {
            // the player hasn't the resumed book's items yet: its place would be the empty player's
            if (resuming) return null
            val controller = mediaController ?: return null
            val audiobookId = currentAudiobookId ?: return null
            val signInKey = currentSignInKey ?: return null
            val libraryId = currentLibraryId ?: return null
            if (currentTracks.isEmpty()) return null
            if (controller.currentMediaItemIndex == C.INDEX_UNSET) return null
            if (!force && secondsPlayedSinceLoad < ProgressSyncPolicy.INTERVAL_SECONDS) return null
            if (atPulledPlace) return null
            // a skip from a place that may be stale is saved once the server has answered
            if (staleSkip != null) return null
            val absoluteSeconds = currentAbsoluteSeconds(controller)
            val takenAtMs = clock.nowMs()
            markPositionUpdated(takenAtMs)
            // as it's sent: the place and the save's lastUpdate
            ownSaves.addLast(PlaybackProgress(absoluteSeconds, null, false, lastUpdateMillis = takenAtMs))
            while (ownSaves.size > MAX_OWN_SAVES) ownSaves.removeFirst()
            return ProgressSnapshot(
                signInKey = signInKey,
                libraryId = libraryId,
                audiobookId = audiobookId,
                absoluteSeconds = absoluteSeconds,
                totalSeconds = currentTotalDurationSeconds.takeIf { it > 0 },
                takenAtMs = takenAtMs,
                readOrder = progressReadOrder.next(),
            )
        }

        private suspend fun save(snapshot: ProgressSnapshot) {
            val session = getValidSessionUseCase() ?: return
            if (session.signInKey != snapshot.signInKey) return
            if (session.baseUrl.isBlank() || session.accessToken.isBlank()) return
            savePlaybackProgress(
                baseUrl = session.baseUrl,
                accessToken = session.accessToken,
                libraryId = snapshot.libraryId,
                audiobookId = snapshot.audiobookId,
                absoluteSeconds = snapshot.absoluteSeconds,
                totalSeconds = snapshot.totalSeconds,
                updatedAtMillis = snapshot.takenAtMs,
                readOrder = snapshot.readOrder,
            )
        }

        /** Never moves backwards, so a record already applied or saved can't apply again. */
        private fun markPositionUpdated(atMs: Long = clock.nowMs()) {
            positionUpdatedAtMs = maxOf(positionUpdatedAtMs, atMs)
        }

        /** Doesn't connect to the playback service: only [playAudiobook] does. */
        fun play() {
            if (_playbackState.value.isPreparing) return
            // the last book resumes as any book does, the place shown being the device's
            restoredShowing()?.let { book ->
                playAudiobook(book.audiobook, Start.Resume(devicePlace = book.place()))
                return
            }
            val controller = mediaController ?: return
            if (controller.playbackState != Player.STATE_IDLE) {
                if (resumeWait?.isActive == true) return
                when {
                    staleSkip != null -> resumeAfterStaleSkip(controller)
                    pausedLongAgo() -> resumeAfterLongPause(controller)
                    else -> playHere(controller)
                }
                return
            }
            // After an error the player is idle: try again, from the device if its track has downloaded since.
            retryJob?.cancel()
            retryJob =
                connectionScope.launch {
                    playCurrentTrackFromDevice(controller)
                    controller.prepare()
                    controller.play()
                }
        }

        private fun playHere(controller: Player) {
            playingHere = true
            try {
                controller.play()
            } finally {
                playingHere = false
            }
        }

        /** A place picked while paused is the newest there is: the pause counts from there. */
        private fun restartPause() {
            if (pausedAtMs != null) pausedAtMs = clock.nowMs()
        }

        private fun pausedLongAgo(): Boolean =
            pausedAtMs?.let { clock.nowMs() - it > ResolveResumePositionUseCase.LONG_PAUSE_MILLIS } == true

        /**
         * Play after a long pause: another device may have moved the book on, so the server is asked first, as a load
         * asks it, for at most [ResolveResumePositionUseCase.serverWaitMillis] (not at all while it's out of reach),
         * the wait showing as buffering. Its newer place moves the book before it plays; one that comes after the wait
         * counts as a late place. A seek skip made before it comes takes the answer over ([skipFromStalePlace]), and
         * the book plays once the skip's place is settled.
         */
        private fun resumeAfterLongPause(controller: Player) {
            val audiobookId = currentAudiobookId ?: return playHere(controller)
            val startedFrom = placeHere(controller)
            val askedAtMs = clock.nowMs()
            val serverPlace = askServerPlace(audiobookId) ?: return playHere(controller)
            val ask = LongPauseAsk(startedFrom, serverPlace)
            longPauseAsk = ask
            pausedAtMs = null
            waitingForServer = true
            updateState()
            resumeWait =
                connectionScope.launch {
                    var handedOn = false
                    try {
                        val answer =
                            withTimeoutOrNull(resolveResumePosition.serverWaitMillis()) {
                                ServerAnswer(serverPlace.await())
                            }
                        val skip = ask.skip
                        if (skip != null) {
                            // an answer in time settles the skip's place before the book plays
                            if (answer != null) skip.settled.join()
                        } else if (answer == null) {
                            followLateServerPlace(audiobookId, startedFrom, serverPlace, askedAtMs, ask)
                            handedOn = true
                        } else {
                            answer.place?.let { applyLateServerPlace(audiobookId, startedFrom, it, askedAtMs) }
                        }
                        waitingForServer = false
                        playHere(controller)
                    } finally {
                        if (!handedOn && ask.skip == null) serverPlace.cancel()
                        waitingForServer = false
                        updateState()
                    }
                }
        }

        /**
         * Play while a skip after a long pause waits for the server: Play waits for that answer, as after any long pause,
         * for at most [ResolveResumePositionUseCase.serverWaitMillis], the wait showing as buffering.
         */
        private fun resumeAfterStaleSkip(controller: Player) {
            val skip = staleSkip ?: return playHere(controller)
            pausedAtMs = null
            waitingForServer = true
            updateState()
            resumeWait =
                connectionScope.launch {
                    try {
                        withTimeoutOrNull(resolveResumePosition.serverWaitMillis()) { skip.settled.join() }
                        waitingForServer = false
                        playHere(controller)
                    } finally {
                        waitingForServer = false
                        updateState()
                    }
                }
        }

        /** Ends Play's wait for the server's place, [thenPlay] from where the book is: a seek plays, a pause not. */
        private fun endResumeWait(thenPlay: Boolean) {
            val wait = resumeWait?.takeIf { it.isActive } ?: return
            resumeWait = null
            longPauseAsk = null
            wait.cancel()
            waitingForServer = false
            updateState()
            if (thenPlay) mediaController?.let(::playHere)
        }

        /** A play from outside the app after a long pause asks the server too, without waiting. */
        private fun askAfterLongPause() {
            val controller = mediaController ?: return
            val audiobookId = currentAudiobookId ?: return
            if (_playbackState.value.isPreparing || resuming) return
            val startedFrom = placeHere(controller)
            val serverPlace = askServerPlace(audiobookId) ?: return
            val ask = LongPauseAsk(startedFrom, serverPlace)
            longPauseAsk = ask
            followLateServerPlace(audiobookId, startedFrom, serverPlace, longPause = ask)
        }

        private suspend fun playCurrentTrackFromDevice(controller: Player) {
            val audiobookId = currentAudiobookId ?: return
            val audiobook = loadedAudiobook ?: return
            val position = controller.currentMediaItemIndex
            val track = currentTracks.getOrNull(position)?.takeIf { it.index !in localTrackPaths } ?: return
            val path = resolveLocalTracks(audiobookId, listOf(track))[track.index] ?: return
            if (currentAudiobookId != audiobookId || controller.currentMediaItemIndex != position) return
            localTrackPaths = localTrackPaths + (track.index to path)
            val items = currentTracks.map { mediaItem(audiobook, it, currentChapters, localTrackPaths[it.index]) }
            controller.setMediaItems(items, position, controller.currentPosition)
        }

        fun pause() {
            endResumeWait(thenPlay = false)
            mediaController?.let(::pauseHere)
            saveCurrentProgressAsync()
        }

        /** Pauses for a caller that saves the place itself, so the player's own pause event doesn't save it again. */
        private fun pauseHere(controller: Player) {
            pausedAtMs = clock.nowMs()
            pausingHere = true
            try {
                controller.pause()
            } finally {
                pausingHere = false
            }
        }

        fun stopPlayback() {
            saveCurrentProgressAsync()
            val stopped = currentAudiobookId ?: _playbackState.value.audiobook?.id
            stopNow()
            // stopped by the listener, it doesn't come back
            stopped?.let(::forgetLastBook)
        }

        /** For a book whose progress is about to be set another way (marked finished, reset). */
        fun stopWithoutSaving() {
            stopNow()
        }

        suspend fun stopForLogout() {
            try {
                // the sign-out's flush tries the server even while it's out of reach: there's no later for it
                SignOutFlush.run { saveCurrentProgressNow() }
                // recorded before the sign-out sends what's left of it
                listening?.end()?.let { record(it) }
                listening = null
            } finally {
                stopNow()
            }
        }

        private fun stopNow() {
            cancelResumption()
            (currentAudiobookId ?: _playbackState.value.audiobook?.id)?.let { Timber.i("Playback of %s stopped", it) }
            prepareJob?.cancel()
            prepareJob = null
            retryJob?.cancel()
            retryJob = null
            localTracksJob?.cancel()
            localTracksJob = null
            localTrackPaths = emptyMap()
            loadedAudiobook = null
            endListening()
            mediaController?.stop()
            mediaController?.clearMediaItems()
            sleepJob?.cancel()
            sleepJob = null
            currentAudiobookId = null
            currentSignInKey = null
            currentLibraryId = null
            currentChapters = emptyList()
            currentTracks = emptyList()
            currentTotalDurationSeconds = 0.0
            positionUpdatedAtMs = 0L
            atPulledPlace = false
            pickedStart = null
            restored = null
            restoredProgress = null
            restoredJob?.cancel()
            restoredJob = null
            resuming = false
            resumedFrom = null
            lateServerPlace?.cancel()
            lateServerPlace = null
            longPauseAsk = null
            ownSaves.clear()
            recordJob?.cancel()
            recordJob = null
            endResumeWait(thenPlay = false)
            pausedAtMs = null
            dropStaleSkip()
            ownSeekLandings.clear()
            finishedChapters.clear()
            secondsSinceServerSave = 0
            secondsPlayedSinceLoad = 0
            chapterNavigator.clear()
            _playbackState.value = PlaybackState()
        }

        /** Null while a book prepares: the player still holds the last one, which a seek would move instead. */
        private fun controllerForSeek(): Player? = mediaController?.takeUnless { _playbackState.value.isPreparing }

        fun seekTo(positionMs: Long) {
            restoredShowing()?.let { book ->
                // a place in the track the seek bar shows
                val tracks = book.detail?.tracks.orEmpty()
                val track = calculator.resolveSeekPosition(book.positionSeconds, tracks).trackIndex
                seekRestored(book, calculator.absolutePosition(track, positionMs, tracks))
                return
            }
            val controller = controllerForSeek() ?: return
            seekAndSave(controller, controller.currentMediaItemIndex to positionMs) { controller.seekTo(positionMs) }
        }

        /** Runs [seek] to [landsAt] (track, position) so neither of the player's two reports of it saves it again. */
        private inline fun seekHere(
            landsAt: Pair<Int, Long>,
            seek: () -> Unit,
        ) {
            ownSeekLandings.addLast(landsAt)
            while (ownSeekLandings.size > MAX_OWN_SEEKS_AWAITED) ownSeekLandings.removeFirst()
            seekingHere = true
            try {
                seek()
            } finally {
                seekingHere = false
            }
        }

        /**
         * Whether [position] is the session confirming one of this class's own seeks, which it then forgets: a chapter
         * jump or a skip going there has landed.
         */
        private fun confirmsOwnSeek(position: Player.PositionInfo): Boolean {
            val landing =
                ownSeekLandings.firstOrNull { (index, positionMs) ->
                    index == position.mediaItemIndex && abs(positionMs - position.positionMs) <= SAME_LANDING_MS
                } ?: return false
            ownSeekLandings.remove(landing)
            val landedAt = calculator.absolutePosition(position.mediaItemIndex, position.positionMs, currentTracks)
            chapterNavigator.landed(landedAt)
            return true
        }

        /**
         * A seek the listener asked for: a new place that isn't listening, saved once. A seek skip [skippedFrom] a place
         * the book paused at long ago is saved once the server has answered ([skipFromStalePlace]); a place picked ends
         * such a wait.
         */
        private inline fun seekAndSave(
            controller: Player,
            landsAt: Pair<Int, Long>,
            landsAtSeconds: Double? = null,
            skippedFrom: PlaybackProgress? = null,
            seek: () -> Unit,
        ) {
            seekHere(landsAt, seek)
            atPulledPlace = false
            val waits = saveWaitsForServer(skippedFrom)
            restartListeningSample(landsAtSeconds ?: currentAbsoluteSeconds(controller))
            if (waits) return
            markPositionUpdated()
            restartPause()
            saveCurrentProgressAsync()
            endResumeWait(thenPlay = true)
        }

        /**
         * Whether the save of a seek the listener asked for waits for the server: it does for a seek skip [skippedFrom]
         * a place the book paused at long ago ([skipFromStalePlace]). Otherwise the server's answer still to come, if
         * any, moves nothing, and a skip's wait for it ends.
         */
        private fun saveWaitsForServer(skippedFrom: PlaybackProgress?): Boolean {
            // decided first, so a skip can take the answer over before the late place lets it go
            val waits = skippedFrom != null && skipFromStalePlace(skippedFrom)
            lateServerPlace?.cancel()
            longPauseAsk = null
            if (!waits) dropStaleSkip()
            return waits
        }

        /**
         * A seek skip [from] a place the book paused at long ago, where another device may have moved it on since: the
         * skip has landed, and is saved once the server has answered, made again from its newer place if it has one
         * ([settleStaleSkip]). One made before the server answered a play after the pause, Play's or one from outside
         * the app, takes that answer over, from where the book was when it was asked. Returns whether its save waits:
         * not after a short pause, nor while the server can't be asked or is out of reach, when it saves at once.
         */
        private fun skipFromStalePlace(from: PlaybackProgress): Boolean {
            if (staleSkip != null) return true
            if (resuming || resolveResumePosition.serverWaitMillis() == 0L) return false
            val audiobookId = currentAudiobookId ?: return false
            longPauseAsk?.takeIf { it.answer.isActive }?.let { asked ->
                asked.skip = holdForAnswer(audiobookId, asked.startedFrom, asked.answer)
                return true
            }
            if (!pausedLongAgo()) return false
            val serverPlace = askServerPlace(audiobookId) ?: return false
            holdForAnswer(audiobookId, from, serverPlace)
            return true
        }

        /** Holds the skip [from] that place, with nothing saved, until the server's [answer] settles it. */
        private fun holdForAnswer(
            audiobookId: String,
            from: PlaybackProgress,
            answer: Deferred<PlaybackProgress?>,
        ): StaleSkip {
            val settled =
                connectionScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        // an answer called off elsewhere, not this wait, is none: the skip saves where it is
                        answer.join()
                        val server = if (answer.isCancelled) null else answer.await()
                        // another book on its way drops the skip as it loads; if it can't play, the skip settles here
                        _playbackState.first { !it.isPreparing }
                        settleStaleSkip(audiobookId, from, server)
                    } finally {
                        answer.cancel()
                    }
                }
            val skip = StaleSkip(from, answer, settled)
            staleSkip = skip
            settled.start()
            return skip
        }

        /**
         * The server's answer to a seek skip [from] a place the book paused at long ago. A newer place from another
         * device, by the rule of a late place ([LateServerPlace]), has the skip made again from there, as if pressed
         * there, and says so as a late place does; anything else leaves it where it landed. Either way the place is
         * saved now.
         */
        private fun settleStaleSkip(
            audiobookId: String,
            from: PlaybackProgress,
            server: PlaybackProgress?,
        ) {
            if (staleSkip?.from !== from) return
            staleSkip = null
            val controller = mediaController ?: return
            if (audiobookId != currentAudiobookId || resuming) return
            val pausedAt = from.currentTimeSeconds
            val skipped = currentAbsoluteSeconds(controller) - pausedAt
            val late = LateServerPlace.of(from, server, ownSaves.toList(), controller.isPlaying, pausedAt)
            when (late) {
                is LateServerPlace.Move -> {
                    skipAgain(controller, audiobookId, late.seconds + skipped)
                    momentaryNotices.tryEmit(PlaybackNotice.MovedToServerProgress(late.seconds))
                }

                is LateServerPlace.JumpAhead -> {
                    skipAgain(controller, audiobookId, late.seconds + skipped)
                    momentaryNotices.tryEmit(PlaybackNotice.JumpedAheadToServerPlace(late.seconds))
                }

                is LateServerPlace.OfferBehind -> {
                    Timber.i("Book %s stays ahead of the server's place, %d s", audiobookId, late.seconds.toLong())
                    momentaryNotices.tryEmit(PlaybackNotice.ServerPlaceBehind(audiobookId, late.seconds))
                }

                LateServerPlace.Ignore -> {
                    Unit
                }
            }
            markPositionUpdated()
            restartPause()
            saveCurrentProgressAsync()
        }

        /** Moves the loaded book to [seconds]: a skip made again from another device's newer place. */
        private fun skipAgain(
            controller: Player,
            audiobookId: String,
            seconds: Double,
        ) {
            val to = seconds.coerceIn(0.0, currentTotalDurationSeconds.takeIf { it > 0 } ?: Double.MAX_VALUE)
            val position = calculator.resolveSeekPosition(to, currentTracks)
            seekHere(position.trackIndex to position.offsetMs) {
                controller.seekTo(position.trackIndex, position.offsetMs)
            }
            restartListeningSample(to)
            _playbackState.update { it.copy(currentBookPositionSeconds = to) }
            Timber.i("Book %s skipped again from another device's newer place, to %d s", audiobookId, to.toLong())
        }

        /** A place picked, another book or a stop ends a skip's wait for the server: its answer moves nothing. */
        private fun dropStaleSkip() {
            staleSkip?.settled?.cancel()
            staleSkip = null
        }

        /**
         * Where a seek from outside the app went from, dated as that place is, when it's a seek skip ([SessionPlayer]'s
         * skip back or forward); null for a place picked there.
         */
        private fun skippedFrom(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
        ): PlaybackProgress? {
            val tracks = currentTracks.takeIf { it.isNotEmpty() } ?: return null
            val landedAt = calculator.absolutePosition(newPosition.mediaItemIndex, newPosition.positionMs, tracks)
            if (!chapterNavigator.isSkipLanding(landedAt)) return null
            val from = calculator.absolutePosition(oldPosition.mediaItemIndex, oldPosition.positionMs, tracks)
            return PlaybackProgress(
                currentTimeSeconds = from,
                durationSeconds = currentTotalDurationSeconds.takeIf { it > 0 },
                isFinished = false,
                lastUpdateMillis = positionUpdatedAtMs,
            )
        }

        /** A seek isn't listening: the next sample measures from where it landed, so it can't finish a chapter. */
        private fun restartListeningSample(atBookSeconds: Double) {
            lastTickBookSeconds = atBookSeconds
            lastTickAtMs = clock.nowMs()
            sampledWhileListening = false
        }

        /**
         * Seeks only while [expectedAudiobookId], when given, is the loaded book. While a book prepares nothing
         * seeks: a place picked in the preparing book itself is where it starts, and anything else is ignored.
         */
        fun seekToBookSeconds(
            absoluteSeconds: Double,
            expectedAudiobookId: String? = null,
        ) {
            val state = _playbackState.value
            if (state.isPreparing) {
                val preparing = state.audiobook ?: return
                if (expectedAudiobookId != preparing.id) return
                pickedStart = preparing.id to absoluteSeconds.coerceAtLeast(0.0)
                _playbackState.update { it.copy(currentBookPositionSeconds = absoluteSeconds.coerceAtLeast(0.0)) }
                return
            }
            restoredShowing()?.let { book ->
                if (expectedAudiobookId == null || expectedAudiobookId == book.audiobook.id) {
                    seekRestored(book, absoluteSeconds)
                }
                return
            }
            val controller = controllerForSeek() ?: return
            if (expectedAudiobookId != null && expectedAudiobookId != currentAudiobookId) return
            if (currentTracks.isEmpty()) {
                val positionMs = (absoluteSeconds * 1000).toLong().coerceAtLeast(0L)
                seekHere(controller.currentMediaItemIndex to positionMs) { controller.seekTo(positionMs) }
                return
            }
            val target = calculator.resolveSeekPosition(absoluteSeconds, currentTracks)
            seekAndSave(controller, target.trackIndex to target.offsetMs, landsAtSeconds = absoluteSeconds) {
                controller.seekTo(target.trackIndex, target.offsetMs)
            }
        }

        /** Through [ChapterNavigator], as from every controller: a press while the last jump settles does nothing. */
        fun skipToNextChapter() {
            val position = positionForSkip() ?: return
            val next = chapterNavigator.nextChapter(position) ?: return
            Timber.i("Chapter jump forward from %d s to %d s", position.toLong(), next.toLong())
            jumpTo(next)
        }

        fun skipToPreviousChapter() {
            val position = positionForSkip() ?: return
            val target = chapterNavigator.previousChapter(position) ?: return
            Timber.i("Chapter jump back from %d s to %d s", position.toLong(), target.toLong())
            jumpTo(target)
        }

        /** Goes where [ChapterNavigator] sent a skip: the last book's place moves on the device at once. */
        private fun jumpTo(seconds: Double) {
            restoredShowing()?.let { book ->
                seekRestored(book, seconds)
                chapterNavigator.landed(seconds)
                return
            }
            seekToBookSeconds(seconds)
        }

        /** Where a chapter jump starts from: the player's place in the book, or the last book's while it shows. */
        private fun positionForSkip(): Double? =
            restoredShowing()?.positionSeconds ?: controllerForSeek()?.let(::currentAbsoluteSeconds)

        /** Where playback is in the whole book this moment, read from the player; null with no book loaded. */
        fun currentBookPositionSeconds(): Double? {
            val controller = mediaController ?: return null
            val state = _playbackState.value
            if (state.audiobook == null || state.isPreparing || state.isRestored) return null
            return currentAbsoluteSeconds(controller)
        }

        fun seekForward(amountMs: Long = SEEK_FORWARD_MS) = skipBy(amountMs / MILLIS_PER_SECOND)

        fun seekBackward(amountMs: Long = SEEK_BACKWARD_MS) = skipBy(-amountMs / MILLIS_PER_SECOND)

        /** A seek skip, in book seconds across audio files: one pressed before the last landed adds to it. */
        private fun skipBy(seconds: Double) {
            restoredShowing()?.let { book ->
                jumpTo(chapterNavigator.skip(book.positionSeconds, seconds))
                return
            }
            val controller = controllerForSeek() ?: return
            if (currentTracks.isEmpty()) {
                val positionMs = (controller.currentPosition + (seconds * MILLIS_PER_SECOND).toLong()).coerceAtLeast(0)
                seekAndSave(controller, controller.currentMediaItemIndex to positionMs) {
                    controller.seekTo(positionMs)
                }
                return
            }
            val from = placeHere(controller)
            val target = chapterNavigator.skip(from.currentTimeSeconds, seconds)
            val at = calculator.resolveSeekPosition(target, currentTracks)
            seekAndSave(controller, at.trackIndex to at.offsetMs, landsAtSeconds = target, skippedFrom = from) {
                controller.seekTo(at.trackIndex, at.offsetMs)
            }
        }

        private fun startProgressUpdateLoop() {
            connectionScope.launch {
                while (true) {
                    updateProgress()
                    delay(1000)
                }
            }
        }

        private fun updateProgress() {
            if (_playbackState.value.isRestored) {
                // nothing plays; only a sleep timer counts down
                val nowMs = clock.nowMs()
                _playbackState.update { state ->
                    state.copy(sleepRemainingMs = (state.sleepTimer as? SleepTimerState.Timer)?.remainingMs(nowMs))
                }
                return
            }
            val controller = mediaController ?: return
            if (_playbackState.value.isPreparing) return
            val absoluteSeconds = currentAbsoluteSeconds(controller)
            val nowMs = clock.nowMs()
            _playbackState.update {
                it.copy(
                    currentPositionMs = controller.currentPosition,
                    currentBookPositionSeconds = absoluteSeconds,
                    sleepRemainingMs = (it.sleepTimer as? SleepTimerState.Timer)?.remainingMs(nowMs),
                )
            }
            val elapsedMs = nowMs - lastTickAtMs
            // the player's own: a car or a watch can change it too
            val speed = controller.playbackParameters.speed
            markChaptersFinished(
                calculator.chaptersPlayedThrough(
                    lastTickBookSeconds,
                    absoluteSeconds,
                    elapsedMs,
                    speed,
                    currentChapters,
                ),
            )
            // standing still says nothing new; moving on says whether it was listening or a jump
            if (absoluteSeconds != lastTickBookSeconds) {
                sampledWhileListening =
                    absoluteSeconds > lastTickBookSeconds &&
                    calculator.couldBeListening(lastTickBookSeconds, absoluteSeconds, elapsedMs, speed)
                if (sampledWhileListening) listening?.heard(lastTickBookSeconds, absoluteSeconds, speed, nowMs)
            }
            listening?.due(isPlaying = controller.isPlaying)?.let(::recordAsync)
            lastTickBookSeconds = absoluteSeconds
            lastTickAtMs = nowMs
            when (val sleep = _playbackState.value.sleepTimer) {
                is SleepTimerState.Timer -> {
                    if (nowMs >= sleep.endsAtMs) fireSleepTimer()
                }

                is SleepTimerState.EndOfChapter -> {
                    if (absoluteSeconds >= sleep.targetBookSeconds) fireSleepTimer()
                }

                SleepTimerState.Off -> {
                    Unit
                }
            }
            if (controller.isPlaying && currentAudiobookId != null) {
                atPulledPlace = false
                markPositionUpdated(nowMs)
                secondsPlayedSinceLoad++
                secondsSinceServerSave++
                if (secondsSinceServerSave >= ProgressSyncPolicy.INTERVAL_SECONDS) {
                    secondsSinceServerSave = 0
                    saveCurrentProgressAsync()
                }
            }
        }

        /** The loaded book is on its way out of the player: what was heard of it and not recorded yet is recorded. */
        private fun endListening() {
            listening?.end()?.let(::recordAsync)
            listening = null
        }

        private fun recordAsync(heard: Heard) {
            connectionScope.launch { record(heard) }
        }

        private suspend fun record(heard: Heard) {
            try {
                recordListening(heard)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Recording the time listened to %s failed", heard.audiobookId)
            }
        }

        private fun markChaptersFinished(chapters: IntRange) {
            if (finishedChapters.addAll(chapters) && autoDeleteFinishedDownloads) {
                deleteFinishedChapters(finishedChapters.toSet())
            }
        }

        /** Playing off the end of the book finishes the chapters listened to it, the last one included. */
        private fun markChaptersPlayedToEnd(controller: Player) {
            if (!sampledWhileListening || currentAudiobookId == null) return
            markChaptersFinished(
                calculator.chaptersPlayedToEnd(
                    fromSeconds = lastTickBookSeconds,
                    endSeconds = currentAbsoluteSeconds(controller),
                    elapsedMs = clock.nowMs() - lastTickAtMs,
                    speed = _playbackState.value.playbackSpeed,
                    chapters = currentChapters,
                ),
            )
        }

        fun setPlaybackSpeed(speed: Float) {
            val controller = mediaController ?: return
            controller.setPlaybackSpeed(speed)
            _playbackState.update { it.copy(playbackSpeed = speed) }
        }

        fun startSleepTimer(minutes: Int) {
            cancelSleepTimer()
            val durationMs = minutes.coerceAtLeast(1) * 60_000L
            _playbackState.update {
                it.copy(
                    sleepTimer = SleepTimerState.Timer(endsAtMs = clock.nowMs() + durationMs),
                    sleepRemainingMs = durationMs,
                )
            }
            sleepJob =
                connectionScope.launch {
                    delay(durationMs)
                    fireSleepTimer()
                }
            Timber.i("Sleep timer set: %d minutes", durationMs / 60_000L)
        }

        fun startSleepAtChapterEnd(targetBookSeconds: Double) {
            cancelSleepTimer()
            _playbackState.update {
                it.copy(
                    sleepTimer = SleepTimerState.EndOfChapter(targetBookSeconds),
                    sleepRemainingMs = null,
                )
            }
            Timber.i("Sleep timer set: the end of the chapter, at %d s", targetBookSeconds.toLong())
        }

        fun cancelSleepTimer() {
            val wasSet = _playbackState.value.sleepTimer !is SleepTimerState.Off
            sleepJob?.cancel()
            sleepJob = null
            _playbackState.update { it.copy(sleepTimer = SleepTimerState.Off, sleepRemainingMs = null) }
            if (wasSet) Timber.i("Sleep timer cancelled")
        }

        private fun fireSleepTimer() {
            if (_playbackState.value.sleepTimer is SleepTimerState.Off) return
            sleepJob?.cancel()
            sleepJob = null
            _playbackState.update { it.copy(sleepTimer = SleepTimerState.Off, sleepRemainingMs = null) }
            Timber.i("Sleep timer ended: pausing")
            pause()
        }

        private fun updateState() {
            val controller = mediaController ?: return
            if (_playbackState.value.isPreparing || _playbackState.value.isRestored) return
            _playbackState.update {
                it.copy(
                    isPlaying = controller.isPlaying,
                    isBuffering =
                        waitingForServer ||
                            (controller.playbackState == Player.STATE_BUFFERING && controller.playWhenReady),
                    durationMs = controller.duration,
                    currentPositionMs = controller.currentPosition,
                    playbackSpeed = controller.playbackParameters.speed,
                )
            }
        }

        internal inner class PlayerListener : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) streamHealth.onPlaying()
                _playbackState.update { it.copy(isPlaying = isPlaying) }
            }

            // A pause from anywhere saves the place, including a headset button, a call or headphones coming out.
            override fun onPlayWhenReadyChanged(
                playWhenReady: Boolean,
                reason: Int,
            ) {
                if (!playWhenReady) {
                    pausedAtMs = clock.nowMs()
                    if (!pausingHere) saveCurrentProgressAsync()
                    return
                }
                val pausedLong = pausedLongAgo()
                pausedAtMs = null
                // a skip after the long pause already asked: its answer settles the place
                if (!playingHere && pausedLong && staleSkip == null) askAfterLongPause()
            }

            // so is a seek from outside the app's own controls (the app's own save themselves)
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK || seekingHere) return
                if (confirmsOwnSeek(newPosition)) return
                atPulledPlace = false
                val waits = saveWaitsForServer(skippedFrom(oldPosition, newPosition))
                mediaController?.let { restartListeningSample(currentAbsoluteSeconds(it)) }
                if (waits) return
                markPositionUpdated()
                restartPause()
                saveCurrentProgressAsync()
                endResumeWait(thenPlay = true)
            }

            // PlaybackService logs the error itself, whoever drove the player; this only tells the app
            override fun onPlayerError(error: PlaybackException) {
                val failure = failureOf(error)
                Timber.d(error, "Playback of %s stopped: %s (%s)", currentAudiobookId, error.errorCodeName, failure)
                // a book that hasn't played since it loaded couldn't start: its stream isn't tried again
                val started = streamHealth.hasPlayed
                _notices.trySend(if (started) PlaybackNotice.Stopped(failure) else PlaybackNotice.CouldNotPlay(failure))
            }

            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                if (resuming && !player.currentTimeline.isEmpty) finishResuming()
                if (events.containsAny(
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    )
                ) {
                    updateState()
                    if (player.playbackState == Player.STATE_IDLE &&
                        events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                        player.playerError == null &&
                        !_playbackState.value.isPreparing &&
                        currentAudiobookId != null
                    ) {
                        pausedAtMs = clock.nowMs()
                        lateServerPlace?.cancel()
                        // a stop that also paused already saved for that pause
                        if (!events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) || player.playWhenReady) {
                            saveCurrentProgressAsync()
                        }
                    }
                    if (player.playbackState == Player.STATE_ENDED) {
                        markChaptersPlayedToEnd(player)
                        saveCurrentProgressAsync(force = true)
                    }
                }
            }
        }

        companion object {
            const val SEEK_FORWARD_MS = 30_000L
            const val SEEK_BACKWARD_MS = 15_000L
            private const val MILLIS_PER_SECOND = 1_000.0
            private const val MOMENTARY_NOTICE_BUFFER = 4
            private const val SAME_POSITION_SECONDS = 1.0

            /** How close the session's report of a seek is to where it landed here, for the same seek. */
            private const val SAME_LANDING_MS = 1_000L

            private const val MAX_OWN_SEEKS_AWAITED = 4

            /** Saves at most this far back can come back from the server, the rest being older than the place since. */
            private const val MAX_OWN_SAVES = 64
            private val IO_ERROR_CODES = PlaybackException.ERROR_CODE_IO_UNSPECIFIED until 3000
        }
    }
