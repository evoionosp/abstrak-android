package org.evoionosp.abstrak.playback

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgress
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * PlaybackConnection over a real MediaController, connected to a real MediaSession: the order and
 * timing of the player events it sees are the controller's own, not ones a test makes up. That's
 * what its own pauses and seeks depend on to save once (the controller tells its listeners about
 * them while making them), and what a pause or seek from outside the app (the session's player)
 * looks like when it arrives.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackConnectionControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = BookPlayer()
    private lateinit var session: MediaSession
    private lateinit var controller: MediaController
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val saveProgress = mockk<SavePlaybackProgressUseCase>()
    private val pulledProgress = PulledProgressEvents()
    private var nowMs = 1_000_000L
    private lateinit var connection: PlaybackConnection

    @Before
    fun setUp() {
        session = MediaSession.Builder(context, player).setId("abstrak-test").build()
        val connecting = MediaController.Builder(context, session.token).buildAsync()
        idleUntil { connecting.isDone }
        controller = connecting.get()
        coEvery { saveProgress(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            ProgressSaveResult.SAVED
        connection = connection()
        connection.playAudiobook(book)
        idleUntil { connection.playbackState.value.let { it.audiobook != null && !it.isPreparing } }
        // listened long enough for the book's saves to count
        idleFor(Duration.ofSeconds(16))
        clearMocks(saveProgress, answers = false)
    }

    @After
    fun tearDown() {
        scope.cancel()
        controller.release()
        session.release()
        idle()
    }

    @Test
    fun `a chapter jump made in the app saves once, though the controller reports it too`() {
        connection.seekToBookSeconds(250.0)
        idle()
        assertEquals(2, player.currentMediaItemIndex)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 250.0..251.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `skipping back in the app saves once`() {
        connection.seekBackward()
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a pause made in the app saves once`() {
        connection.pause()
        idle()
        assertEquals(false, player.playWhenReady)
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a pause and a seek from outside the app (the notification, a headset) each save once`() {
        player.pause()
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        player.seekTo(1, 30_000L)
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 130.0..131.0 }, any(), any(), any()) }
        coVerify(exactly = 2) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `moving a paused book to pulled progress saves nothing back, nor does stopping there`() {
        connection.pause()
        idle()
        clearMocks(saveProgress, answers = false)
        val pulled = PlaybackProgress(250.0, durationSeconds = 300.0, isFinished = false, lastUpdateMillis = nowMs + 1)
        pulledProgress.publish(PulledProgress("book-1", pulled))
        idle()
        assertEquals(2, player.currentMediaItemIndex)
        connection.stopPlayback()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    /**
     * Runs what the main thread has to do now, letting a few milliseconds pass as they do between
     * one call and the next on a device: the controller trusts the session's position only when
     * it's newer than its own last play or pause.
     */
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))

    /** Lets [time] pass on the main thread's clock (and the connection's), running what falls due. */
    private fun idleFor(time: Duration) {
        repeat(time.seconds.toInt()) {
            nowMs += 1_000L
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        }
    }

    private fun idleUntil(condition: () -> Boolean) {
        repeat(200) {
            if (condition()) return
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
        check(condition()) { "still waiting" }
    }

    private fun connection(): PlaybackConnection {
        val getValidSession = mockk<GetValidSessionUseCase>()
        val signedIn = LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com")
        coEvery { getValidSession() } returns signedIn
        val prepare = mockk<PreparePlaybackUseCase>()
        coEvery { prepare(any(), any(), any(), any()) } returns PlaybackPreparation.Ready(detail)
        val resolveResume = mockk<ResolveResumePositionUseCase>()
        coEvery { resolveResume(any(), any(), any()) } returns 0.0
        val observeSession = mockk<ObserveSessionUseCase>()
        every { observeSession() } returns MutableStateFlow(signedIn)
        val settings = mockk<AppSettingsStore>()
        every { settings.settings } returns MutableStateFlow(AppSettings())
        val deleteFinished = mockk<DeleteFinishedChapterDownloadsUseCase>()
        coEvery { deleteFinished(any(), any(), any()) } returns DeleteFinishedChapterDownloadsResult.Deleted(0)
        val resolveLocalTracks = mockk<ResolveLocalTracksUseCase>()
        coEvery { resolveLocalTracks(any(), any()) } returns emptyMap()
        val observeDownloads = mockk<ObserveBookDownloadsUseCase>()
        every { observeDownloads(any()) } returns emptyFlow()
        val connectivity = mockk<ConnectivityObserver>()
        every { connectivity.isConnected() } returns true
        return PlaybackConnection(
            getValidSessionUseCase = getValidSession,
            calculator = PlaybackPositionCalculator(),
            preparePlayback = prepare,
            resolveResumePosition = resolveResume,
            savePlaybackProgress = saveProgress,
            controllerConnector =
                object : MediaControllerConnector {
                    override suspend fun connect(onDisconnected: () -> Unit): Player = controller
                },
            connectionScope = scope,
            observeSessionUseCase = observeSession,
            clock = PlaybackClock { nowMs },
            appSettingsStore = settings,
            deleteFinishedChapterDownloads = deleteFinished,
            resolveLocalTracks = resolveLocalTracks,
            observeBookDownloads = observeDownloads,
            pulledProgressEvents = pulledProgress,
            connectivityObserver = connectivity,
            progressReadOrder = ProgressReadOrder(),
        )
    }

    private val book = Audiobook("book-1", "lib-1", "The Book", "Author", "", null, durationInSeconds = 300)

    private val detail =
        AudiobookDetail(
            audiobook = book,
            description = null,
            chapters =
                listOf(
                    AudiobookChapter("Chapter One", 0, 100),
                    AudiobookChapter("Chapter Two", 100, 200),
                    AudiobookChapter("Chapter Three", 200, null),
                ),
            tracks = (0..2).map { AudiobookTrack(it, it * 100L, 100L, "Track $it", "https://example.com/$it.mp3", "audio/mpeg") },
            refreshedAtMillis = 0L,
        )

    /**
     * The service's player, with what this test needs of one: a playlist of 100 s tracks it plays,
     * pauses and seeks in. Media3's SimpleBasePlayer reports its changes to the session as any
     * player does.
     */
    private class BookPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var state =
            State
                .Builder()
                .setAvailableCommands(
                    Player.Commands
                        .Builder()
                        .addAllCommands()
                        .build(),
                ).setPlaybackState(Player.STATE_IDLE)
                .build()

        override fun getState(): State = state

        private fun change(edit: State.Builder.() -> Unit): ListenableFuture<*> {
            state = state.buildUpon().apply(edit).build()
            return Futures.immediateVoidFuture()
        }

        override fun handleSetMediaItems(
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ) = change {
            setPlaylist(
                mediaItems.map {
                    MediaItemData
                        .Builder(it.mediaId)
                        .setMediaItem(it)
                        .setDurationUs(TRACK_DURATION_US)
                        .build()
                },
            )
            setCurrentMediaItemIndex(startIndex.coerceAtLeast(0))
            setContentPositionMs(startPositionMs.takeIf { it != C.TIME_UNSET } ?: 0L)
        }

        override fun handlePrepare() = change { setPlaybackState(Player.STATE_READY) }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) =
            change { setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int,
        ) = change {
            if (mediaItemIndex != C.INDEX_UNSET) setCurrentMediaItemIndex(mediaItemIndex)
            setContentPositionMs(positionMs.coerceAtLeast(0L))
        }

        override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters) =
            change { setPlaybackParameters(playbackParameters) }

        override fun handleStop() = change { setPlaybackState(Player.STATE_IDLE) }

        override fun handleRemoveMediaItems(
            fromIndex: Int,
            toIndex: Int,
        ) = change { setPlaylist(emptyList()) }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

        private companion object {
            const val TRACK_DURATION_US = 100_000_000L
        }
    }
}
