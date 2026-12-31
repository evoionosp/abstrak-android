package org.evoionosp.abstrak.playback

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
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
import io.mockk.slot
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.CoverArtCache
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.stats.usecase.RecordListeningUseCase
import org.evoionosp.abstrak.domain.testing.EnglishNames
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeListeningSessionStore
import org.evoionosp.abstrak.domain.testing.FakeListeningSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** PlaybackConnection over a real MediaController and MediaSession, so the player events it sees come in Media3's order and timing. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackConnectionControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = BookPlayer()
    private val navigator = ChapterNavigator(PlaybackPositionCalculator())

    /** The service hands the session its player wrapped, as here. */
    private val sessionPlayer = SessionPlayer(player, navigator)
    private lateinit var session: MediaSession
    private lateinit var controller: MediaController
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val saveProgress = mockk<SavePlaybackProgressUseCase>()
    private val getValidSession = mockk<GetValidSessionUseCase>()
    private val signedIn = LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com", signInId = "sign-in-1")
    private val sessions = MutableStateFlow<LoginSession?>(signedIn)
    private val resolveResume = mockk<ResolveResumePositionUseCase>()
    private val lastBook = FakeLastBookStore()
    private val listeningStore = FakeListeningSessionStore()
    private val listeningSync = FakeListeningSyncScheduler()
    private val catalog = FakeAudiobookRepository()
    private val streamHealth = StreamHealth(scope)
    private var nowMs = 1_000_000L
    private lateinit var connection: PlaybackConnection
    private val notices = mutableListOf<PlaybackNotice>()

    @Before
    fun setUp() {
        session = MediaSession.Builder(context, sessionPlayer).setId("abstrak-test").build()
        val connecting = MediaController.Builder(context, session.token).buildAsync()
        idleUntil { connecting.isDone }
        controller = connecting.get()
        coEvery { saveProgress(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            ProgressSaveResult.SAVED
        connection = connection()
        scope.launch { connection.notices.collect { notices += it } }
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
    fun `the time listened is kept as the book plays, at any speed, and a pause ends nothing yet`() {
        val before = listened()
        controller.setPlaybackSpeed(2f)
        idleFor(Duration.ofSeconds(20))
        connection.pause()
        idleFor(Duration.ofSeconds(2))
        assertEquals(20.0, (listened() - before) / 1_000.0, 1.5)
        assertEquals("book-1", listening().single().audiobookId)
        assertEquals(1, listeningSync.scheduledAfterPause)
        assertEquals(0, listeningSync.scheduled)
    }

    @Test
    fun `a seek isn't listening`() {
        val before = listened()
        connection.seekToBookSeconds(250.0)
        idleFor(Duration.ofSeconds(10))
        connection.pause()
        idleFor(Duration.ofSeconds(2))
        assertEquals(10.0, (listened() - before) / 1_000.0, 1.5)
        assertEquals(1, listening().size)
    }

    @Test
    fun `another book ends the first one's listening, and stopping ends the second's`() {
        connection.playAudiobook(oneFileBook)
        idleUntil { connection.playbackState.value.let { it.audiobook?.id == "book-2" && !it.isPreparing } }
        assertEquals(1, listeningSync.scheduled)
        // the controller tells the old book's place for a few seconds more
        idleFor(Duration.ofSeconds(20))
        connection.stopPlayback()
        idle()
        assertEquals(2, listeningSync.scheduled)
        assertEquals(listOf("book-1", "book-2"), listening().map { it.audiobookId })
    }

    @Test
    fun `a sign-out keeps the last of the listening before the player stops`() {
        idleFor(Duration.ofSeconds(8))
        val before = listened()
        val stopping = scope.async { connection.stopForLogout() }
        idleUntil { stopping.isCompleted }
        assertTrue(listened() - before >= 5_000L)
        assertEquals(1, listeningSync.scheduled)
    }

    @Test
    fun `a queued pause save cannot use a new sign-in to the same account`() {
        sessions.value = signedIn.copy(accessToken = "access-2", signInId = "sign-in-2")
        connection.pause()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a queued pause save cannot use another account's sign-in`() {
        sessions.value = signedIn.copy(accessToken = "access-2", userId = "user-2", signInId = "sign-in-2")
        connection.pause()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `an outside stop save waiting for a session cannot use a replacement sign-in`() {
        val answer = CompletableDeferred<LoginSession?>()
        var saving = false
        coEvery { getValidSession() } coAnswers {
            saving = true
            answer.await()
        }
        val car = connect()
        car.stop()
        idleUntil { saving }
        val replacement = signedIn.copy(accessToken = "access-2", signInId = "sign-in-2")
        sessions.value = replacement
        answer.complete(replacement)
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        car.release()
    }

    @Test
    fun `a token refresh of the loaded sign-in still sends its save`() {
        sessions.value = signedIn.copy(accessToken = "access-2", refreshToken = "refresh-2")
        connection.pause()
        idle()
        coVerify(exactly = 1) { saveProgress("https://example.com", "access-2", "lib-1", "book-1", any(), any(), any(), any()) }
    }

    @Test
    fun `a stop from a car saves once and keeps the last book restorable`() {
        val car = connect()
        val stoppedAt = player.currentPosition / 1_000.0
        car.stop()
        idle()
        assertEquals(Player.STATE_IDLE, player.playbackState)
        assertTrue(player.playWhenReady)
        coVerify(exactly = 1) {
            saveProgress(any(), any(), "lib-1", "book-1", match { it in stoppedAt..stoppedAt + 1.0 }, any(), any(), any())
        }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        car.stop()
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertEquals("book-1", lastBook.lastBook?.audiobookId)
        car.release()
    }

    @Test
    fun `the app's stop saves once and forgets the last book`() {
        connection.stopPlayback()
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertEquals(null, lastBook.lastBook)
    }

    @Test
    fun `stopping a playing book without saving suppresses its idle event`() {
        connection.stopWithoutSaving()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a stop that also pauses saves only once`() {
        player.stopAndPause()
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `stopping without saving and an error's idle transition save nothing`() {
        player.fail(streamTimedOut())
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        connection.stopWithoutSaving()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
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
    fun `a headset's next jumps the skip forward length and saves once`() {
        val fromMs = player.currentPosition
        // what Media3 calls for a headset's or car's next button, and the notification's
        sessionPlayer.seekToNext()
        idle()
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in fromMs + 30_000L..fromMs + 31_000L)
        val landed = (fromMs + 30_000L) / 1_000.0
        coVerify(exactly = 1) {
            saveProgress(any(), any(), "lib-1", "book-1", match { it in landed..landed + 1.0 }, any(), any(), any())
        }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a paused book moves to a newer place another device saved, which a refresh brings, and saves nothing back`() {
        connection.pause()
        idle()
        clearMocks(saveProgress, answers = false)
        // the catalog's refresh kept the server's newer record as the device's
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs + 1))
        idle()
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(PlaybackNotice.MovedToServerProgress(250.0) in notices)
        connection.stopPlayback()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a paused book stays where it is when its own save comes back, dated by the server`() {
        connection.pause()
        idle()
        val saved = slot<Double>()
        coVerify { saveProgress(any(), any(), "lib-1", "book-1", capture(saved), any(), any(), any()) }
        // a book's first record on the server takes the server's own time
        catalog.deviceProgress.value =
            mapOf("book-1" to PlaybackProgress(saved.captured, 300.0, false, lastUpdateMillis = nowMs + 5_000L))
        idle()
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(notices.none { it is PlaybackNotice.MovedToServerProgress })
    }

    @Test
    fun `a playing book stays where it is when a refresh brings another device's newer place`() {
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs + 1))
        idle()
        assertTrue(player.isPlaying)
        assertEquals(0, player.currentMediaItemIndex)
    }

    @Test
    fun `Play after a pause of over a minute waits for the server, and plays from another device's newer place`() {
        pausedLong()
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns
            PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L)
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(PlaybackNotice.MovedToServerProgress(250.0) in notices)
    }

    @Test
    fun `Play after a short pause plays at once, without asking the server`() {
        connection.pause()
        idle()
        idleFor(Duration.ofSeconds(30))
        clearMocks(resolveResume, answers = false)
        connection.play()
        idle()
        assertTrue(player.isPlaying)
        coVerify(exactly = 0) { resolveResume.fromServer(any(), any(), any()) }
    }

    @Test
    fun `Play after a long pause shows the wait for the server, and plays once it's over though the server is silent`() {
        pausedLong()
        val answer = CompletableDeferred<PlaybackProgress?>()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { answer.await() }
        connection.play()
        idle()
        assertTrue(connection.playbackState.value.isBuffering)
        assertFalse(player.playWhenReady)
        pause(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS + 100L)
        assertTrue(player.isPlaying)
        assertFalse(connection.playbackState.value.isBuffering)
        // its answer after the wait counts as a late place: playing, the book jumps ahead to it
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idle()
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(PlaybackNotice.JumpedAheadToServerPlace(250.0) in notices)
    }

    @Test
    fun `a headset's play while Play waits for the server shows the book playing, as it does`() {
        pausedLong()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { CompletableDeferred<PlaybackProgress?>().await() }
        connection.play()
        idle()
        assertEquals(PlaybackStatus.BUFFERING, connection.playbackState.value.status)
        connect().play()
        idleUntil { player.isPlaying }
        idle()
        assertEquals(PlaybackStatus.PLAYING, connection.playbackState.value.status)
    }

    @Test
    fun `with the server out of reach, Play after a long pause doesn't wait for it`() {
        pausedLong()
        every { resolveResume.serverWaitMillis() } returns 0L
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { CompletableDeferred<PlaybackProgress?>().await() }
        connection.play()
        idle()
        assertTrue(player.isPlaying)
    }

    @Test
    fun `a pause while Play waits for the server ends the wait, and the book stays paused where it is`() {
        pausedLong()
        val answer = CompletableDeferred<PlaybackProgress?>()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { answer.await() }
        connection.play()
        idle()
        connection.pause()
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        pause(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS + 100L)
        assertFalse(player.playWhenReady)
        assertEquals(0, player.currentMediaItemIndex)
        assertFalse(connection.playbackState.value.isBuffering)
    }

    @Test
    fun `a seek while Play waits for the server ends the wait, and the book plays from the place picked`() {
        pausedLong()
        val answer = CompletableDeferred<PlaybackProgress?>()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { answer.await() }
        connection.play()
        idle()
        connection.seekToBookSeconds(150.0)
        idle()
        assertTrue(player.isPlaying)
        assertEquals(1, player.currentMediaItemIndex)
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        pause(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS + 100L)
        assertEquals(1, player.currentMediaItemIndex)
    }

    @Test
    fun `a play from outside the app after a long pause asks the server without waiting, and jumps ahead to its place`() {
        pausedLong()
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns
            PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L)
        // the notification's or a headset's play, as it reaches the session's player
        player.play()
        idleUntil { player.currentMediaItemIndex == 2 }
        assertTrue(player.isPlaying)
        assertTrue(PlaybackNotice.JumpedAheadToServerPlace(250.0) in notices)
    }

    @Test
    fun `a skip back from outside the app after a long pause starts from another device's newer place, and saves only that`() {
        pausedLong()
        // another device listened on to 250 s while this one was paused
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns
            PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L)
        // the lock screen's or a headset's skip back, as it reaches the session's player
        sessionPlayer.seekBack()
        idleUntil { player.currentMediaItemIndex == 2 }
        idle()
        assertPlace(track = 2, positionMs = 35_000L)
        // the paused book moved: it says so, as a late place does
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(250.0)), notices)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 235.0..236.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a skip back in the app after a long pause starts from another device's newer place, and saves only that`() {
        pausedLong()
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns
            PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L)
        connection.seekBackward()
        idleUntil { player.currentMediaItemIndex == 2 }
        idle()
        assertPlace(track = 2, positionMs = 35_000L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(250.0)), notices)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 235.0..236.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a skip after a long pause saves where it landed when no other device moved the book on`() {
        pausedLong()
        val landedMs = player.currentPosition - 15_000L
        // the server has nothing newer than the place this phone paused at
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns null
        sessionPlayer.seekBack()
        idle()
        idle()
        assertPlace(track = 0, positionMs = landedMs)
        assertTrue(notices.isEmpty())
        val landed = landedMs / 1_000.0
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in landed..landed + 1.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a place picked after a long pause stays where it was picked, and saves at once`() {
        pausedLong()
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns
            PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L)
        // a chapter from the list, a bookmark
        connection.seekToBookSeconds(150.0)
        idle()
        idle()
        assertPlace(track = 1, positionMs = 50_000L)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 150.0..151.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `Play right after a skip after a long pause waits for the same answer, and plays from the skip made again`() {
        pausedLong()
        clearMocks(resolveResume, answers = false)
        val answer = CompletableDeferred<PlaybackProgress?>()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { answer.await() }
        sessionPlayer.seekBack()
        idle()
        connection.play()
        idle()
        assertTrue(connection.playbackState.value.isBuffering)
        assertFalse(player.playWhenReady)
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 35_000L..36_000L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(250.0)), notices)
        coVerify(exactly = 1) { resolveResume.fromServer(any(), any(), any()) }
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), match { it < 200.0 }, any(), any(), any()) }
    }

    @Test
    fun `a play from outside the app right after such a skip asks nothing more, and the answer moves the book as it plays`() {
        pausedLong()
        clearMocks(resolveResume, answers = false)
        val answer = CompletableDeferred<PlaybackProgress?>()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { answer.await() }
        sessionPlayer.seekBack()
        idle()
        // the lock screen's Play, a moment later
        player.play()
        idle()
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idleUntil { player.currentMediaItemIndex == 2 }
        assertTrue(player.isPlaying)
        // playing, it jumped ahead: it says so, as a late place does
        assertEquals(listOf(PlaybackNotice.JumpedAheadToServerPlace(250.0)), notices)
        coVerify(exactly = 1) { resolveResume.fromServer(any(), any(), any()) }
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), match { it < 200.0 }, any(), any(), any()) }
    }

    @Test
    fun `a skip back while Play waits for the server after a long pause waits for that answer, and plays from the skip made again`() {
        pausedLong()
        val answer = serverAnswersLater()
        connection.play()
        idle()
        connection.seekBackward()
        idle()
        // Play's wait goes on, for the skip's place
        assertTrue(connection.playbackState.value.isBuffering)
        assertFalse(player.playWhenReady)
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 35_000L..36_000L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(250.0)), notices)
        coVerify(exactly = 1) { resolveResume.fromServer(any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 235.0..236.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a skip back from outside the app right after a play from there after a long pause waits for the play's answer`() {
        pausedLong()
        val answer = serverAnswersLater()
        // the lock screen's Play, then its skip back, before the server answered the play
        player.play()
        idle()
        sessionPlayer.seekBack()
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idleUntil { player.currentMediaItemIndex == 2 }
        assertTrue(player.isPlaying)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 35_000L..36_000L)
        assertEquals(listOf(PlaybackNotice.JumpedAheadToServerPlace(250.0)), notices)
        coVerify(exactly = 1) { resolveResume.fromServer(any(), any(), any()) }
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), match { it < 200.0 }, any(), any(), any()) }
    }

    @Test
    fun `when Play's wait runs out before a skip's answer, the book plays from where the skip landed until the answer jumps it ahead`() {
        pausedLong()
        val answer = serverAnswersLater()
        connection.seekBackward()
        idle()
        connection.play()
        pause(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS + 100L)
        assertTrue(player.isPlaying)
        assertEquals(0, player.currentMediaItemIndex)
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idleUntil { player.currentMediaItemIndex == 2 }
        assertTrue(player.isPlaying)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 35_000L..37_000L)
        assertEquals(listOf(PlaybackNotice.JumpedAheadToServerPlace(250.0)), notices)
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), match { it < 200.0 }, any(), any(), any()) }
    }

    @Test
    fun `a skip after a long pause, the book playing, stays ahead of another device's newer place behind it, and offers to go back`() {
        pausedLong()
        val answer = serverAnswersLater()
        player.play()
        idle()
        connection.seekForward()
        idle()
        // another device went back to the book's start since the pause
        answer.complete(PlaybackProgress(5.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idle()
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 46_000L..47_000L)
        assertEquals(listOf(PlaybackNotice.ServerPlaceBehind("book-1", 5.0)), notices)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 46.0..47.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `skips pressed while a skip after a long pause waits for the server add up, made again from another device's newer place`() {
        pausedLong()
        val answer = serverAnswersLater()
        connection.seekForward()
        idle()
        connection.seekForward()
        idle()
        answer.complete(PlaybackProgress(150.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idle()
        idle()
        // 150 s and the two skips, to within the milliseconds each seek rounds off
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 9_990L..10_010L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(150.0)), notices)
        coVerify(exactly = 1) { resolveResume.fromServer(any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 209.99..210.01 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a pause while Play waits for a skip's answer keeps the book paused, and the answer still makes the skip again`() {
        pausedLong()
        val answer = serverAnswersLater()
        connection.play()
        idle()
        connection.seekBackward()
        idle()
        connection.pause()
        idle()
        assertFalse(connection.playbackState.value.isBuffering)
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        pause(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS + 100L)
        assertFalse(player.playWhenReady)
        assertPlace(track = 2, positionMs = 35_000L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(250.0)), notices)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 235.0..236.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a chapter picked while a skip after a long pause waits for the server saves at once, and the answer moves nothing`() {
        pausedLong()
        val answer = serverAnswersLater()
        sessionPlayer.seekBack()
        idle()
        connection.seekToBookSeconds(150.0)
        idle()
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idle()
        assertPlace(track = 1, positionMs = 50_000L)
        assertTrue(notices.isEmpty())
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 150.0..151.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a place picked from outside the app while a skip from there waits for the server saves at once, and the answer moves nothing`() {
        pausedLong()
        val answer = serverAnswersLater()
        sessionPlayer.seekBack()
        idle()
        // a car's seek bar, a moment after its skip back: a seek that isn't the skip's landing
        sessionPlayer.seekTo(1, 50_000L)
        idle()
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idle()
        assertPlace(track = 1, positionMs = 50_000L)
        assertTrue(notices.isEmpty())
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 150.0..151.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a stop while a skip after a long pause waits for the server drops the skip, and the answer moves nothing`() {
        pausedLong()
        val answer = serverAnswersLater()
        sessionPlayer.seekBack()
        idle()
        connection.stopPlayback()
        answer.complete(PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L))
        idle()
        assertEquals(null, connection.playbackState.value.audiobook)
        assertTrue(notices.isEmpty())
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `another book tapped as a skip after a long pause hears from the server never saves the skip's stale place`() {
        pausedLong()
        coEvery { resolveResume.fromServer(any(), any(), "book-1") } returns
            PlaybackProgress(250.0, 300.0, false, lastUpdateMillis = nowMs - 1_000L)
        connection.seekBackward()
        // in the same moment: the answer comes as the other book starts loading
        connection.playAudiobook(oneFileBook)
        idleUntil { connection.playbackState.value.let { it.audiobook == oneFileBook && !it.isPreparing } }
        idle()
        coVerify(exactly = 0) { saveProgress(any(), any(), "lib-1", "book-1", any(), any(), any(), any()) }
    }

    @Test
    fun `with the server out of reach, a skip after a long pause saves where it landed at once, without asking`() {
        pausedLong()
        clearMocks(resolveResume, answers = false)
        every { resolveResume.serverWaitMillis() } returns 0L
        val landedMs = player.currentPosition - 15_000L
        connection.seekBackward()
        idle()
        assertPlace(track = 0, positionMs = landedMs)
        val landed = landedMs / 1_000.0
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in landed..landed + 1.0 }, any(), any(), any()) }
        coVerify(exactly = 0) { resolveResume.fromServer(any(), any(), any()) }
    }

    /** The server answers where the book is only once the test completes the answer. */
    private fun serverAnswersLater(): CompletableDeferred<PlaybackProgress?> {
        clearMocks(resolveResume, answers = false)
        val answer = CompletableDeferred<PlaybackProgress?>()
        coEvery { resolveResume.fromServer(any(), any(), any()) } coAnswers { answer.await() }
        return answer
    }

    /** The book paused a minute and more ago, long enough for another device to have moved it on. */
    private fun pausedLong() {
        connection.pause()
        idle()
        idleFor(Duration.ofSeconds(61))
        clearMocks(saveProgress, answers = false)
    }

    @Test
    fun `two fast next chapter taps in the app move one chapter, and a tap once it settled moves on`() {
        connection.skipToNextChapter()
        connection.skipToNextChapter()
        idle()
        assertPlace(track = 1, positionMs = 0L)
        pause(600)
        connection.skipToNextChapter()
        idle()
        assertPlace(track = 2, positionMs = 0L)
    }

    @Test
    fun `a quick double previous chapter in the app only restarts the chapter`() {
        connection.seekToBookSeconds(150.0)
        idle()
        connection.skipToPreviousChapter()
        connection.skipToPreviousChapter()
        idle()
        assertPlace(track = 1, positionMs = 0L)
    }

    @Test
    fun `two fast next presses on the notification, going by chapters, move one chapter`() {
        sessionPlayer.skip = SessionSkip(skipsChapters = true)
        val notification = connect()
        notification.seekToNext()
        notification.seekToNext()
        idle()
        assertPlace(track = 1, positionMs = 0L)
        // the app saves the jump from outside it once
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 100.0..101.0 }, any(), any(), any()) }
        coVerify(exactly = 1) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        notification.release()
    }

    @Test
    fun `going by chapters, previous on the lock screen in a one-file book restarts the chapter, never the book`() {
        playOneFileBook()
        connection.seekToBookSeconds(450.0)
        idle()
        clearMocks(saveProgress, answers = false)
        sessionPlayer.skip = SessionSkip(skipsChapters = true)
        val lockScreen = connect()
        lockScreen.seekToPrevious()
        idle()
        assertPlace(track = 0, positionMs = 300_000L)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-2", match { it in 300.0..301.0 }, any(), any(), any()) }
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), match { it < 1.0 }, any(), any(), any()) }
        lockScreen.release()
    }

    @Test
    fun `three fast skips forward in the app move three lengths, into the next file`() {
        connection.seekToBookSeconds(70.0)
        idle()
        repeat(3) { connection.seekForward() }
        idle()
        assertPlace(track = 1, positionMs = 60_000L)
    }

    @Test
    fun `three fast skips forward from the notification move three lengths, into the next file`() {
        connection.seekToBookSeconds(70.0)
        idle()
        val notification = connect()
        repeat(3) { notification.seekForward() }
        idle()
        assertPlace(track = 1, positionMs = 60_000L)
        notification.release()
    }

    @Test
    fun `a skip back from a file's start goes back into the file before`() {
        connection.seekToBookSeconds(105.0)
        idle()
        connection.seekBackward()
        idle()
        assertPlace(track = 0, positionMs = 90_000L)
    }

    @Test
    fun `previous two and a half minutes into a chapter restarts it, and ten seconds in too`() {
        playOneFileBook()
        connection.seekToBookSeconds(450.0)
        idle()
        connection.skipToPreviousChapter()
        idle()
        assertPlace(track = 0, positionMs = 300_000L)
        connection.seekToBookSeconds(310.0)
        pause(600)
        connection.skipToPreviousChapter()
        idle()
        assertPlace(track = 0, positionMs = 300_000L)
    }

    @Test
    fun `previous within a chapter's first three seconds goes to the chapter before`() {
        playOneFileBook()
        connection.seekToBookSeconds(601.0)
        idle()
        connection.skipToPreviousChapter()
        idle()
        assertPlace(track = 0, positionMs = 300_000L)
    }

    @Test
    fun `a second previous once the restart settled, still in the chapter's first three seconds, goes back one`() {
        playOneFileBook()
        connection.seekToBookSeconds(450.0)
        idle()
        connection.skipToPreviousChapter()
        pause(600)
        connection.skipToPreviousChapter()
        idle()
        assertPlace(track = 0, positionMs = 0L)
    }

    @Test
    fun `a book picked while another plays is on its way at once, and never shown as playing before it is`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(45), place = null)
        connection.play()
        idleUntil { connection.playbackState.value.isPlaying }
        connection.playAudiobook(oneFileBook)
        assertEquals(PlaybackStatus.PREPARING, connection.playbackState.value.status)
        pause(1_000)
        assertEquals(PlaybackStatus.PREPARING, connection.playbackState.value.status)
        idleUntil { player.isPlaying }
        idle()
        assertEquals(PlaybackStatus.PLAYING, connection.playbackState.value.status)
    }

    @Test
    fun `with the server taking 45 seconds, play starts from the device's place within a second and a half`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(45), place = null)
        connection.playAudiobook(oneFileBook)
        pause(1_400)
        assertTrue(connection.playbackState.value.isPreparing)
        pause(200)
        idleUntil { connection.playbackState.value.let { it.audiobook == oneFileBook && it.isPlaying && !it.isPreparing } }
        assertPlace(track = 0, positionMs = 450_000L)
    }

    @Test
    fun `with the server out of reach, play starts from the device's place at once, and its late place still counts`() {
        every { resolveResume.serverWaitMillis() } returns 0L
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(5), place = serverPlaceAt(600.0, newer = true))
        player.trackDurationUs = 900_000_000L
        val tappedAt = SystemClock.uptimeMillis()
        connection.playAudiobook(oneFileBook)
        idleUntil { connection.playbackState.value.let { it.audiobook == oneFileBook && it.isPlaying && !it.isPreparing } }
        assertTrue(SystemClock.uptimeMillis() - tappedAt < ResolveResumePositionUseCase.SERVER_WAIT_MILLIS)
        assertPlace(track = 0, positionMs = 450_000L)
        idleFor(Duration.ofSeconds(5))
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 600_000L..602_000L)
        assertEquals(listOf(PlaybackNotice.JumpedAheadToServerPlace(600.0)), notices)
    }

    @Test
    fun `a newer place the server gives late, ahead of the book playing, makes it jump there and say so`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(5), place = serverPlaceAt(600.0, newer = true))
        startOneFileBook()
        idleFor(Duration.ofSeconds(5))
        // it plays on from there
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 600_000L..602_000L)
        assertEquals(listOf(PlaybackNotice.JumpedAheadToServerPlace(600.0)), notices)
        assertTrue(player.isPlaying)
    }

    @Test
    fun `a newer place the server gives late, behind the book playing, leaves it playing and offers to go back`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(5), place = serverPlaceAt(300.0, newer = true))
        startOneFileBook()
        idleFor(Duration.ofSeconds(5))
        assertTrue(player.currentPosition in 450_000L..460_000L)
        assertTrue(player.isPlaying)
        assertEquals(listOf(PlaybackNotice.ServerPlaceBehind("book-2", 300.0)), notices)
        // what the snackbar's Go there does
        connection.seekToBookSeconds(300.0, expectedAudiobookId = "book-2")
        idle()
        assertPlace(track = 0, positionMs = 300_000L)
    }

    @Test
    fun `a newer place the server gives late moves a paused book there`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(5), place = serverPlaceAt(300.0, newer = true))
        startOneFileBook()
        connection.pause()
        idleFor(Duration.ofSeconds(5))
        assertPlace(track = 0, positionMs = 300_000L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(300.0)), notices)
    }

    @Test
    fun `an older place the server gives late leaves the book where it is, before the phone's first save and after`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(5), place = serverPlaceAt(600.0, newer = false))
        startOneFileBook()
        idleFor(Duration.ofSeconds(5))
        assertTrue(player.currentPosition in 450_000L..460_000L)
        serverAnswers(after = Duration.ofSeconds(20), place = serverPlaceAt(600.0, newer = false))
        startOneFileBook()
        idleFor(Duration.ofSeconds(20))
        assertTrue(player.currentPosition in 450_000L..480_000L)
        assertTrue(notices.isEmpty())
    }

    @Test
    fun `a newer place the server gives after the phone's first save still makes a book playing jump ahead, and saves it`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(20), place = serverPlaceAt(600.0, newer = true))
        startOneFileBook()
        idleFor(Duration.ofSeconds(20))
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 600_000L..602_000L)
        assertEquals(listOf(PlaybackNotice.JumpedAheadToServerPlace(600.0)), notices)
        // the phone's own save replaced it on the server: it's saved again from here
        coVerify { saveProgress(any(), any(), "lib-1", "book-2", match { it in 600.0..601.0 }, any(), any(), any()) }
    }

    @Test
    fun `a newer place behind, given after the phone's first save, is still offered, and Go there goes back`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(20), place = serverPlaceAt(300.0, newer = true))
        startOneFileBook()
        idleFor(Duration.ofSeconds(20))
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 465_000L..475_000L)
        assertEquals(listOf(PlaybackNotice.ServerPlaceBehind("book-2", 300.0)), notices)
        connection.seekToBookSeconds(300.0, expectedAudiobookId = "book-2")
        idle()
        assertPlace(track = 0, positionMs = 300_000L)
    }

    @Test
    fun `a paused book that a late place moves after the phone's own saves saves where it moved`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(20), place = serverPlaceAt(600.0, newer = true))
        startOneFileBook()
        idleFor(Duration.ofSeconds(16))
        connection.pause()
        idleFor(Duration.ofSeconds(4))
        assertPlace(track = 0, positionMs = 600_000L)
        assertEquals(listOf(PlaybackNotice.MovedToServerProgress(600.0)), notices)
        coVerify { saveProgress(any(), any(), "lib-1", "book-2", match { it in 600.0..600.5 }, any(), any(), any()) }
    }

    @Test
    fun `the phone's own save coming back from the server never moves the book or says anything`() {
        deviceHasOneFileBookAt(450.0)
        val ownSave = recordOwnSaves()
        coEvery { resolveResume.fromServer(any(), any(), "book-2") } coAnswers {
            delay(20_000L)
            ownSave()
        }
        startOneFileBook()
        idleFor(Duration.ofSeconds(20))
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 465_000L..475_000L)
        assertTrue(notices.isEmpty())
    }

    @Test
    fun `the phone's own save coming back with the server's time on it never moves the book either`() {
        deviceHasOneFileBookAt(450.0)
        val ownSave = recordOwnSaves()
        coEvery { resolveResume.fromServer(any(), any(), "book-2") } coAnswers {
            delay(20_000L)
            // a book's first record, or a read before the server wrote the save's lastUpdate
            ownSave()?.let { it.copy(lastUpdateMillis = it.lastUpdateMillis + 250L) }
        }
        startOneFileBook()
        idleFor(Duration.ofSeconds(20))
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in 465_000L..475_000L)
        assertTrue(notices.isEmpty())
    }

    @Test
    fun `a seek, a skip or another book ends the wait for the server's late place`() {
        deviceHasOneFileBookAt(450.0)
        serverAnswers(after = Duration.ofSeconds(5), place = serverPlaceAt(600.0, newer = true))
        startOneFileBook()
        connection.seekToBookSeconds(100.0, expectedAudiobookId = "book-2")
        idleFor(Duration.ofSeconds(5))
        assertTrue(player.currentPosition in 100_000L..110_000L)
        startOneFileBook()
        connection.seekForward()
        idleFor(Duration.ofSeconds(5))
        assertTrue(player.currentPosition in 480_000L..490_000L)
        startOneFileBook()
        connection.playAudiobook(book)
        idleFor(Duration.ofSeconds(5))
        assertEquals(book, connection.playbackState.value.audiobook)
        assertTrue(notices.isEmpty())
    }

    /** What the phone last saved of the one-file book, as it sent it. */
    private fun recordOwnSaves(): () -> PlaybackProgress? {
        var last: PlaybackProgress? = null
        coEvery { saveProgress(any(), any(), any(), "book-2", any(), any(), any(), any(), any(), any()) } answers {
            last = PlaybackProgress(arg(4), arg(5), isFinished = false, lastUpdateMillis = arg(6))
            ProgressSaveResult.SAVED
        }
        return { last }
    }

    @Test
    fun `a book whose stream fails before it played says the server couldn't be reached to play it`() {
        notices.clear()
        player.prepareFails = streamTimedOut()
        deviceHasOneFileBookAt(450.0)
        connection.playAudiobook(oneFileBook)
        idleUntil { notices.isNotEmpty() }
        assertEquals(listOf(PlaybackNotice.CouldNotPlay(PlaybackFailure.SERVER)), notices)
        assertFalse(connection.playbackState.value.isPlaying)
    }

    @Test
    fun `a book whose stream fails once it played says playback stopped`() {
        notices.clear()
        player.fail(streamTimedOut())
        idleUntil { notices.isNotEmpty() }
        assertEquals(listOf(PlaybackNotice.Stopped(PlaybackFailure.SERVER)), notices)
    }

    @Test
    fun `loads that keep failing while the book plays on from what it has say so once, while it plays`() {
        notices.clear()
        streamHealth.onLoadFailed(loadStartedAtMillis = SystemClock.elapsedRealtime())
        idleFor(Duration.ofSeconds(9))
        assertTrue(notices.isEmpty())
        idleFor(Duration.ofSeconds(2))
        assertEquals(listOf(PlaybackNotice.StreamTrouble), notices)
        streamHealth.onLoadFailed(loadStartedAtMillis = SystemClock.elapsedRealtime())
        idleFor(Duration.ofSeconds(15))
        assertEquals(listOf(PlaybackNotice.StreamTrouble), notices)
    }

    private fun streamTimedOut() = PlaybackException("Timed out", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)

    @Test
    fun `loading a book doesn't wait for the last one's place to reach the server`() {
        coEvery { saveProgress(any(), any(), any(), "book-1", any(), any(), any(), any(), any(), any()) } coAnswers {
            awaitCancellation()
        }
        deviceHasOneFileBookAt(450.0)
        connection.playAudiobook(oneFileBook)
        idleUntil { connection.playbackState.value.let { it.audiobook == oneFileBook && it.isPlaying && !it.isPreparing } }
        assertPlace(track = 0, positionMs = 450_000L)
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", any(), any(), any(), any()) }
    }

    private fun deviceHasOneFileBookAt(seconds: Double) {
        coEvery { resolveResume.onDevice(match { it.id == "book-2" }) } returns
            PlaybackProgress(seconds, 900.0, isFinished = false, lastUpdateMillis = DEVICE_PLACE_UPDATED_AT)
    }

    private fun serverAnswers(
        after: Duration,
        place: PlaybackProgress?,
    ) {
        coEvery { resolveResume.fromServer(any(), any(), "book-2") } coAnswers {
            delay(after.toMillis())
            place
        }
    }

    private fun serverPlaceAt(
        seconds: Double,
        newer: Boolean,
    ) = PlaybackProgress(
        seconds,
        900.0,
        isFinished = false,
        lastUpdateMillis = if (newer) DEVICE_PLACE_UPDATED_AT + 1 else DEVICE_PLACE_UPDATED_AT - 1,
    )

    /** Plays the one-file book from the device's place, the server's answer still on its way. */
    private fun startOneFileBook() {
        player.trackDurationUs = 900_000_000L
        connection.playAudiobook(oneFileBook)
        pause(ResolveResumePositionUseCase.SERVER_WAIT_MILLIS + 100)
        idleUntil { connection.playbackState.value.let { it.audiobook == oneFileBook && it.isPlaying && !it.isPreparing } }
        notices.clear()
    }

    private fun playOneFileBook() {
        player.trackDurationUs = 900_000_000L
        connection.playAudiobook(oneFileBook)
        idleUntil { connection.playbackState.value.let { it.audiobook == oneFileBook && !it.isPreparing } }
        // listened long enough for its saves to count
        idleFor(Duration.ofSeconds(16))
    }

    private fun connect(): MediaController {
        val connecting = MediaController.Builder(context, session.token).buildAsync()
        idleUntil { connecting.isDone }
        return connecting.get()
    }

    /** The book plays on after a jump, so its place is checked to within a moment. */
    private fun assertPlace(
        track: Int,
        positionMs: Long,
    ) {
        assertEquals(track, player.currentMediaItemIndex)
        assertTrue("at ${player.currentPosition} ms", player.currentPosition in positionMs..positionMs + 500L)
    }

    /** Lets a few ms pass: the controller trusts the session's position only when it's newer than its own last play or pause. */
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))

    /** Lets less than a second pass on the main thread's clock, as between two taps. */
    private fun pause(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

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

    private fun listening() = runBlocking { listeningStore.getAll() }

    private fun listened() = listening().sumOf { it.listenedMillis }

    private fun connection(): PlaybackConnection {
        coEvery { getValidSession() } coAnswers { sessions.value }
        val prepare = mockk<PreparePlaybackUseCase>()
        coEvery { prepare(any(), any(), any(), "book-1") } returns PlaybackPreparation.Ready(detail)
        coEvery { prepare(any(), any(), any(), "book-2") } answers {
            player.trackDurationUs = 900_000_000L
            PlaybackPreparation.Ready(oneFileDetail)
        }
        coEvery { resolveResume.onDevice(any()) } returns PlaybackProgress(0.0, null, isFinished = false)
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns null
        every { resolveResume.serverWaitMillis() } returns ResolveResumePositionUseCase.SERVER_WAIT_MILLIS
        val observeSession = mockk<ObserveSessionUseCase>()
        every { observeSession() } returns sessions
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
            recordListening =
                RecordListeningUseCase(listeningStore, listeningSync, FakeSessionStore(signedIn), AccountDataLock()),
            controllerConnector =
                object : MediaControllerConnector {
                    override suspend fun connect(onDisconnected: () -> Unit): Player = controller
                },
            connectionScope = scope,
            observeSessionUseCase = observeSession,
            clock = WallClock { nowMs },
            appSettingsStore = settings,
            deleteFinishedChapterDownloads = deleteFinished,
            resolveLocalTracks = resolveLocalTracks,
            observeBookDownloads = observeDownloads,
            observeBookProgress = ObserveBookProgressUseCase(catalog),
            connectivityObserver = connectivity,
            progressReadOrder = ProgressReadOrder(),
            restoreLastBook = RestoreLastBookUseCase(lastBook, FakeSessionStore(signedIn), catalog, catalog),
            lastBookStore = lastBook,
            chapterNavigator = navigator,
            coverArtCache = CoverArtCache { },
            localNetworkAccess = FakeLocalNetworkAccess(),
            streamHealth = streamHealth,
            names = EnglishNames,
        )
    }

    private val book = Audiobook("book-1", "lib-1", "The Book", "Author", "", null, durationInSeconds = 300)

    private companion object {
        /** When the device last had the one-file book where it is. */
        const val DEVICE_PLACE_UPDATED_AT = 900_000L
    }

    /** One 900 s file with three chapters in it, as many audiobooks come. */
    private val oneFileBook = Audiobook("book-2", "lib-1", "One File", "Author", "", null, durationInSeconds = 900)

    private val oneFileDetail =
        AudiobookDetail(
            audiobook = oneFileBook,
            description = null,
            chapters =
                listOf(
                    AudiobookChapter("Part One", 0, 300),
                    AudiobookChapter("Part Two", 300, 600),
                    AudiobookChapter("Part Three", 600, null),
                ),
            tracks = listOf(AudiobookTrack(0, 0L, 900L, "Whole book", "https://example.com/book.m4b", "audio/mp4")),
            refreshedAtMillis = 0L,
        )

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

    /** The service's player: tracks it plays, pauses and seeks in, reporting to the session as any player does. */
    internal class BookPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        /** How long each track it's given is. */
        var trackDurationUs = TRACK_DURATION_US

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
                        .setDurationUs(trackDurationUs)
                        .build()
                },
            )
            setCurrentMediaItemIndex(startIndex.coerceAtLeast(0))
            setContentPositionMs(startPositionMs.takeIf { it != C.TIME_UNSET } ?: 0L)
        }

        /** The error its prepare ends in, as a stream the server never sends; none: it's ready at once. */
        var prepareFails: PlaybackException? = null

        override fun handlePrepare() =
            change {
                val error = prepareFails
                if (error == null) setPlaybackState(Player.STATE_READY) else setPlaybackState(Player.STATE_IDLE).setPlayerError(error)
            }

        /** Stops on [error], as a stream that keeps failing once the book has played does. */
        fun fail(error: PlaybackException) {
            state =
                state
                    .buildUpon()
                    .setPlaybackState(Player.STATE_IDLE)
                    .setPlayerError(error)
                    .build()
            invalidateState()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean) =
            change {
                // from where it is now, so it moves on while it plays
                setContentPositionMs(state.contentPositionMsSupplier.get())
                setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int,
        ) = change {
            if (mediaItemIndex != C.INDEX_UNSET) setCurrentMediaItemIndex(mediaItemIndex)
            setContentPositionMs(positionMs.coerceAtLeast(0L))
        }

        override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters) =
            change {
                // from where it is now, at the new speed
                setContentPositionMs(state.contentPositionMsSupplier.get())
                setPlaybackParameters(playbackParameters)
            }

        fun stopAndPause() {
            state =
                state
                    .buildUpon()
                    .setContentPositionMs(currentPosition)
                    .setPlaybackState(Player.STATE_IDLE)
                    .setPlayWhenReady(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    .build()
            invalidateState()
        }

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
