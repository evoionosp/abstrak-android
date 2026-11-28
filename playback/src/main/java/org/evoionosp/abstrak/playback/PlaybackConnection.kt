package org.evoionosp.abstrak.playback
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressSyncPolicy
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

interface MediaControllerConnector {
    /**
     * Connects to the playback service. Throws when it can't; [onDisconnected] runs if the
     * connection is lost later (the service stopped or crashed), after which a new one is needed.
     */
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
        private val controllerConnector: MediaControllerConnector,
        private val connectionScope: CoroutineScope,
        private val observeSessionUseCase: ObserveSessionUseCase,
        private val clock: PlaybackClock,
        private val appSettingsStore: AppSettingsStore,
        private val deleteFinishedChapterDownloads: DeleteFinishedChapterDownloadsUseCase,
        private val resolveLocalTracks: ResolveLocalTracksUseCase,
        private val observeBookDownloads: ObserveBookDownloadsUseCase,
        private val pulledProgressEvents: PulledProgressEvents,
        private val connectivityObserver: ConnectivityObserver,
        private val progressReadOrder: ProgressReadOrder,
    ) {
        private val _playbackState = MutableStateFlow(PlaybackState())
        val playbackState = _playbackState.asStateFlow()
        private val _notices = Channel<PlaybackNotice>(Channel.BUFFERED)
        val notices: Flow<PlaybackNotice> = _notices.receiveAsFlow()
        private var mediaController: Player? = null
        private var currentAudiobookId: String? = null
        private var currentLibraryId: String? = null
        private var currentChapters: List<AudiobookChapter> = emptyList()
        private var currentTracks: List<AudiobookTrack> = emptyList()
        private var currentTotalDurationSeconds: Double = 0.0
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

        /**
         * Whether the last sample was reached by listening, not by a seek: playing off the end of
         * the book finishes its last chapter only then.
         */
        private var sampledWhileListening = false

        /**
         * When this device last set the loaded book's position: loading, listening, seeking or
         * saving it. It is on the clock that stamps each save's lastUpdate, so pulled progress is
         * compared with it the way ProgressMerge compares records.
         */
        private var positionUpdatedAtMs: Long = 0L

        /** True while this class pauses the player itself and saves for that pause on its own. */
        private var pausingHere = false

        /**
         * True while this class seeks the player itself: it saves for that seek on its own, once, or
         * not at all for a move to pulled progress, so the player's own seek event mustn't save it.
         */
        private var seekingHere = false

        /**
         * Where this class's own seeks landed (track and position), until the session confirms them.
         * A MediaController reports a seek it makes twice: at once, while seeking ([seekingHere]),
         * and again when the session's update for it arrives, and that second report is the same
         * seek, not one from outside the app.
         */
        private val ownSeekLandings = ArrayDeque<Pair<Int, Long>>()

        /**
         * The loaded book sits where pulled progress put it, and nothing here has moved it since: the
         * server already has that place, dated when it was listened to, so saving it again (a pause,
         * a stop, switching books) would only echo it stamped now.
         */
        private var atPulledPlace = false

        /**
         * A place picked in the book still preparing (a chapter or bookmark of the book shown), and
         * that book: where it starts once loaded, instead of where it was left.
         */
        private var pickedStart: Pair<String, Double>? = null
        private val finishedChapters = mutableSetOf<Int>()
        private var autoDeleteFinishedDownloads: Boolean = false

        private val connectMutex = Mutex()

        init {
            connectionScope.launch { controller() }
            startProgressUpdateLoop()
            stopWhenSignedOut()
            observeAutoDeleteSetting()
            followPulledProgress()
        }

        private fun observeAutoDeleteSetting() {
            connectionScope.launch {
                appSettingsStore.settings
                    .map { it.autoDeleteFinishedDownloads }
                    .distinctUntilChanged()
                    .collect { autoDeleteFinishedDownloads = it }
            }
        }

        private fun followPulledProgress() {
            connectionScope.launch {
                pulledProgressEvents.pulled.collect { pulled ->
                    val controller = mediaController ?: return@collect
                    if (pulled.audiobookId != currentAudiobookId || currentTracks.isEmpty()) return@collect
                    if (_playbackState.value.isPreparing) return@collect
                    // Newest wins, forwards or back. A book playing here is the newest listening
                    // there is, and an echo of a save made here is no newer than that save.
                    if (controller.isPlaying) return@collect
                    if (pulled.progress.lastUpdateMillis <= positionUpdatedAtMs) return@collect
                    val target = pulled.progress.resumeSeconds ?: return@collect
                    positionUpdatedAtMs = pulled.progress.lastUpdateMillis
                    // Already there, as with an echo of a save made here: nothing to move or say.
                    if (abs(target - currentAbsoluteSeconds(controller)) < SAME_POSITION_SECONDS) return@collect
                    val position = calculator.resolveSeekPosition(target, currentTracks)
                    // the server has this place already, dated when it was listened to: no save
                    seekHere(position.trackIndex to position.offsetMs) {
                        controller.seekTo(position.trackIndex, position.offsetMs)
                    }
                    atPulledPlace = true
                    restartListeningSample(target)
                    _playbackState.update { it.copy(currentBookPositionSeconds = target) }
                    _notices.trySend(PlaybackNotice.MovedToServerProgress(target))
                }
            }
        }

        private fun stopWhenSignedOut() {
            connectionScope.launch {
                observeSessionUseCase().collect { session ->
                    if (session == null) stopPlayback()
                }
            }
        }

        /**
         * The connected controller, connecting first when there's none: at start, after a failed
         * attempt, or after the service went away. Null when it can't connect now.
         */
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
                    Log.w(TAG, "Connecting to the playback service failed", e)
                    null
                }
            }
        }

        /**
         * The service stopped or crashed, and the book with it: nothing is loaded until a book is
         * started again. Media3 has already released the lost controller (its onDisconnected says
         * no release() is needed after it).
         */
        private fun onControllerLost() {
            mediaController = null
            stopNow()
        }

        fun playAudiobook(
            audiobook: Audiobook,
            startPositionSeconds: Double? = null,
        ) {
            _playbackState.update {
                it.copy(
                    audiobook = audiobook,
                    isPreparing = true,
                    isBuffering = false,
                    currentPositionMs = 0L,
                    durationMs = 0L,
                    currentBookPositionSeconds = startPositionSeconds ?: audiobook.progressSeconds ?: 0.0,
                )
            }
            prepareJob?.cancel()
            pickedStart = null
            prepareJob =
                connectionScope.launch {
                    if (!load(audiobook, startPositionSeconds)) {
                        pickedStart = null
                        _playbackState.update { it.copy(audiobook = loadedAudiobook, isPreparing = false) }
                        updateState()
                    }
                }
        }

        private suspend fun load(
            audiobook: Audiobook,
            startPositionSeconds: Double?,
        ): Boolean {
            val controller = controller() ?: return couldNotPlay(PlaybackFailure.UNKNOWN)
            pauseHere(controller)
            saveCurrentProgressNow()
            cancelSleepTimer()
            val session = getValidSessionUseCase() ?: return false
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
                    PlaybackPreparation.NoAudio -> return couldNotPlay(PlaybackFailure.NO_AUDIO)
                    is PlaybackPreparation.Failed -> return couldNotPlay(prepared.error.toPlaybackFailure())
                }
            val localTracks = resolveLocalTracks(audiobook.id, detail.tracks)
            val mediaItems =
                detail.tracks.map { track ->
                    mediaItem(audiobook, track, detail.chapters, localTracks[track.index])
                }
            val resumeSeconds =
                startPositionSeconds
                    ?: resolveResumePosition(session.baseUrl, session.accessToken, audiobook)
            // a chapter or bookmark picked while it prepared is where the listener asked to go; read
            // after the last wait, so a pick made during any of it counts
            val startSeconds = pickedStart?.takeIf { it.first == audiobook.id }?.second ?: resumeSeconds
            pickedStart = null
            val start = calculator.resolveSeekPosition(startSeconds, detail.tracks)
            val startTrack = detail.tracks.getOrNull(start.trackIndex)
            if (startTrack != null && startTrack.index !in localTracks && !connectivityObserver.isConnected()) {
                return couldNotPlay(PlaybackFailure.OFFLINE)
            }
            currentAudiobookId = audiobook.id
            currentLibraryId = audiobook.libraryId
            currentChapters = detail.chapters
            currentTracks = detail.tracks
            localTrackPaths = localTracks
            currentTotalDurationSeconds =
                calculator.totalDurationSeconds(audiobook, detail.tracks)
            restartListeningSample(startSeconds)
            positionUpdatedAtMs = lastTickAtMs
            atPulledPlace = false
            ownSeekLandings.clear()
            finishedChapters.clear()
            secondsSinceServerSave = 0
            secondsPlayedSinceLoad = 0
            controller.setMediaItems(mediaItems, start.trackIndex, start.offsetMs)
            controller.prepare()
            controller.play()
            loadedAudiobook = audiobook
            _playbackState.update { it.copy(audiobook = audiobook, isPreparing = false) }
            updateState()
            followLoadedDownloads(audiobook.id)
            return true
        }

        private fun couldNotPlay(failure: PlaybackFailure): Boolean {
            _notices.trySend(PlaybackNotice.CouldNotPlay(failure))
            return false
        }

        private fun CatalogError.toPlaybackFailure(): PlaybackFailure =
            when (this) {
                CatalogError.CONNECTIVITY_UNAVAILABLE -> PlaybackFailure.OFFLINE
                CatalogError.NOT_FOUND -> PlaybackFailure.NOT_FOUND
                CatalogError.AUTH, CatalogError.NETWORK, CatalogError.UNKNOWN -> PlaybackFailure.SERVER
                CatalogError.NO_AUDIOBOOK_LIBRARIES -> PlaybackFailure.UNKNOWN
            }

        private fun failureOf(error: PlaybackException): PlaybackFailure =
            when {
                error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlaybackFailure.UNKNOWN
                error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlaybackFailure.UNKNOWN
                error.errorCode !in IO_ERROR_CODES -> PlaybackFailure.UNKNOWN
                connectivityObserver.isConnected() -> PlaybackFailure.SERVER
                else -> PlaybackFailure.OFFLINE
            }

        private fun mediaItem(
            audiobook: Audiobook,
            track: AudiobookTrack,
            chapters: List<AudiobookChapter>,
            localPath: String?,
        ): MediaItem {
            val chapterTitle = calculator.chapterTitleForTrack(track, chapters)
            val artworkUri = audiobook.coverUrl.takeIf { it.isNotBlank() }?.let(Uri::parse)
            return MediaItem
                .Builder()
                .setMediaId(track.index.toString())
                .setUri(localPath?.let { File(it).toURI().toString() } ?: track.remoteUrl)
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setTitle(audiobook.title)
                        .setArtist(chapterTitle)
                        .setAlbumTitle(audiobook.title)
                        .setAlbumArtist(audiobook.author)
                        .setDisplayTitle(audiobook.title)
                        .setSubtitle(chapterTitle)
                        .apply { artworkUri?.let(::setArtworkUri) }
                        .build(),
                ).build()
        }

        /**
         * Follows the loaded book's downloads: a track deleted while loaded streams instead, and one
         * that finishes downloading plays from the device, except the track playing now, which keeps
         * streaming so playback doesn't skip.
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
                    Log.w(TAG, "Deleting finished chapters of $audiobookId failed", e)
                }
            }
        }

        private suspend fun saveCurrentProgressNow() {
            progressToSave(force = false)?.let { save(it) }
        }

        private data class ProgressSnapshot(
            val libraryId: String,
            val audiobookId: String,
            val absoluteSeconds: Double,
            val totalSeconds: Double?,
            val takenAtMs: Long,
            /** Where this read falls among every progress read in the app ([ProgressReadOrder]). */
            val readOrder: Long,
        )

        private fun progressToSave(force: Boolean): ProgressSnapshot? {
            val controller = mediaController ?: return null
            val audiobookId = currentAudiobookId ?: return null
            val libraryId = currentLibraryId ?: return null
            if (currentTracks.isEmpty()) return null
            if (controller.currentMediaItemIndex == C.INDEX_UNSET) return null
            if (!force && secondsPlayedSinceLoad < ProgressSyncPolicy.INTERVAL_SECONDS) return null
            if (atPulledPlace) return null
            val absoluteSeconds = currentAbsoluteSeconds(controller)
            val takenAtMs = clock.nowMs()
            markPositionUpdated(takenAtMs)
            return ProgressSnapshot(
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

        /**
         * Plays the loaded book. Like [pause], it doesn't connect to the playback service: after the
         * service went away nothing is loaded ([onControllerLost]), and only starting a book
         * ([playAudiobook]) connects again.
         */
        fun play() {
            if (_playbackState.value.isPreparing) return
            val controller = mediaController ?: return
            if (controller.playbackState != Player.STATE_IDLE) {
                controller.play()
                return
            }
            // After an error the player is idle: try again, from the device if the track it was on
            // has finished downloading since (a track playing keeps streaming while its download ends).
            retryJob?.cancel()
            retryJob =
                connectionScope.launch {
                    playCurrentTrackFromDevice(controller)
                    controller.prepare()
                    controller.play()
                }
        }

        /** Puts the downloaded file in place of the stream the player was on, when there is one now. */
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
            mediaController?.let(::pauseHere)
            saveCurrentProgressAsync()
        }

        /** Pauses for a caller that saves the place itself, so the player's own pause event doesn't save it again. */
        private fun pauseHere(controller: Player) {
            pausingHere = true
            try {
                controller.pause()
            } finally {
                pausingHere = false
            }
        }

        fun stopPlayback() {
            saveCurrentProgressAsync()
            stopNow()
        }

        /**
         * Stops without saving where playback was, for a book whose progress is about to be set
         * another way (marked finished, reset), which that save would otherwise follow.
         */
        fun stopWithoutSaving() {
            stopNow()
        }

        suspend fun stopForLogout() {
            try {
                saveCurrentProgressNow()
            } finally {
                stopNow()
            }
        }

        private fun stopNow() {
            prepareJob?.cancel()
            prepareJob = null
            retryJob?.cancel()
            retryJob = null
            localTracksJob?.cancel()
            localTracksJob = null
            localTrackPaths = emptyMap()
            loadedAudiobook = null
            mediaController?.stop()
            mediaController?.clearMediaItems()
            sleepJob?.cancel()
            sleepJob = null
            currentAudiobookId = null
            currentLibraryId = null
            currentChapters = emptyList()
            currentTracks = emptyList()
            currentTotalDurationSeconds = 0.0
            positionUpdatedAtMs = 0L
            atPulledPlace = false
            pickedStart = null
            ownSeekLandings.clear()
            finishedChapters.clear()
            secondsSinceServerSave = 0
            secondsPlayedSinceLoad = 0
            _playbackState.value = PlaybackState()
        }

        /**
         * The player while it holds the book shown, else null: while the next book prepares, the
         * player still has the last one loaded, and a seek meant for the one shown would move (and
         * save) that one instead.
         */
        private fun controllerForSeek(): Player? = mediaController?.takeUnless { _playbackState.value.isPreparing }

        fun seekTo(positionMs: Long) {
            val controller = controllerForSeek() ?: return
            seekAndSave(controller, controller.currentMediaItemIndex to positionMs) { controller.seekTo(positionMs) }
        }

        /**
         * Runs [seek], a seek this class makes on the player to [landsAt] (track and position), so
         * neither of the player's reports of it (one now, one when the session confirms it) saves it
         * again.
         */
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

        /** Whether [position] is the session confirming one of this class's own seeks, which it then forgets. */
        private fun confirmsOwnSeek(position: Player.PositionInfo): Boolean {
            val landing =
                ownSeekLandings.firstOrNull { (index, positionMs) ->
                    index == position.mediaItemIndex && abs(positionMs - position.positionMs) <= SAME_LANDING_MS
                } ?: return false
            ownSeekLandings.remove(landing)
            return true
        }

        /**
         * A seek the listener asked for, to [landsAt] (track and position): a new place, at
         * [landsAtSeconds] in the book (read from the player when not given), that isn't listening,
         * and is saved once.
         */
        private inline fun seekAndSave(
            controller: Player,
            landsAt: Pair<Int, Long>,
            landsAtSeconds: Double? = null,
            seek: () -> Unit,
        ) {
            seekHere(landsAt, seek)
            atPulledPlace = false
            restartListeningSample(landsAtSeconds ?: currentAbsoluteSeconds(controller))
            markPositionUpdated()
            saveCurrentProgressAsync()
        }

        /** A seek isn't listening: the next sample measures from where it landed, so it can't finish a chapter. */
        private fun restartListeningSample(atBookSeconds: Double) {
            lastTickBookSeconds = atBookSeconds
            lastTickAtMs = clock.nowMs()
            sampledWhileListening = false
        }

        /**
         * Goes to [absoluteSeconds] in the loaded book; with [expectedAudiobookId], only while that's
         * the book loaded (a chapter or bookmark picked for it). While a book prepares the player still
         * holds the last one, so nothing seeks: a place picked in the preparing book itself is where
         * it starts once loaded, and anything else is ignored.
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

        fun skipToNextChapter(chapters: List<AudiobookChapter>) {
            val controller = controllerForSeek() ?: return
            val position = currentAbsoluteSeconds(controller)
            val next = calculator.nextChapterStart(position, chapters) ?: return
            seekToBookSeconds(next)
        }

        fun skipToPreviousChapter(chapters: List<AudiobookChapter>) {
            val controller = controllerForSeek() ?: return
            val position = currentAbsoluteSeconds(controller)
            seekToBookSeconds(calculator.previousChapterTarget(position, chapters))
        }

        /** Where playback is in the whole book this moment, read from the player; null with no book loaded. */
        fun currentBookPositionSeconds(): Double? {
            val controller = mediaController ?: return null
            val state = _playbackState.value
            // while a book loads, the player still holds the last one
            if (state.audiobook == null || state.isPreparing) return null
            return currentAbsoluteSeconds(controller)
        }

        fun seekForward(amountMs: Long = SEEK_FORWARD_MS) {
            val controller = controllerForSeek() ?: return
            val positionMs = controller.currentPosition + amountMs
            seekAndSave(controller, controller.currentMediaItemIndex to positionMs) { controller.seekTo(positionMs) }
        }

        fun seekBackward(amountMs: Long = SEEK_BACKWARD_MS) {
            val controller = controllerForSeek() ?: return
            val positionMs = (controller.currentPosition - amountMs).coerceAtLeast(0)
            seekAndSave(controller, controller.currentMediaItemIndex to positionMs) { controller.seekTo(positionMs) }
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
            val speed = _playbackState.value.playbackSpeed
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
            }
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
        }

        fun startSleepAtChapterEnd(targetBookSeconds: Double) {
            cancelSleepTimer()
            _playbackState.update {
                it.copy(
                    sleepTimer = SleepTimerState.EndOfChapter(targetBookSeconds),
                    sleepRemainingMs = null,
                )
            }
        }

        fun cancelSleepTimer() {
            sleepJob?.cancel()
            sleepJob = null
            _playbackState.update { it.copy(sleepTimer = SleepTimerState.Off, sleepRemainingMs = null) }
        }

        private fun fireSleepTimer() {
            if (_playbackState.value.sleepTimer is SleepTimerState.Off) return
            sleepJob?.cancel()
            sleepJob = null
            _playbackState.update { it.copy(sleepTimer = SleepTimerState.Off, sleepRemainingMs = null) }
            pause()
        }

        private fun updateState() {
            val controller = mediaController ?: return
            if (_playbackState.value.isPreparing) return
            _playbackState.update {
                it.copy(
                    isPlaying = controller.isPlaying,
                    isBuffering = controller.playbackState == Player.STATE_BUFFERING && controller.playWhenReady,
                    durationMs = controller.duration,
                    currentPositionMs = controller.currentPosition,
                    playbackSpeed = controller.playbackParameters.speed,
                )
            }
        }

        internal inner class PlayerListener : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playbackState.update { it.copy(isPlaying = isPlaying) }
            }

            // A pause from anywhere saves the place: the app, the notification or lock screen, a
            // headset button, a call taking audio focus, or the headphones coming out.
            override fun onPlayWhenReadyChanged(
                playWhenReady: Boolean,
                reason: Int,
            ) {
                if (!playWhenReady && !pausingHere) saveCurrentProgressAsync()
            }

            // so is a seek from outside the app's own controls (the app's own save themselves)
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason != Player.DISCONTINUITY_REASON_SEEK || seekingHere) return
                // the session confirming a seek made here, which saved (or not) for itself
                if (confirmsOwnSeek(newPosition)) return
                atPulledPlace = false
                mediaController?.let { restartListeningSample(currentAbsoluteSeconds(it)) }
                markPositionUpdated()
                saveCurrentProgressAsync()
            }

            override fun onPlayerError(error: PlaybackException) {
                _notices.trySend(PlaybackNotice.Stopped(failureOf(error)))
            }

            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                if (events.containsAny(
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    )
                ) {
                    updateState()
                    if (player.playbackState == Player.STATE_ENDED) {
                        markChaptersPlayedToEnd(player)
                        saveCurrentProgressAsync(force = true)
                    }
                }
            }
        }

        companion object {
            private const val TAG = "PlaybackConnection"
            const val SEEK_FORWARD_MS = 30_000L
            const val SEEK_BACKWARD_MS = 15_000L
            private const val SAME_POSITION_SECONDS = 1.0

            /** How close the session's report of a seek is to where it landed here, for the same seek. */
            private const val SAME_LANDING_MS = 1_000L

            /** Own seeks awaiting the session's confirmation, the oldest dropped past this. */
            private const val MAX_OWN_SEEKS_AWAITED = 4
            private val IO_ERROR_CODES = PlaybackException.ERROR_CODE_IO_UNSPECIFIED until 3000
        }
    }
