package org.evoionosp.abstrak.playback

import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.usecase.ObserveBookProgressUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoredBook
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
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
import org.evoionosp.abstrak.domain.testing.FakeConnectivityObserver
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeListeningSessionStore
import org.evoionosp.abstrak.domain.testing.FakeListeningSyncScheduler
import org.evoionosp.abstrak.domain.testing.FakeLocalNetworkAccess
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.time.WallClock
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber

/**
 * The last book coming back after the app's process ended, over a real MediaController and MediaSession: a new
 * PlaybackConnection is a new process, with the book in the store and the device's catalog.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LastBookRestoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = PlaybackConnectionControllerTest.BookPlayer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val logged = CapturingTree()
    private var nowMs = 1_000_000L
    private val signedIn = LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com", signInId = "sign-in-1")
    private val session = MutableStateFlow<LoginSession?>(signedIn)
    private val lastBook = FakeLastBookStore(LastBook(signedIn.accountKey, "lib-1", "book-1", placeAt(120.0)))
    private var placeWrite: CompletableDeferred<Unit>? = null
    private var writingPlace = false
    private var placeToWrite: PlaybackProgress? = null
    private val lastBookStore =
        object : LastBookStore by lastBook {
            override suspend fun recordPlace(
                audiobookId: String,
                place: PlaybackProgress,
            ) {
                writingPlace = true
                placeToWrite = place
                placeWrite?.await()
                lastBook.recordPlace(audiobookId, place)
            }
        }

    /** The session the device has when a process starts. */
    private var stored = signedIn

    /** Covers as the device's image cache has them, by address. */
    private var cachedCovers = emptyMap<String, ByteArray>()
    private var coverAnswer: CompletableDeferred<ByteArray?>? = null
    private var connectionAnswer: CompletableDeferred<Unit>? = null
    private var disconnected: (() -> Unit)? = null
    private val covers =
        object : CoverArtCache {
            override suspend fun clear() = Unit

            override suspend fun cachedCover(coverUrl: String): ByteArray? =
                coverAnswer?.let { withContext(NonCancellable) { it.await() } } ?: cachedCovers[coverUrl]
        }
    private val catalog = FakeAudiobookRepository()
    private var detailsReads = 0
    private var finalDetails: CompletableDeferred<Unit>? = null
    private val restoreCatalog =
        object : AudiobookRepository by catalog {
            override fun observeAudiobookDetail(
                libraryId: String,
                audiobookId: String,
            ): Flow<AudiobookDetail?> =
                flow {
                    detailsReads++
                    // startup reads first, resumption reads again, then checks once more after its waits
                    if (detailsReads == 3) finalDetails?.await()
                    emitAll(catalog.observeAudiobookDetail(libraryId, audiobookId))
                }
        }
    private val connectivity = FakeConnectivityObserver(initiallyConnected = true)
    private val getValidSession = mockk<GetValidSessionUseCase>()
    private val prepare = mockk<PreparePlaybackUseCase>()
    private val resolveResume = mockk<ResolveResumePositionUseCase>()
    private val saveProgress = mockk<SavePlaybackProgressUseCase>()
    private val resolveLocalTracks = mockk<ResolveLocalTracksUseCase>()
    private val notices = mutableListOf<PlaybackNotice>()
    private lateinit var mediaSession: MediaSession
    private lateinit var controller: MediaController
    private lateinit var connection: PlaybackConnection

    @Before
    fun setUp() {
        Timber.plant(logged)
        catalog.setAudiobooks("lib-1", listOf(book))
        catalog.setDetail("lib-1", "book-1", detail)
        coEvery { getValidSession() } returns signedIn
        coEvery { prepare(any(), any(), any(), any()) } returns PlaybackPreparation.Ready(detail)
        coEvery { resolveResume.onDevice(any()) } returns placeAt(0.0)
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns null
        every { resolveResume.serverWaitMillis() } returns ResolveResumePositionUseCase.SERVER_WAIT_MILLIS
        coEvery { saveProgress(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns
            ProgressSaveResult.SAVED
        coEvery { resolveLocalTracks(any(), any()) } returns emptyMap()
        mediaSession =
            MediaSession
                .Builder(context, SessionPlayer(player, ChapterNavigator(PlaybackPositionCalculator())) { connection.cancelResumption() })
                .setId("last-book-test")
                .setCallback(PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null })
                .build()
        controller = connect { disconnected?.invoke() }
    }

    @After
    fun tearDown() {
        scope.cancel()
        controller.release()
        mediaSession.release()
        idle()
        Timber.uproot(logged)
    }

    @Test
    fun `a new process shows the last book paused where it was left, loading nothing and asking nothing of the network`() {
        startProcess()
        val state = connection.playbackState.value
        assertEquals(book, state.audiobook)
        assertTrue(state.isRestored)
        assertEquals(120.0, state.currentBookPositionSeconds, 0.0)
        // its track's place and length, for the seek bar
        assertEquals(20_000L, state.currentPositionMs)
        assertEquals(100_000L, state.durationMs)
        idleFor(Duration.ofSeconds(20))
        // it never plays on its own
        assertTrue(connection.playbackState.value.let { it.isRestored && !it.isPlaying && !it.isPreparing })
        assertEquals(120.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        assertEquals(0, player.mediaItemCount)
        assertFalse(player.playWhenReady)
        coVerify(exactly = 0) { getValidSession() }
        coVerify(exactly = 0) { prepare(any(), any(), any(), any()) }
        coVerify(exactly = 0) { resolveResume.fromServer(any(), any(), any()) }
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        assertTrue(catalog.fetchedProgressBooks.isEmpty() && catalog.refreshedDetails.isEmpty())
        assertTrue("Last book book-1 restored at 120 s" in breadcrumbs())
    }

    @Test
    fun `the startup's wait for the last book ends once it shows, and once it's read when there's none`() {
        startProcess(waitForBook = false)
        var shownWhenDone: Audiobook? = null
        val shown =
            scope.launch {
                connection.awaitLastBook(signedIn.signInKey)
                shownWhenDone = connection.playbackState.value.audiobook
            }
        idleUntil { shown.isCompleted }
        assertEquals(book, shownWhenDone)
        lastBook.lastBook = null
        startProcess(waitForBook = false)
        val none = scope.launch { connection.awaitLastBook(signedIn.signInKey) }
        idleUntil { none.isCompleted }
        assertNull(connection.playbackState.value.audiobook)
    }

    @Test
    fun `play resumes it where it was left, the server having no newer place`() {
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns placeAt(250.0).copy(lastUpdateMillis = UPDATED_AT - 1)
        startProcess()
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 20_000L..21_000L)
        // the place shown is the device's: its own record isn't read again
        coVerify(exactly = 0) { resolveResume.onDevice(any()) }
        coVerify(exactly = 1) { resolveResume.fromServer("https://example.com", "access-1", "book-1") }
        val state = connection.playbackState.value
        assertTrue(state.isPlaying && !state.isRestored)
        // it's the account's last book still, from where it started
        assertEquals(signedIn.accountKey, lastBook.lastBook?.accountKey)
        assertEquals(120.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
    }

    @Test
    fun `a resumed load keeps the place's date before the first save`() {
        startProcess()
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(UPDATED_AT, lastBook.lastBook!!.place.lastUpdateMillis)
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        var restored: RestoredBook? = null
        val read = scope.launch { restored = RestoreLastBookUseCase(lastBook, FakeSessionStore(signedIn), catalog, catalog)() }
        idleUntil { read.isCompleted }
        assertNull(restored)
        coVerify(exactly = 0) { saveProgress(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a load from the server's newer place keeps that record's date`() {
        val date = UPDATED_AT + 1
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns placeAt(250.0).copy(lastUpdateMillis = date)
        startProcess()
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(date, lastBook.lastBook!!.place.lastUpdateMillis)
    }

    @Test
    fun `a headset's resumption keeps the place's date until listening saves it`() {
        startProcess()
        val headset = connect()
        headset.play()
        idleUntil { player.isPlaying }
        assertEquals(UPDATED_AT, lastBook.lastBook!!.place.lastUpdateMillis)
        headset.release()
    }

    @Test
    fun `a place explicitly picked for a load is dated now`() {
        startProcess()
        connection.playAudiobook(book, startPositionSeconds = 250.0)
        idleUntil { player.isPlaying }
        assertEquals(nowMs, lastBook.lastBook!!.place.lastUpdateMillis)
        assertEquals(250.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
    }

    @Test
    fun `play starts it from a newer place the server answers with in time`() {
        coEvery { resolveResume.fromServer(any(), any(), any()) } returns placeAt(250.0).copy(lastUpdateMillis = UPDATED_AT + 1)
        startProcess()
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 50_000L..51_000L)
        assertTrue(notices.isEmpty())
    }

    @Test
    fun `a place picked while it shows is where it starts, with nothing loaded until then`() {
        startProcess()
        connection.seekToBookSeconds(250.0, expectedAudiobookId = "book-1")
        idle()
        assertEquals(250.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        assertEquals(250.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
        assertEquals(0, player.mediaItemCount)
        connection.seekBackward(30_000L)
        idle()
        assertEquals(220.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 20_000L..21_000L)
    }

    @Test
    fun `an immediate headset play keeps a restored seek while its store write waits`() {
        startProcess()
        val write = CompletableDeferred<Unit>()
        placeWrite = write
        val headset = connect()
        connection.seekToBookSeconds(250.0)
        headset.play()
        idleUntil { player.isPlaying }
        assertTrue(writingPlace)
        assertEquals(120.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 50_000L..51_000L)
        write.complete(Unit)
        headset.release()
    }

    @Test
    fun `resumption metadata keeps a restored seek while its store write waits`() {
        startProcess()
        val write = CompletableDeferred<Unit>()
        placeWrite = write
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        connection.seekToBookSeconds(250.0)
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { result.isDone }
        assertTrue(writingPlace)
        assertEquals(120.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
        assertEquals(50_000L, result.get().startPositionMs)
        val item = result.get().mediaItems.single()
        assertEquals("Chapter Three", item.mediaMetadata.artist.toString())
        assertEquals(0, player.mediaItemCount)
        write.complete(Unit)
    }

    @Test
    fun `a restored seek newer than Finished can resume while its store write waits`() {
        startProcess()
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        val write = CompletableDeferred<Unit>()
        placeWrite = write
        val headset = connect()
        connection.seekToBookSeconds(250.0)
        headset.play()
        idle()
        assertTrue(writingPlace)
        assertEquals(120.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
        assertTrue(player.isPlaying)
        assertEquals(2, player.currentMediaItemIndex)
        write.complete(Unit)
        headset.release()
    }

    @Test
    fun `a restored seek during the final details read counts while its store write waits`() {
        startProcess()
        val details = CompletableDeferred<Unit>()
        val write = CompletableDeferred<Unit>()
        finalDetails = details
        placeWrite = write
        val headset = connect()
        headset.play()
        idleUntil { detailsReads == 3 }
        connection.seekToBookSeconds(250.0)
        details.complete(Unit)
        idleUntil { player.isPlaying }
        assertTrue(writingPlace)
        assertEquals(120.0, lastBook.lastBook!!.place.currentTimeSeconds, 0.0)
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 50_000L..51_000L)
        write.complete(Unit)
        headset.release()
    }

    @Test
    fun `a near-end restored seek blocks headset playback while its Finished write waits`() {
        startProcess()
        val write = CompletableDeferred<Unit>()
        placeWrite = write
        val headset = connect()
        connection.seekToBookSeconds(296.0)
        headset.play()
        idle()
        assertTrue(placeToWrite!!.isFinished)
        assertFalse(lastBook.lastBook!!.place.isFinished)
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
        assertEquals(296.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        write.complete(Unit)
        headset.release()
    }

    @Test
    fun `a near-end restored seek blocks headset playback after its Finished write completes`() {
        startProcess()
        connection.seekToBookSeconds(296.0)
        idleUntil { writingPlace }
        assertTrue(lastBook.lastBook!!.place.isFinished)
        val headset = connect()
        headset.play()
        idle()
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
        headset.release()
    }

    @Test
    fun `a near-end restored seek blocks metadata while its Finished write waits over an older progress row`() {
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(120.0).copy(lastUpdateMillis = UPDATED_AT - 1))
        startProcess()
        val write = CompletableDeferred<Unit>()
        placeWrite = write
        connection.seekToBookSeconds(296.0)
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { result.isDone }
        assertTrue(placeToWrite!!.isFinished)
        assertFalse(lastBook.lastBook!!.place.isFinished)
        assertTrue(result.get().mediaItems.isEmpty())
        assertEquals(0, player.mediaItemCount)
        assertEquals(296.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        write.complete(Unit)
    }

    @Test
    fun `a near-end restored seek blocks metadata after its Finished write completes over an older progress row`() {
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(120.0).copy(lastUpdateMillis = UPDATED_AT - 1))
        startProcess()
        connection.seekToBookSeconds(296.0)
        idleUntil { writingPlace }
        assertTrue(lastBook.lastBook!!.place.isFinished)
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { result.isDone }
        assertTrue(result.get().mediaItems.isEmpty())
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
    }

    @Test
    fun `Finished newer than a restored seek still blocks resumption while its store write waits`() {
        startProcess()
        val write = CompletableDeferred<Unit>()
        placeWrite = write
        val headset = connect()
        connection.seekToBookSeconds(250.0)
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = nowMs + 1))
        headset.play()
        idle()
        assertTrue(writingPlace)
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
        assertEquals(250.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        write.complete(Unit)
        headset.release()
    }

    @Test
    fun `a newer place from another device moves it while it's paused, and not once it plays`() {
        startProcess()
        // Continue Listening refreshed from the server
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(250.0, null, false, lastUpdateMillis = UPDATED_AT + 60_000L))
        idle()
        assertEquals(250.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        assertTrue(notices.single() is PlaybackNotice.MovedToServerProgress)
        connection.play()
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(30.0, null, false, lastUpdateMillis = nowMs + 60_000L))
        idle()
        assertEquals(2, player.currentMediaItemIndex)
    }

    @Test
    fun `while it shows, another book's place, an older one and a finished one move it nowhere`() {
        startProcess()
        val newer = PlaybackProgress(200.0, 300.0, false, lastUpdateMillis = UPDATED_AT + 1L)
        catalog.deviceProgress.value = mapOf("book-1" to newer)
        idle()
        assertEquals(200.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        catalog.deviceProgress.value =
            mapOf("book-1" to newer, "book-2" to PlaybackProgress(10.0, 300.0, false, lastUpdateMillis = UPDATED_AT + 9L))
        idle()
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(10.0, 300.0, false, lastUpdateMillis = UPDATED_AT))
        idle()
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(300.0, 300.0, true, lastUpdateMillis = UPDATED_AT + 9L))
        idle()
        assertEquals(200.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
    }

    @Test
    fun `an older place on Continue Listening leaves it where the device had it`() {
        startProcess()
        catalog.deviceProgress.value = mapOf("book-1" to PlaybackProgress(250.0, null, false, lastUpdateMillis = UPDATED_AT - 1L))
        idle()
        assertEquals(120.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
    }

    @Test
    fun `a headset's play with nothing loaded resumes it where it was left, and the app follows it as its book`() {
        startProcess()
        val headset = connect()
        headset.play()
        idleUntil { connection.playbackState.value.let { it.isPlaying && !it.isPreparing } }
        assertEquals(3, player.mediaItemCount)
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 20_000L..21_000L)
        assertEquals(book, connection.playbackState.value.audiobook)
        assertTrue("Resuming playback, asked for by the app" in breadcrumbs())
        // the app saves its progress as for any book it loaded: once it has played 15 s, and on a pause from outside
        idleFor(Duration.ofSeconds(16))
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 134.0..136.0 }, any(), any(), any()) }
        clearMocks(saveProgress, answers = false)
        player.pause()
        idle()
        coVerify(exactly = 1) { saveProgress(any(), any(), "lib-1", "book-1", match { it in 135.0..137.0 }, any(), any(), any()) }
        headset.release()
    }

    @Test
    fun `a resumption waiting for local tracks cannot install after signing out`() {
        resumptionEndsBeforeTracks { session.value = null }
        assertNull(connection.playbackState.value.audiobook)
    }

    @Test
    fun `a resumption waiting for local tracks cannot install under a new sign-in to the same account`() {
        resumptionEndsBeforeTracks { session.value = signedIn.copy(signInId = "sign-in-2") }
    }

    @Test
    fun `a resumption waiting for local tracks cannot install after the app stops`() {
        resumptionEndsBeforeTracks { connection.stopPlayback() }
        assertNull(connection.playbackState.value.audiobook)
        assertNull(lastBook.lastBook)
    }

    @Test
    fun `a resumption waiting for local tracks cannot install after a car stops the empty player`() {
        resumptionEndsBeforeTracks { controller.stop() }
        assertEquals("book-1", lastBook.lastBook?.audiobookId)
    }

    @Test
    fun `a stuck resumption cannot install after its budget even if local tracks answer late`() {
        resumptionEndsBeforeTracks { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4)) }
    }

    @Test
    fun `a resumption waiting for its controller cannot install after stopping`() {
        val connected = CompletableDeferred<Unit>()
        connectionAnswer = connected
        startProcess()
        val headset = connect()
        headset.play()
        idle()
        connection.stopWithoutSaving()
        connected.complete(Unit)
        idle()
        assertEquals(0, player.mediaItemCount)
        assertNull(connection.playbackState.value.audiobook)
        headset.release()
    }

    @Test
    fun `resumption metadata waiting for a cover is dropped after the sign-in changes`() {
        startProcess()
        val cover = CompletableDeferred<ByteArray?>()
        coverAnswer = cover
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idle()
        assertFalse(result.isDone)
        session.value = signedIn.copy(signInId = "sign-in-2")
        idle()
        cover.complete(byteArrayOf(1))
        idleUntil { result.isDone }
        assertTrue(result.get().mediaItems.isEmpty())
        assertEquals(0, player.mediaItemCount)
    }

    @Test
    fun `a resumption is cancelled when the controller disconnects while resolving tracks`() {
        resumptionEndsBeforeTracks { mediaSession.release() }
        assertTrue(connection.playbackState.value.isRestored)
        assertEquals("book-1", lastBook.lastBook?.audiobookId)
    }

    @Test
    fun `a Finished record arriving while resumption resolves tracks prevents playback`() {
        resumptionEndsBeforeTracks {
            catalog.deviceProgress.value =
                mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        }
        assertTrue(connection.playbackState.value.isRestored)
    }

    @Test
    fun `a newer place arriving while resumption resolves tracks is where playback starts`() {
        startProcess()
        val tracks = CompletableDeferred<Map<Int, String>>()
        var asked = false
        coEvery { resolveLocalTracks(any(), any()) } coAnswers {
            asked = true
            tracks.await()
        }
        val headset = connect()
        headset.play()
        idleUntil { asked }
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(250.0).copy(lastUpdateMillis = UPDATED_AT + 1))
        idle()
        tracks.complete(emptyMap())
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 50_000L..51_000L)
        headset.release()
    }

    @Test
    fun `resumption metadata rechecks Finished after its cover arrives`() {
        startProcess()
        val cover = CompletableDeferred<ByteArray?>()
        coverAnswer = cover
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idle()
        assertFalse(result.isDone)
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        cover.complete(byteArrayOf(1))
        idleUntil { result.isDone }
        assertTrue(result.get().mediaItems.isEmpty())
        assertTrue(connection.playbackState.value.isRestored)
    }

    @Test
    fun `a Finished record arriving during the final details read prevents headset playback`() {
        startProcess()
        assertEquals(1, detailsReads)
        val details = CompletableDeferred<Unit>()
        finalDetails = details
        val headset = connect()
        headset.play()
        idleUntil { detailsReads == 3 }
        assertEquals(0, player.mediaItemCount)
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        details.complete(Unit)
        idle()
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
        assertFalse(connection.playbackState.value.isPlaying)
        headset.release()
    }

    @Test
    fun `a Finished record arriving during the final details read prevents resumption metadata`() {
        startProcess()
        assertEquals(1, detailsReads)
        val details = CompletableDeferred<Unit>()
        finalDetails = details
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { detailsReads == 3 }
        assertFalse(result.isDone)
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        details.complete(Unit)
        idleUntil { result.isDone }
        assertTrue(result.get().mediaItems.isEmpty())
        assertTrue(connection.playbackState.value.isRestored)
        assertEquals(120.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        assertEquals(0, player.mediaItemCount)
    }

    private fun resumptionEndsBeforeTracks(end: () -> Unit) {
        startProcess()
        val tracks = CompletableDeferred<Map<Int, String>>()
        var asked = false
        coEvery { resolveLocalTracks(any(), any()) } coAnswers {
            asked = true
            withContext(NonCancellable) { tracks.await() }
        }
        val headset = connect()
        headset.play()
        idleUntil { asked }
        end()
        idle()
        tracks.complete(emptyMap())
        idle()
        assertEquals(0, player.mediaItemCount)
        assertFalse(connection.playbackState.value.isPreparing)
        headset.release()
    }

    @Test
    fun `the system's resumption controls reject a newer Finished record without moving the displayed book`() {
        startProcess()
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        idle()
        val before = connection.playbackState.value
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { result.isDone }
        assertTrue(result.get().mediaItems.isEmpty())
        assertEquals(before, connection.playbackState.value)
        assertEquals(0, player.mediaItemCount)
    }

    @Test
    fun `a headset cannot resume a cached book finished on another device`() {
        startProcess()
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        idle()
        val headset = connect()
        headset.play()
        idle()
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
        assertEquals(120.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
        headset.release()
    }

    @Test
    fun `a headset can resume a place picked after an older Finished record`() {
        startProcess()
        catalog.deviceProgress.value = mapOf("book-1" to placeAt(300.0, isFinished = true).copy(lastUpdateMillis = UPDATED_AT + 1))
        idle()
        connection.seekToBookSeconds(250.0)
        idle()
        val headset = connect()
        headset.play()
        idleUntil { player.isPlaying }
        assertEquals(2, player.currentMediaItemIndex)
        assertTrue(player.currentPosition in 50_000L..51_000L)
        headset.release()
    }

    @Test
    fun `the system's resumption controls get what the last book is, from the device, with nothing loaded`() {
        startProcess()
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { result.isDone }
        val item = result.get().mediaItems.single()
        assertEquals("The Book", item.mediaMetadata.title.toString())
        assertEquals("Chapter Two", item.mediaMetadata.artist.toString())
        // no cover: the device has no copy, and the server's address is no use to the system
        assertNull(item.mediaMetadata.artworkData)
        assertNull(item.mediaMetadata.artworkUri)
        assertEquals(20_000L, result.get().startPositionMs)
        assertEquals(0, player.mediaItemCount)
        assertTrue(connection.playbackState.value.isRestored)
        coVerify(exactly = 0) { getValidSession() }
        coVerify(exactly = 0) { prepare(any(), any(), any(), any()) }
    }

    @Test
    fun `the resumption controls get the cover from the device's own copy, never the server's address`() {
        val cover = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)
        cachedCovers = mapOf(book.coverUrl to cover)
        startProcess()
        val info = mediaSession.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { connection.resumeLastBook(it) }) { null }
                .onPlaybackResumption(mediaSession, info, false)
        idleUntil { result.isDone }
        val metadata =
            result
                .get()
                .mediaItems
                .single()
                .mediaMetadata
        assertArrayEquals(cover, metadata.artworkData)
        assertEquals(MediaMetadata.PICTURE_TYPE_FRONT_COVER, metadata.artworkDataType)
        assertNull(metadata.artworkUri)
        coVerify(exactly = 0) { getValidSession() }
    }

    @Test
    fun `offline it still shows, and plays from a downloaded track`() {
        connectivity.setConnected(false)
        coEvery { resolveLocalTracks("book-1", any()) } returns mapOf(1 to "/data/downloads/book-1/1.mp3")
        startProcess()
        assertTrue(connection.playbackState.value.isRestored)
        connection.play()
        idleUntil { player.isPlaying }
        assertTrue(
            player.currentMediaItem!!
                .localConfiguration!!
                .uri
                .toString()
                .startsWith("file:"),
        )
    }

    @Test
    fun `offline with its track not downloaded, play says so and it stays shown`() {
        connectivity.setConnected(false)
        startProcess()
        connection.play()
        idleUntil { notices.isNotEmpty() }
        assertEquals(PlaybackNotice.CouldNotPlay(PlaybackFailure.OFFLINE), notices.single())
        val state = connection.playbackState.value
        assertTrue(state.isRestored)
        assertEquals(book, state.audiobook)
        assertEquals(120.0, state.currentBookPositionSeconds, 0.0)
        assertEquals(0, player.mediaItemCount)
    }

    @Test
    fun `a book gone from the catalog while it shows is hidden and forgotten`() {
        startProcess()
        catalog.setAudiobooks("lib-1", emptyList())
        idle()
        assertNull(connection.playbackState.value.audiobook)
        assertNull(lastBook.lastBook)
    }

    @Test
    fun `a book the server no longer has, found when it's played, is hidden and forgotten`() {
        catalog.setDetail("lib-1", "book-1", null)
        coEvery { prepare(any(), any(), any(), any()) } returns PlaybackPreparation.Failed(CatalogError.NOT_FOUND)
        startProcess()
        connection.play()
        idleUntil { notices.isNotEmpty() }
        idle()
        assertEquals(PlaybackNotice.CouldNotPlay(PlaybackFailure.NOT_FOUND), notices.single())
        assertNull(connection.playbackState.value.audiobook)
        assertNull(lastBook.lastBook)
    }

    @Test
    fun `dismissed, it doesn't come back`() {
        startProcess()
        connection.stopPlayback()
        idle()
        assertNull(connection.playbackState.value.audiobook)
        assertNull(lastBook.lastBook)
    }

    @Test
    fun `signing out hides it`() {
        startProcess()
        session.value = null
        idle()
        assertNull(connection.playbackState.value.audiobook)
    }

    @Test
    fun `the same account signed in again, after its session expired, keeps its last book`() {
        stored = signedIn.copy(accessToken = "access-2", refreshToken = "refresh-2", signInId = "sign-in-2")
        session.value = stored
        startProcess()
        assertEquals(book, connection.playbackState.value.audiobook)
        assertEquals(120.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
    }

    @Test
    fun `another account's last book never shows`() {
        lastBook.lastBook = LastBook(signedIn.copy(userId = "user-0").accountKey, "lib-1", "book-1", placeAt(120.0))
        startProcess(waitForBook = false)
        idleFor(Duration.ofSeconds(1))
        assertNull(connection.playbackState.value.audiobook)
        assertNull(lastBook.lastBook)
    }

    @Test
    fun `a finished book doesn't show, and one reset to its start shows at 0 00`() {
        lastBook.lastBook = LastBook(signedIn.accountKey, "lib-1", "book-1", placeAt(300.0, isFinished = true))
        startProcess(waitForBook = false)
        idleFor(Duration.ofSeconds(1))
        assertNull(connection.playbackState.value.audiobook)
        lastBook.lastBook = LastBook(signedIn.accountKey, "lib-1", "book-1", placeAt(0.0))
        startProcess()
        assertEquals(0.0, connection.playbackState.value.currentBookPositionSeconds, 0.0)
    }

    private fun startProcess(waitForBook: Boolean = true) {
        connection = connection()
        scope.launch { connection.notices.collect { notices += it } }
        if (waitForBook) idleUntil { connection.playbackState.value.audiobook != null }
    }

    private fun connect(onDisconnected: () -> Unit = {}): MediaController {
        val connecting =
            MediaController
                .Builder(context, mediaSession.token)
                .setListener(
                    object : MediaController.Listener {
                        override fun onDisconnected(controller: MediaController) = onDisconnected()
                    },
                ).buildAsync()
        idleUntil { connecting.isDone }
        return connecting.get()
    }

    private fun breadcrumbs() = logged.entries.filter { it.priority == Log.INFO }.map { it.message }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))

    private fun idleFor(time: Duration) {
        repeat(time.seconds.toInt()) {
            nowMs += 1_000L
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        }
    }

    private fun idleUntil(condition: () -> Boolean) {
        repeat(300) {
            if (condition()) return
            idle()
        }
        check(condition()) { "still waiting" }
    }

    private fun placeAt(
        seconds: Double,
        isFinished: Boolean = false,
    ) = PlaybackProgress(seconds, 300.0, isFinished, lastUpdateMillis = UPDATED_AT)

    private fun connection(): PlaybackConnection {
        val observeSession = mockk<ObserveSessionUseCase>()
        every { observeSession() } returns session
        val settings = mockk<AppSettingsStore>()
        every { settings.settings } returns MutableStateFlow(AppSettings())
        val deleteFinished = mockk<DeleteFinishedChapterDownloadsUseCase>()
        coEvery { deleteFinished(any(), any(), any()) } returns DeleteFinishedChapterDownloadsResult.Deleted(0)
        val observeDownloads = mockk<ObserveBookDownloadsUseCase>()
        every { observeDownloads(any()) } returns emptyFlow()
        return PlaybackConnection(
            getValidSessionUseCase = getValidSession,
            calculator = PlaybackPositionCalculator(),
            preparePlayback = prepare,
            resolveResumePosition = resolveResume,
            savePlaybackProgress = saveProgress,
            recordListening =
                RecordListeningUseCase(
                    FakeListeningSessionStore(),
                    FakeListeningSyncScheduler(),
                    FakeSessionStore(null),
                    AccountDataLock(),
                ),
            controllerConnector =
                object : MediaControllerConnector {
                    override suspend fun connect(onDisconnected: () -> Unit): Player {
                        disconnected = onDisconnected
                        connectionAnswer?.let { withContext(NonCancellable) { it.await() } }
                        return controller
                    }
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
            restoreLastBook = RestoreLastBookUseCase(lastBook, FakeSessionStore(stored), restoreCatalog, catalog),
            lastBookStore = lastBookStore,
            chapterNavigator = ChapterNavigator(PlaybackPositionCalculator()),
            coverArtCache = covers,
            localNetworkAccess = FakeLocalNetworkAccess(),
            streamHealth = StreamHealth(scope),
            names = EnglishNames,
        )
    }

    private val book = Audiobook("book-1", "lib-1", "The Book", "Author", "https://example.com/cover.jpg", null, 300)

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

    private companion object {
        const val UPDATED_AT = 900_000L
    }
}
