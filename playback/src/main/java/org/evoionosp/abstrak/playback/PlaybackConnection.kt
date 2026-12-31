package org.evoionosp.abstrak.playback
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.ShownNames
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.sync.SignOutFlush
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.usecase.RecordListeningUseCase
import org.evoionosp.abstrak.domain.time.WallClock
import org.evoionosp.abstrak.playback.connection.BookLoader
import org.evoionosp.abstrak.playback.connection.BookMediaItems
import org.evoionosp.abstrak.playback.connection.BookPlayer
import org.evoionosp.abstrak.playback.connection.BookStart
import org.evoionosp.abstrak.playback.connection.LastBookResumption
import org.evoionosp.abstrak.playback.connection.ListeningTracker
import org.evoionosp.abstrak.playback.connection.LoadedBook
import org.evoionosp.abstrak.playback.connection.PlaybackNotices
import org.evoionosp.abstrak.playback.connection.ProgressSaver
import org.evoionosp.abstrak.playback.connection.ServerPlaceRequests
import org.evoionosp.abstrak.playback.connection.ShownLastBook
import org.evoionosp.abstrak.playback.connection.SleepTimer
import org.evoionosp.abstrak.playback.connection.TrackSources
import timber.log.Timber

/**
 * The app's side of the player, which [PlaybackService] holds: it connects to the session and plays, pauses, seeks and
 * stops for the app, and keeps up with what others do there (the notification, a headset, a car). The jobs with a
 * state of their own are the classes in `connection`, over the [BookPlayer] they share. Main thread only.
 */
@Singleton
class PlaybackConnection
    @Inject
    constructor(
        getValidSessionUseCase: GetValidSessionUseCase,
        private val calculator: PlaybackPositionCalculator,
        preparePlayback: PreparePlaybackUseCase,
        resolveResumePosition: ResolveResumePositionUseCase,
        savePlaybackProgress: SavePlaybackProgressUseCase,
        recordListening: RecordListeningUseCase,
        private val controllerConnector: MediaControllerConnector,
        private val connectionScope: CoroutineScope,
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val clock: WallClock,
        appSettingsStore: AppSettingsStore,
        deleteFinishedChapterDownloads: DeleteFinishedChapterDownloadsUseCase,
        resolveLocalTracks: ResolveLocalTracksUseCase,
        observeBookDownloads: ObserveBookDownloadsUseCase,
        observeBookProgress: ObserveBookProgressUseCase,
        private val connectivityObserver: ConnectivityObserver,
        progressReadOrder: ProgressReadOrder,
        restoreLastBook: RestoreLastBookUseCase,
        lastBookStore: LastBookStore,
        private val chapterNavigator: ChapterNavigator,
        coverArtCache: CoverArtCache,
        private val localNetworkAccess: LocalNetworkAccess,
        private val streamHealth: StreamHealth,
        names: ShownNames,
    ) : LastBookRestore {
        private val told = PlaybackNotices()
        val notices: Flow<PlaybackNotice> = told.all
        private val listening =
            ListeningTracker(
                scope = connectionScope,
                clock = clock,
                calculator = calculator,
                recordListening = recordListening,
                deleteFinishedChapterDownloads = deleteFinishedChapterDownloads,
                appSettingsStore = appSettingsStore,
            )
        private val player = BookPlayer(connectionScope, clock, calculator, chapterNavigator, listening)
        val playbackState = player.state.asStateFlow()
        private val saver = ProgressSaver(player, progressReadOrder, getValidSessionUseCase, savePlaybackProgress)
        private val sleepTimer = SleepTimer(connectionScope, clock, player.state, onEnd = ::pause)
        private val items = BookMediaItems(calculator, names)
        private val sources = TrackSources(player, items, observeBookDownloads, resolveLocalTracks)
        private val serverPlaces =
            ServerPlaceRequests(connectionScope, connectivityObserver, getValidSessionUseCase, resolveResumePosition)
        private val lastBook =
            ShownLastBook(
                player = player,
                chapterNavigator = chapterNavigator,
                restoreLastBook = restoreLastBook,
                observeBookProgress = observeBookProgress,
                observeSession = observeSessionUseCase,
                lastBookStore = lastBookStore,
                tell = told::tell,
            )
        private val loader =
            BookLoader(
                player = player,
                saver = saver,
                lastBook = lastBook,
                sources = sources,
                items = items,
                serverPlaces = serverPlaces,
                sleepTimer = sleepTimer,
                tell = told::tell,
                connect = ::connect,
                observeSession = observeSessionUseCase,
                preparePlayback = preparePlayback,
                resolveLocalTracks = resolveLocalTracks,
                observeBookProgress = observeBookProgress,
                connectivityObserver = connectivityObserver,
                streamHealth = streamHealth,
            )
        private val resumption =
            LastBookResumption(
                player = player,
                lastBook = lastBook,
                loader = loader,
                sources = sources,
                items = items,
                serverPlaces = serverPlaces,
                connect = ::connect,
                observeSession = observeSessionUseCase,
                resolveLocalTracks = resolveLocalTracks,
                coverArtCache = coverArtCache,
            )
        private val connecting = Mutex()
        private var retrying: Job? = null

        init {
            connectionScope.launch { connect() }
            followSignIns()
            followPlayer()
            listening.followSettings()
            followStreamTrouble()
        }

        /** The connected controller, connecting first when there's none; null when it can't connect now. */
        private suspend fun connect(): Player? {
            player.controller?.let { return it }
            return connecting.withLock {
                player.controller ?: try {
                    controllerConnector
                        .connect(onDisconnected = { connectionScope.launch { onControllerLost() } })
                        ?.also { controller ->
                            player.controller = controller
                            controller.addListener(PlayerListener())
                            player.refresh()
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
            player.controller = null
            resumption.cancel()
            // the last book, shown with nothing loaded, lost nothing
            if (!player.state.value.isRestored) stop()
        }

        /**
         * Signed out, the player stops, and the last book stays the account's: an expired session keeps the account's
         * data, and a logout forgets it itself. At each sign-in, the app's start included, the account's last book
         * comes back.
         */
        private fun followSignIns() {
            connectionScope.launch {
                var isSignedIn = false
                observeSessionUseCase()
                    .map { it?.signInKey }
                    .distinctUntilChanged()
                    .collectLatest { signInKey ->
                        // a sign-in replaced with no sign-out seen ends too
                        if (isSignedIn) stop()
                        isSignedIn = signInKey != null
                        if (signInKey != null) lastBook.bringBack(signInKey)
                    }
            }
        }

        override suspend fun awaitLastBook(signInKey: String) = lastBook.awaitBroughtBack(signInKey)

        /** Loads that keep failing while the book plays on from what it has. */
        private fun followStreamTrouble() {
            connectionScope.launch {
                streamHealth.troubled.collect {
                    val controller = player.controller ?: return@collect
                    val book = player.book ?: return@collect
                    if (controller.playbackState == Player.STATE_IDLE) return@collect
                    Timber.i("Book %s plays on, but more of it can't load", book.id)
                    told.tell(PlaybackNotice.StreamTrouble)
                }
            }
        }

        private fun followPlayer() {
            connectionScope.launch {
                while (true) {
                    onTick(clock.nowMillis())
                    delay(TICK_MILLIS)
                }
            }
        }

        private fun onTick(nowMs: Long) {
            val state = player.state
            if (state.value.isRestored) {
                // nothing plays; only a sleep timer counts down
                state.update { it.copy(sleepRemainingMs = sleepTimer.remainingMs(nowMs)) }
                return
            }
            val controller = player.controller ?: return
            if (state.value.isPreparing) return
            val seconds = player.bookSeconds()
            state.update {
                it.copy(
                    currentPositionMs = controller.currentPosition,
                    currentBookPositionSeconds = seconds,
                    sleepRemainingMs = sleepTimer.remainingMs(nowMs),
                )
            }
            listening.onTick(seconds, nowMs, controller.playbackParameters.speed, controller.isPlaying)
            sleepTimer.onTick(seconds, nowMs)
            if (player.book == null || !controller.isPlaying) return
            player.serverPlace?.onPlayed()
            player.markPlaceUpdated(nowMs)
            saver.onPlayedSecond()
        }

        /**
         * Plays [audiobook] from [startPositionSeconds], or where it was left: the device's place, or the server's when
         * it answers within [ResolveResumePositionUseCase.SERVER_WAIT_MILLIS] with a newer one.
         */
        fun playAudiobook(
            audiobook: Audiobook,
            startPositionSeconds: Double? = null,
        ) = loader.play(audiobook, startPositionSeconds?.let(BookStart::At) ?: BookStart.Resume())

        /**
         * The last book as the session's player takes it when a controller outside the app (a headset, the system's
         * media controls) plays with nothing loaded, from the device alone; null when there's none to resume. With
         * [forPlayback] false the system only asks what it is, for its resumption controls, and nothing is loaded.
         */
        @OptIn(UnstableApi::class)
        suspend fun resumeLastBook(forPlayback: Boolean): MediaSession.MediaItemsWithStartPosition? =
            resumption.resume(forPlayback)

        /** A stop ends even a resumption whose player is still empty and already idle. */
        internal fun cancelResumption() = resumption.cancel()

        /** Doesn't connect to the playback service: only [playAudiobook] does. */
        fun play() {
            if (player.state.value.isPreparing) return
            val restored = lastBook.showing
            val controller = player.controller
            when {
                // the last book resumes as any book does, the place shown being the device's
                restored != null -> loader.play(restored.audiobook, BookStart.Resume(lastBook.placeOf(restored)))

                controller == null -> return

                controller.playbackState == Player.STATE_IDLE -> tryAgain(controller)

                player.book == null -> player.play()

                else -> player.serverPlace?.play()
            }
        }

        /** After an error the player is idle: it tries again, from the device if its track has downloaded since. */
        private fun tryAgain(controller: Player) {
            retrying?.cancel()
            val book = player.book
            retrying =
                (book?.scope ?: connectionScope).launch {
                    book?.let { sources.playCurrentFromDevice(it) }
                    controller.prepare()
                    controller.play()
                }
        }

        fun pause() {
            player.serverPlace?.endPlayWait(thenPlay = false)
            player.pause()
            saver.save()
        }

        fun stopPlayback() {
            saver.save()
            val stopped = player.bookId
            stop()
            // stopped by the listener, it doesn't come back
            stopped?.let(lastBook::forget)
        }

        /** For a book whose progress is about to be set another way (marked finished, reset). */
        fun stopWithoutSaving() = stop()

        suspend fun stopForLogout() {
            try {
                // the sign-out's flush tries the server even while it's out of reach: there's no later for it
                SignOutFlush.run { saver.saveNow() }
                // recorded before the sign-out sends what's left of it
                listening.endNow()
            } finally {
                stop()
            }
        }

        private fun stop() {
            resumption.cancel()
            player.bookId?.let { Timber.i("Playback of %s stopped", it) }
            loader.cancel()
            retrying?.cancel()
            sleepTimer.clear()
            lastBook.clear()
            player.clear()
        }

        /** Null while a book prepares: the player still holds the last one, which a seek would move instead. */
        private fun controllerForSeek(): Player? = player.controller?.takeUnless { player.state.value.isPreparing }

        fun seekTo(positionMs: Long) {
            lastBook.showing?.let { book ->
                // a place in the track the seek bar shows
                val tracks = book.detail?.tracks.orEmpty()
                val track = calculator.resolveSeekPosition(book.positionSeconds, tracks).trackIndex
                lastBook.seek(calculator.absolutePosition(track, positionMs, tracks))
                return
            }
            val controller = controllerForSeek() ?: return
            seek(controller.currentMediaItemIndex to positionMs) { it.seekTo(positionMs) }
        }

        /**
         * Seeks only while [expectedAudiobookId], when given, is the loaded book. While a book prepares nothing
         * seeks: a place picked in the preparing book itself is where it starts, and anything else is ignored.
         */
        fun seekToBookSeconds(
            absoluteSeconds: Double,
            expectedAudiobookId: String? = null,
        ) {
            val state = player.state.value
            if (state.isPreparing) {
                val preparing = state.audiobook?.id?.takeIf { it == expectedAudiobookId } ?: return
                loader.pickStart(preparing, absoluteSeconds.coerceAtLeast(0.0))
                return
            }
            lastBook.showing?.let { book ->
                if (expectedAudiobookId == null || expectedAudiobookId == book.audiobook.id) {
                    lastBook.seek(absoluteSeconds)
                }
                return
            }
            val controller = controllerForSeek() ?: return
            val book = player.book
            if (expectedAudiobookId != null && expectedAudiobookId != book?.id) return
            if (book == null) {
                val positionMs = (absoluteSeconds * MILLIS_PER_SECOND).toLong().coerceAtLeast(0L)
                player.seek(controller.currentMediaItemIndex to positionMs) { it.seekTo(positionMs) }
                return
            }
            seekInBook(book, absoluteSeconds)
        }

        /** Through [ChapterNavigator], as from every controller: a press while the last jump settles does nothing. */
        fun skipToNextChapter() = jumpChapter("forward", chapterNavigator::nextChapter)

        fun skipToPreviousChapter() = jumpChapter("back", chapterNavigator::previousChapter)

        private fun jumpChapter(
            direction: String,
            targetFrom: (Double) -> Double?,
        ) {
            val position =
                lastBook.showing?.positionSeconds ?: controllerForSeek()?.let { player.bookSeconds() } ?: return
            val target = targetFrom(position) ?: return
            Timber.i("Chapter jump %s from %d s to %d s", direction, position.toLong(), target.toLong())
            if (lastBook.showing != null) seekLastBookTo(target) else seekToBookSeconds(target)
        }

        /** Goes where [ChapterNavigator] sent a skip: the last book's place moves on the device, and lands at once. */
        private fun seekLastBookTo(seconds: Double) {
            lastBook.seek(seconds)
            chapterNavigator.landed(seconds)
        }

        fun seekForward(amountMs: Long = AppSettings.DEFAULT_SKIP_FORWARD_SECONDS * 1_000L) =
            skipBy(amountMs / MILLIS_PER_SECOND)

        fun seekBackward(amountMs: Long = AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS * 1_000L) =
            skipBy(-amountMs / MILLIS_PER_SECOND)

        /** A seek skip, in book seconds across audio files: one pressed before the last landed adds to it. */
        private fun skipBy(seconds: Double) {
            lastBook.showing?.let { book ->
                seekLastBookTo(chapterNavigator.skip(book.positionSeconds, seconds))
                return
            }
            val controller = controllerForSeek() ?: return
            val book = player.book
            if (book == null) {
                val positionMs = (controller.currentPosition + (seconds * MILLIS_PER_SECOND).toLong()).coerceAtLeast(0L)
                seek(controller.currentMediaItemIndex to positionMs) { it.seekTo(positionMs) }
                return
            }
            val from = player.place()
            seekInBook(book, chapterNavigator.skip(from.currentTimeSeconds, seconds), skippedFrom = from)
        }

        private fun seekInBook(
            book: LoadedBook,
            seconds: Double,
            skippedFrom: PlaybackProgress? = null,
        ) {
            val target = calculator.resolveSeekPosition(seconds, book.tracks)
            seek(target.trackIndex to target.offsetMs, seconds, skippedFrom) {
                it.seekTo(target.trackIndex, target.offsetMs)
            }
        }

        /** A seek the listener asked for, which [seek] makes. */
        private fun seek(
            landsAt: Pair<Int, Long>,
            landsAtSeconds: Double? = null,
            skippedFrom: PlaybackProgress? = null,
            seek: (Player) -> Unit,
        ) {
            player.seek(landsAt, seek)
            onMoved(landsAtSeconds ?: player.bookSeconds(), skippedFrom)
        }

        /**
         * The listener moved the book to [seconds], in the app or outside it: a new place that isn't listening, saved
         * once. A seek skip [skippedFrom] a place the book paused at long ago is saved once the server has answered; a
         * place picked ends such a wait.
         */
        private fun onMoved(
            seconds: Double,
            skippedFrom: PlaybackProgress?,
        ) {
            val waitsForServer = player.serverPlace?.onMoved(skippedFrom) == true
            listening.restartAt(seconds)
            if (waitsForServer) return
            player.markPlaceUpdated()
            player.book?.restartPause(clock.nowMillis())
            saver.save()
            player.serverPlace?.endPlayWait(thenPlay = true)
        }

        /** Where playback is in the whole book this moment, read from the player; null with no book loaded. */
        fun currentBookPositionSeconds(): Double? {
            val state = player.state.value
            if (player.controller == null || state.audiobook == null || state.isPreparing ||
                state.isRestored
            ) {
                return null
            }
            return player.bookSeconds()
        }

        fun setPlaybackSpeed(speed: Float) {
            val controller = player.controller ?: return
            controller.setPlaybackSpeed(speed)
            player.state.update { it.copy(playbackSpeed = speed) }
        }

        fun startSleepTimer(minutes: Int) = sleepTimer.start(minutes)

        fun startSleepAtChapterEnd(targetBookSeconds: Double) = sleepTimer.startAtChapterEnd(targetBookSeconds)

        fun cancelSleepTimer() = sleepTimer.cancel()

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

        /** What happens in the player, whoever did it: the app's own plays, pauses and seeks are settled as it does them. */
        internal inner class PlayerListener : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) streamHealth.onPlaying()
                player.refresh()
            }

            // A pause from anywhere saves the place, including a headset button, a call or headphones coming out.
            override fun onPlayWhenReadyChanged(
                playWhenReady: Boolean,
                reason: Int,
            ) {
                val book = player.book
                val nowMs = clock.nowMillis()
                if (!playWhenReady) {
                    book?.pausedAtMs = nowMs
                    if (!player.isPausingItself) saver.save()
                    return
                }
                val wasPausedLong = book?.isPausedLongAgo(nowMs) == true
                book?.pausedAtMs = null
                if (wasPausedLong && !player.isPlayingItself) player.serverPlace?.onPlayedAfterLongPause()
            }

            // so is a seek from outside the app's own controls (the app's own save themselves)
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK || player.isSeekingItself) return
                if (player.confirmsOwnSeek(newPosition)) return
                // a seek skip of the session's player ([SessionPlayer]), rather than a place picked there
                val isSkip = player.book != null && chapterNavigator.isSkipLanding(player.bookSeconds(newPosition))
                val skippedFrom = if (isSkip) player.place(player.bookSeconds(oldPosition)) else null
                onMoved(player.bookSeconds(), skippedFrom)
            }

            // PlaybackService logs the error itself, whoever drove the player; this only tells the app
            override fun onPlayerError(error: PlaybackException) {
                val failure = failureOf(error)
                Timber.d(error, "Playback of %s stopped: %s (%s)", player.book?.id, error.errorCodeName, failure)
                // a book that hasn't played since it loaded couldn't start: its stream isn't tried again
                val hasStarted = streamHealth.hasPlayed
                told.tell(if (hasStarted) PlaybackNotice.Stopped(failure) else PlaybackNotice.CouldNotPlay(failure))
            }

            override fun onEvents(
                source: Player,
                events: Player.Events,
            ) {
                if (player.book?.isResuming == true && !source.currentTimeline.isEmpty) resumption.finish()
                if (!events.containsAny(
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    )
                ) {
                    return
                }
                player.refresh()
                if (source.playbackState == Player.STATE_IDLE) onIdle(source, events)
                if (source.playbackState == Player.STATE_ENDED) {
                    listening.onPlayedToEnd(player.bookSeconds(), player.state.value.playbackSpeed)
                    saver.save(force = true)
                }
            }

            /** A stop from outside the app: the book stays, and its place is saved. An error's idle is none. */
            private fun onIdle(
                source: Player,
                events: Player.Events,
            ) {
                val book = player.book ?: return
                if (!events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) || source.playerError != null) return
                if (player.state.value.isPreparing) return
                book.pausedAtMs = clock.nowMillis()
                player.serverPlace?.dropLate()
                // a stop that also paused already saved for that pause
                if (!events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED) || source.playWhenReady) saver.save()
            }
        }

        private companion object {
            const val MILLIS_PER_SECOND = 1_000.0
            const val TICK_MILLIS = 1_000L
            val IO_ERROR_CODES = PlaybackException.ERROR_CODE_IO_UNSPECIFIED until 3000
        }
    }
