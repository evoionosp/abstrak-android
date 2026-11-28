package org.evoionosp.abstrak.playback
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import app.cash.turbine.test
import io.mockk.Runs
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressReadOrder
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressSyncPolicy
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgress
import org.evoionosp.abstrak.domain.audiobook.sync.PulledProgressEvents
import org.evoionosp.abstrak.domain.audiobook.usecase.PlaybackPreparation
import org.evoionosp.abstrak.domain.audiobook.usecase.PreparePlaybackUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.ProgressSaveResult
import org.evoionosp.abstrak.domain.audiobook.usecase.ResolveResumePositionUseCase
import org.evoionosp.abstrak.domain.audiobook.usecase.SavePlaybackProgressUseCase
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsResult
import org.evoionosp.abstrak.domain.download.usecase.DeleteFinishedChapterDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.usecase.GetValidSessionUseCase
import org.evoionosp.abstrak.domain.session.usecase.ObserveSessionUseCase
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PlaybackConnectionTest {
    @Test
    fun `publishes the initial controller state on connect`() =
        runTest {
            val graph = graph()
            runCurrent()
            graph.connection.playbackState.test {
                val state = awaitItem()
                assertFalse(state.isPlaying)
                assertEquals(300_000L, state.durationMs)
                assertEquals(0L, state.currentPositionMs)
                assertEquals(1.0f, state.playbackSpeed)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `play delegates to the controller`() =
        runTest {
            val graph = graph()
            graph.connection.play()
            verify { graph.controller.play() }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `pause delegates and saves progress once the book has played long enough`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            graph.connection.pause()
            runCurrent()
            verify { graph.controller.pause() }
            coVerify { graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 0.0, 300.0, any(), any()) }
        }

    @Test
    fun `a pause before the book has played fifteen seconds saves nothing`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            every { graph.controller.isPlaying } returns true
            advanceTimeBy(14_000)
            runCurrent()
            every { graph.controller.isPlaying } returns false
            graph.connection.pause()
            runCurrent()
            verify { graph.controller.pause() }
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `playAudiobook does nothing without a session`() =
        runTest {
            val graph = graph()
            coEvery { graph.getValidSession() } returns null
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
            assertNull(graph.connection.playbackState.value.audiobook)
            assertFalse(graph.connection.playbackState.value.isPreparing)
        }

    @Test
    fun `playAudiobook does nothing when no playable detail exists`() =
        runTest {
            val graph = graph()
            coEvery { graph.prepare(any(), any(), any(), any()) } returns PlaybackPreparation.NoAudio
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
        }

    @Test
    fun `playAudiobook loads tracks and resumes where the book was left`() =
        runTest {
            val graph = graph()
            coEvery { graph.resolveResume(any(), any(), any()) } returns 120.0
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            val items = slot<List<MediaItem>>()
            val index = slot<Int>()
            val offset = slot<Long>()
            verify { graph.controller.setMediaItems(capture(items), capture(index), capture(offset)) }
            assertEquals(listOf("0", "1", "2"), items.captured.map { it.mediaId })
            assertEquals(1, index.captured)
            assertEquals(20_000L, offset.captured)
            verify { graph.controller.prepare() }
            verify { graph.controller.play() }
            assertEquals(
                "The Book",
                items.captured[1]
                    .mediaMetadata.title
                    ?.toString(),
            )
            assertEquals(
                "Chapter Two",
                items.captured[1]
                    .mediaMetadata.artist
                    ?.toString(),
            )
        }

    @Test
    fun `explicit start position wins over saved progress`() =
        runTest {
            val graph = graph()
            coEvery { graph.resolveResume(any(), any(), any()) } returns 120.0
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 250.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            verify { graph.controller.setMediaItems(any(), 2, 50_000L) }
        }

    @Test
    fun `asks where to resume the book handed over`() =
        runTest {
            val graph = graph()
            val book = testAudiobook().copy(progressSeconds = 42.0)
            graph.connection.playAudiobook(book)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            coVerify { graph.resolveResume("https://example.com", "access-1", book) }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `stopping without saving clears the book and saves nothing`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            graph.connection.stopWithoutSaving()
            runCurrent()
            verify { graph.controller.stop() }
            assertNull(graph.connection.playbackState.value.audiobook)
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `the player's position in the whole book is read on demand, and there is none without a book`() =
        runTest {
            val graph = graph()
            runCurrent()
            assertNull(graph.connection.currentBookPositionSeconds())
            loadBook(graph)
            every { graph.controller.currentMediaItemIndex } returns 2
            every { graph.controller.currentPosition } returns 50_000L
            assertEquals(250.0, graph.connection.currentBookPositionSeconds()!!, 0.001)
        }

    @Test
    fun `newer server progress further along moves a paused book there`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            every { graph.controller.currentMediaItemIndex } returns 0
            every { graph.controller.currentPosition } returns 10_000L
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            verify { graph.controller.seekTo(2, 50_000L) }
            assertEquals(250.0, graph.connection.playbackState.value.currentBookPositionSeconds, 0.001)
        }

    @Test
    fun `newer server progress behind a paused book moves it back`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            every { graph.controller.currentMediaItemIndex } returns 2
            every { graph.controller.currentPosition } returns 50_000L
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(120.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            verify { graph.controller.seekTo(1, 20_000L) }
            assertEquals(120.0, graph.connection.playbackState.value.currentBookPositionSeconds, 0.001)
        }

    @Test
    fun `moving to pulled progress tells the listener where`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            val notices = collectNotices(graph)
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            assertEquals(listOf(PlaybackNotice.MovedToServerProgress(250.0)), notices)
        }

    @Test
    fun `moving a paused book to pulled progress saves nothing back, and neither do pausing or stopping there`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            listenPastSaveWait(graph)
            reportOwnSeeks(graph)
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            verify { graph.controller.seekTo(2, 50_000L) }
            // the server already has that place, dated when it was listened to: an echo would date it now
            graph.connection.pause()
            graph.connection.stopPlayback()
            runCurrent()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `after a move to pulled progress, listening on saves again`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            listenPastSaveWait(graph)
            reportOwnSeeks(graph)
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            listenPastSaveWait(graph, clearSaves = false)
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), "lib-1", "book-1", 250.0, 300.0, any(), any()) }
        }

    @Test
    fun `a seek after a move to pulled progress saves the new place`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            listenPastSaveWait(graph)
            reportOwnSeeks(graph)
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            graph.connection.seekBackward()
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), "lib-1", "book-1", 235.0, 300.0, any(), any()) }
        }

    @Test
    fun `server progress no newer than the loaded book's leaves it where it is`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `server progress older than listening here leaves the book where it is`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            val serverUpdatedAt = clock.timeMs + 5_000L
            every { graph.controller.isPlaying } returns true
            clock.timeMs += 10_000L
            advanceTimeBy(1_000L)
            runCurrent()
            every { graph.controller.isPlaying } returns false
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = serverUpdatedAt)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `server progress older than a seek here leaves the book where it is`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            val serverUpdatedAt = clock.timeMs + 5_000L
            clock.timeMs += 10_000L
            graph.connection.seekBackward()
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = serverUpdatedAt)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `an echo of a save made here leaves the book where it is`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            listenPastSaveWait(graph)
            clock.timeMs += 60_000L
            graph.connection.pause()
            runCurrent()
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `a playing book stays where it is`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            every { graph.controller.isPlaying } returns true
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `newer server progress where the book already is moves nothing and says nothing`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            val notices = collectNotices(graph)
            every { graph.controller.currentMediaItemIndex } returns 2
            every { graph.controller.currentPosition } returns 50_000L
            graph.pulledProgress.publish(PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
            assertTrue(notices.isEmpty())
        }

    @Test
    fun `the same pulled progress moves the book once`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            val pulled = PulledProgress("book-1", progressAt(250.0, updatedAt = clock.timeMs + 1))
            graph.pulledProgress.publish(pulled)
            runCurrent()
            graph.pulledProgress.publish(pulled)
            runCurrent()
            verify(exactly = 1) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `server progress pulled for another book leaves the player alone`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            graph.pulledProgress.publish(PulledProgress("book-2", progressAt(250.0, updatedAt = clock.timeMs + 1)))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `a book finished on another device keeps playing where it is`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            val finished =
                PlaybackProgress(299.0, durationSeconds = 300.0, isFinished = true, lastUpdateMillis = clock.timeMs + 1)
            graph.pulledProgress.publish(PulledProgress("book-1", finished))
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
        }

    @Test
    fun `a save carries the time its position was read`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            listenPastSaveWait(graph)
            clock.timeMs = 2_000_000L
            graph.connection.pause()
            runCurrent()
            coVerify { graph.saveProgress(any(), any(), "lib-1", "book-1", any(), any(), 2_000_000L, any()) }
        }

    @Test
    fun `saves are numbered in the order their places were read, whatever the clock says`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            loadBook(graph)
            listenPastSaveWait(graph)
            graph.connection.pause()
            runCurrent()
            // the clock is set back before the next save
            clock.timeMs -= 600_000L
            graph.connection.stopPlayback()
            runCurrent()
            val orders = mutableListOf<Long>()
            coVerify(exactly = 2) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), capture(orders)) }
            assertTrue(orders[0] < orders[1])
        }

    @Test
    fun `a book that can't start says why`() =
        runTest {
            val failures =
                mapOf(
                    PlaybackPreparation.Failed(CatalogError.CONNECTIVITY_UNAVAILABLE) to PlaybackFailure.OFFLINE,
                    PlaybackPreparation.Failed(CatalogError.NETWORK) to PlaybackFailure.SERVER,
                    PlaybackPreparation.Failed(CatalogError.UNKNOWN) to PlaybackFailure.SERVER,
                    PlaybackPreparation.Failed(CatalogError.NOT_FOUND) to PlaybackFailure.NOT_FOUND,
                    PlaybackPreparation.NoAudio to PlaybackFailure.NO_AUDIO,
                )
            for ((preparation, failure) in failures) {
                val graph = graph()
                coEvery { graph.prepare(any(), any(), any(), any()) } returns preparation
                val notices = collectNotices(graph)
                graph.connection.playAudiobook(testAudiobook())
                runCurrent()
                assertEquals(listOf(PlaybackNotice.CouldNotPlay(failure)), notices)
            }
        }

    @Test
    fun `offline, a book starting at a track not on the device can't play`() =
        runTest {
            val graph = graph()
            every { graph.connectivity.isConnected() } returns false
            coEvery { graph.resolveResume(any(), any(), any()) } returns 120.0
            coEvery { graph.resolveLocalTracks(any(), any()) } returns mapOf(0 to "/files/downloads/book-1/0.mp3")
            val notices = collectNotices(graph)
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            assertEquals(listOf(PlaybackNotice.CouldNotPlay(PlaybackFailure.OFFLINE)), notices)
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
            assertNull(graph.connection.playbackState.value.audiobook)
        }

    @Test
    fun `offline, a book starting at a track on the device plays`() =
        runTest {
            val graph = graph()
            every { graph.connectivity.isConnected() } returns false
            coEvery { graph.resolveResume(any(), any(), any()) } returns 120.0
            coEvery { graph.resolveLocalTracks(any(), any()) } returns mapOf(1 to "/files/downloads/book-1/1.mp3")
            val notices = collectNotices(graph)
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            runCurrent()
            assertTrue(notices.isEmpty())
            verify { graph.controller.setMediaItems(any(), 1, 20_000L) }
        }

    @Test
    fun `signed out, a book that can't start says nothing`() =
        runTest {
            val graph = graph()
            coEvery { graph.getValidSession() } returns null
            val notices = collectNotices(graph)
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            assertTrue(notices.isEmpty())
        }

    @Test
    fun `playback stopped by an error says why`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            val listener = graph.connection.PlayerListener()
            val notices = collectNotices(graph)
            every { graph.connectivity.isConnected() } returns false
            listener.onPlayerError(playbackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
            every { graph.connectivity.isConnected() } returns true
            listener.onPlayerError(playbackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
            listener.onPlayerError(playbackError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
            listener.onPlayerError(playbackError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
            listener.onPlayerError(playbackError(PlaybackException.ERROR_CODE_DECODING_FAILED))
            runCurrent()
            assertEquals(
                listOf(
                    PlaybackFailure.OFFLINE,
                    PlaybackFailure.SERVER,
                    PlaybackFailure.SERVER,
                    PlaybackFailure.UNKNOWN,
                    PlaybackFailure.UNKNOWN,
                ).map { PlaybackNotice.Stopped(it) },
                notices,
            )
        }

    @Test
    fun `play after an error prepares the player again`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            every { graph.controller.playbackState } returns Player.STATE_IDLE
            graph.connection.play()
            runCurrent()
            verifyOrder {
                graph.controller.prepare()
                graph.controller.play()
            }
            // nothing downloaded since: the stream stays
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
        }

    @Test
    fun `play after an error plays the track it was on from the device once that's downloaded`() =
        runTest {
            mockkStatic(Uri::class)
            try {
                val parsed = mutableListOf<String>()
                every { Uri.parse(capture(parsed)) } returns mockk(relaxed = true)
                val graph = graph()
                loadBook(graph)
                parsed.clear()
                // the track playing finished downloading while it streamed, then the stream failed
                coEvery { graph.resolveLocalTracks("book-1", any()) } returns mapOf(1 to "/d/1.mp3")
                every { graph.controller.currentMediaItemIndex } returns 1
                every { graph.controller.currentPosition } returns 42_000L
                every { graph.controller.playbackState } returns Player.STATE_IDLE
                graph.connection.play()
                runCurrent()
                verifyOrder {
                    graph.controller.setMediaItems(any(), 1, 42_000L)
                    graph.controller.prepare()
                    graph.controller.play()
                }
                assertTrue(parsed.any { it.endsWith("/d/1.mp3") })
            } finally {
                unmockkAll()
            }
        }

    @Test
    fun `play on a ready player only plays`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            graph.connection.play()
            verify(exactly = 0) { graph.controller.prepare() }
            verify { graph.controller.play() }
        }

    @Test
    fun `a book saves nothing until it has played fifteen seconds`() =
        runTest {
            val graph = graph()
            coEvery { graph.resolveResume(any(), any(), any()) } returns 120.0
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 20_000L
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            runCurrent()
            every { graph.controller.isPlaying } returns true
            advanceTimeBy(14_000)
            runCurrent()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
            advanceTimeBy(1_000)
            runCurrent()
            coVerify(exactly = 1) {
                graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 120.0, 300.0, any(), any())
            }
        }

    @Test
    fun `each book waits fifteen seconds of its own before saving`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            every { graph.controller.isPlaying } returns true
            advanceTimeBy(10_000)
            runCurrent()
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            graph.connection.playbackState.first { it.audiobook?.id == "book-2" && !it.isPreparing }
            advanceTimeBy(10_000)
            runCurrent()
            graph.connection.pause()
            runCurrent()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `switching away saves the book played long enough`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), "lib-1", "book-1", any(), any(), any(), any()) }
        }

    @Test
    fun `playing to the end saves however briefly the book played`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            val listener = graph.connection.PlayerListener()
            val stateChanged = mockk<Player.Events>()
            every { stateChanged.containsAny(*anyIntVararg()) } returns true
            every { graph.controller.playbackState } returns Player.STATE_ENDED
            every { graph.controller.currentMediaItemIndex } returns 2
            every { graph.controller.currentPosition } returns 100_000L
            listener.onEvents(graph.controller, stateChanged)
            runCurrent()
            coVerify { graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 300.0, 300.0, any(), any()) }
        }

    @Test
    fun `stopping saves the position it stopped at`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 30_000L
            graph.connection.stopPlayback()
            runCurrent()
            coVerify { graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 130.0, 300.0, any(), any()) }
        }

    @Test
    fun `a requested book shows at once, preparing, until the player has it`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook().copy(progressSeconds = 42.0))
            val requested = graph.connection.playbackState.value
            assertEquals("book-1", requested.audiobook?.id)
            assertTrue(requested.isPreparing)
            assertEquals(42.0, requested.currentBookPositionSeconds, 0.001)
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
            runCurrent()
            assertFalse(graph.connection.playbackState.value.isPreparing)
            verify { graph.controller.setMediaItems(any(), any(), any()) }
        }

    @Test
    fun `switching books pauses the book playing before the next one loads`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            coEvery { graph.prepare(any(), any(), any(), "book-2") } coAnswers { awaitCancellation() }
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            verify { graph.controller.pause() }
            val state = graph.connection.playbackState.value
            assertEquals("book-2", state.audiobook?.id)
            assertTrue(state.isPreparing)
        }

    @Test
    fun `a book that can't play falls back to the book the player holds`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            coEvery { graph.prepare(any(), any(), any(), "book-2") } returns PlaybackPreparation.NoAudio
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            val state = graph.connection.playbackState.value
            assertEquals("book-1", state.audiobook?.id)
            assertFalse(state.isPreparing)
        }

    @Test
    fun `a newer request replaces one still preparing`() =
        runTest {
            val graph = graph()
            coEvery { graph.prepare(any(), any(), any(), "book-1") } coAnswers { awaitCancellation() }
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            val state = graph.connection.playbackState.value
            assertEquals("book-2", state.audiobook?.id)
            assertFalse(state.isPreparing)
            verify(exactly = 1) { graph.controller.setMediaItems(any(), any(), any()) }
        }

    @Test
    fun `seeks wait out a book preparing, leaving the book the player still holds alone`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            coEvery { graph.prepare(any(), any(), any(), "book-2") } coAnswers { awaitCancellation() }
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            clearMocks(graph.saveProgress, graph.controller, answers = false)
            // the chapters and bookmarks shown are the next book's; the player still has book-1
            graph.connection.seekToBookSeconds(250.0, expectedAudiobookId = "book-2")
            graph.connection.seekToBookSeconds(250.0)
            graph.connection.skipToNextChapter(testChapters())
            graph.connection.skipToPreviousChapter(testChapters())
            graph.connection.seekTo(10_000L)
            graph.connection.seekForward()
            graph.connection.seekBackward()
            runCurrent()
            verify(exactly = 0) { graph.controller.seekTo(any<Long>()) }
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a seek meant for a book the player doesn't hold is ignored`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            graph.connection.seekToBookSeconds(250.0, expectedAudiobookId = "book-2")
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
            graph.connection.seekToBookSeconds(250.0, expectedAudiobookId = "book-1")
            verify { graph.controller.seekTo(2, 50_000L) }
        }

    @Test
    fun `play waits while a book prepares`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.play()
            verify(exactly = 0) { graph.controller.play() }
            runCurrent()
            verify(exactly = 1) { graph.controller.play() }
        }

    @Test
    fun `progress ticks leave a preparing book's position alone`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 50_000L
            coEvery { graph.prepare(any(), any(), any(), "book-2") } coAnswers { awaitCancellation() }
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            advanceTimeBy(3_000)
            runCurrent()
            assertEquals(0.0, graph.connection.playbackState.value.currentBookPositionSeconds, 0.0)
            assertEquals(0L, graph.connection.playbackState.value.currentPositionMs)
        }

    @Test
    fun `stopping cancels a book still preparing`() =
        runTest {
            val graph = graph()
            coEvery { graph.prepare(any(), any(), any(), any()) } coAnswers {
                delay(5_000)
                PlaybackPreparation.Ready(testDetail())
            }
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            graph.connection.stopPlayback()
            advanceTimeBy(10_000)
            runCurrent()
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
            assertNull(graph.connection.playbackState.value.audiobook)
        }

    @Test
    fun `a book that has just loaded shows buffering until it can play`() =
        runTest {
            val graph = graph()
            every { graph.controller.playbackState } returns Player.STATE_BUFFERING
            every { graph.controller.playWhenReady } returns true
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            val state = graph.connection.playbackState.value
            assertFalse(state.isPreparing)
            assertTrue(state.isBuffering)
        }

    @Test
    fun `buffering shows only while the player would be playing`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            val listener = graph.connection.PlayerListener()
            val stateChanged = mockk<Player.Events>()
            every { stateChanged.containsAny(*anyIntVararg()) } returns true
            every { graph.controller.playbackState } returns Player.STATE_BUFFERING
            every { graph.controller.playWhenReady } returns true
            listener.onEvents(graph.controller, stateChanged)
            assertTrue(graph.connection.playbackState.value.isBuffering)
            every { graph.controller.playWhenReady } returns false
            listener.onEvents(graph.controller, stateChanged)
            assertFalse(graph.connection.playbackState.value.isBuffering)
            every { graph.controller.playbackState } returns Player.STATE_READY
            every { graph.controller.playWhenReady } returns true
            listener.onEvents(graph.controller, stateChanged)
            assertFalse(graph.connection.playbackState.value.isBuffering)
        }

    @Test
    fun `downloaded tracks play from the device and the rest stream`() =
        runTest {
            mockkStatic(Uri::class)
            try {
                val parsed = mutableListOf<String>()
                every { Uri.parse(capture(parsed)) } returns mockk(relaxed = true)
                val graph = graph()
                coEvery { graph.resolveLocalTracks("book-1", any()) } returns mapOf(0 to "/files/downloads/book-1/0.mp3")
                graph.connection.playAudiobook(testAudiobook())
                graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
                assertEquals(
                    listOf("file:/files/downloads/book-1/0.mp3", "https://example.com/1.mp3", "https://example.com/2.mp3"),
                    parsed,
                )
            } finally {
                unmockkAll()
            }
        }

    @Test
    fun `a deleted download behind the playhead streams in place`() =
        runTest {
            val graph = graph()
            coEvery { graph.resolveLocalTracks(any(), any()) } returns mapOf(0 to "/d/0.mp3", 1 to "/d/1.mp3")
            graph.downloads.value = listOf(completed(0), completed(1))
            loadBook(graph)
            every { graph.controller.currentMediaItemIndex } returns 1
            graph.downloads.value = listOf(completed(1))
            runCurrent()
            verify(exactly = 1) { graph.controller.replaceMediaItem(0, any()) }
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
        }

    @Test
    fun `deleting the download being played reloads it streaming at the same spot`() =
        runTest {
            val graph = graph()
            coEvery { graph.resolveLocalTracks(any(), any()) } returns mapOf(0 to "/d/0.mp3", 1 to "/d/1.mp3")
            graph.downloads.value = listOf(completed(0), completed(1))
            loadBook(graph)
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 42_000L
            graph.downloads.value = emptyList()
            runCurrent()
            verify(exactly = 1) { graph.controller.setMediaItems(any(), 1, 42_000L) }
            verify(exactly = 1) { graph.controller.prepare() }
            verify(exactly = 0) { graph.controller.replaceMediaItem(any(), any()) }
        }

    @Test
    fun `a book that streams everything ignores download changes`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            graph.downloads.value = listOf(completed(0))
            graph.downloads.value = emptyList()
            runCurrent()
            verify(exactly = 0) { graph.controller.replaceMediaItem(any(), any()) }
            verify(exactly = 0) { graph.controller.setMediaItems(any(), any(), any()) }
        }

    private fun completed(trackIndex: Int) =
        TrackDownload(audiobookId = "book-1", trackIndex = trackIndex, status = DownloadStatus.COMPLETED, localPath = "/d/$trackIndex.mp3")

    @Test
    fun `artwork uri is attached when the book has a cover`() =
        runTest {
            mockkStatic(Uri::class)
            val artwork = mockk<Uri>()
            every { Uri.parse(any()) } returns artwork
            try {
                val graph = graph()
                graph.connection.playAudiobook(testAudiobook().copy(coverUrl = "https://example.com/cover.jpg"))
                graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
                val items = slot<List<MediaItem>>()
                verify { graph.controller.setMediaItems(capture(items), any(), any()) }
                assertEquals(artwork, items.captured[0].mediaMetadata.artworkUri)
            } finally {
                unmockkAll()
            }
        }

    @Test
    fun `seekToBookSeconds resolves through tracks and saves`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            // the player is where it was sought to, as a real one is
            every { graph.controller.seekTo(2, 50_000L) } answers {
                every { graph.controller.currentMediaItemIndex } returns 2
                every { graph.controller.currentPosition } returns 50_000L
            }
            graph.connection.seekToBookSeconds(250.0)
            runCurrent()
            verify { graph.controller.seekTo(2, 50_000L) }
            coVerify { graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 250.0, 300.0, any(), any()) }
        }

    @Test
    fun `a seek made in the app saves once, though the player reports it too`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            reportOwnSeeks(graph)
            graph.connection.seekToBookSeconds(250.0)
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), "lib-1", "book-1", 250.0, 300.0, any(), any()) }
            graph.connection.seekForward()
            graph.connection.skipToPreviousChapter(testChapters())
            graph.connection.seekTo(10_000L)
            runCurrent()
            coVerify(exactly = 4) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a chapter picked in the book still preparing is where it starts`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            val detail = CompletableDeferred<PlaybackPreparation>()
            coEvery { graph.prepare(any(), any(), any(), "book-2") } coAnswers { detail.await() }
            coEvery { graph.resolveResume(any(), any(), any()) } returns 120.0
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            clearMocks(graph.saveProgress, graph.controller, answers = false)
            // its chapters show while it prepares, and the listener picks the third
            graph.connection.seekToBookSeconds(250.0, expectedAudiobookId = "book-2")
            assertEquals(250.0, graph.connection.playbackState.value.currentBookPositionSeconds, 0.0)
            detail.complete(PlaybackPreparation.Ready(testDetail().copy(audiobook = testAudiobook().copy(id = "book-2"))))
            graph.connection.playbackState.first { !it.isPreparing }
            // the book before is neither moved nor saved there, and the new one starts at the pick
            verify(exactly = 0) { graph.controller.seekTo(any<Int>(), any<Long>()) }
            verify { graph.controller.setMediaItems(any(), 2, 50_000L) }
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), "book-1", 250.0, any(), any(), any()) }
        }

    @Test
    fun `asking for the book again replaces a place picked while it prepared`() =
        runTest {
            val graph = graph()
            var requests = 0
            coEvery { graph.prepare(any(), any(), any(), "book-1") } coAnswers {
                if (requests++ == 0) awaitCancellation() else PlaybackPreparation.Ready(testDetail())
            }
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            graph.connection.seekToBookSeconds(250.0, expectedAudiobookId = "book-1")
            // then Continue on Book Details asks for the book again, from where it was left
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 120.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            verify { graph.controller.setMediaItems(any(), 1, 20_000L) }
        }

    @Test
    fun `seekToBookSeconds without tracks seeks raw milliseconds`() =
        runTest {
            val graph = graph()
            graph.connection.seekToBookSeconds(12.5)
            verify { graph.controller.seekTo(12_500L) }
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `chapter skips resolve through the domain calculator`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 50_000L
            graph.connection.skipToNextChapter(testChapters())
            verify { graph.controller.seekTo(2, 0L) }
            graph.connection.skipToPreviousChapter(testChapters())
            verify { graph.controller.seekTo(1, 0L) }
        }

    @Test
    fun `next chapter past the end does nothing`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            every { graph.controller.currentMediaItemIndex } returns 2
            every { graph.controller.currentPosition } returns 90_000L
            graph.connection.skipToNextChapter(testChapters())
            verify(exactly = 0) { graph.controller.seekTo(any(), any()) }
        }

    @Test
    fun `seek forward and backward apply the default steps with a zero clamp`() =
        runTest {
            val graph = graph()
            every { graph.controller.currentPosition } returns 50_000L
            graph.connection.seekForward()
            verify { graph.controller.seekTo(80_000L) }
            graph.connection.seekBackward()
            verify { graph.controller.seekTo(35_000L) }
            every { graph.controller.currentPosition } returns 5_000L
            graph.connection.seekBackward()
            verify { graph.controller.seekTo(0L) }
        }

    @Test
    fun `setPlaybackSpeed updates the controller and the state`() =
        runTest {
            val graph = graph()
            graph.connection.setPlaybackSpeed(1.5f)
            verify { graph.controller.setPlaybackSpeed(1.5f) }
            graph.connection.playbackState.test {
                assertEquals(1.5f, awaitItem().playbackSpeed)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `progress loop saves every fifteen seconds while playing`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            every { graph.controller.isPlaying } returns true
            advanceTimeBy(15_000)
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), any(), any(), 0.0, 300.0, any(), any()) }
            advanceTimeBy(15_000)
            runCurrent()
            coVerify(exactly = 2) { graph.saveProgress(any(), any(), any(), any(), 0.0, 300.0, any(), any()) }
        }

    @Test
    fun `progress loop stays silent while paused`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            advanceTimeBy(60_000)
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `save is skipped when the controller reports no current item`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            every { graph.controller.currentMediaItemIndex } returns C.INDEX_UNSET
            graph.connection.pause()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `save is skipped when the session went blank mid-playback`() =
        runTest {
            val graph = graph()
            coEvery { graph.getValidSession() } returns testSession() andThen testSession().copy(accessToken = "")
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            every { graph.controller.isPlaying } returns true
            advanceTimeBy(15_000)
            runCurrent()
            every { graph.controller.isPlaying } returns false
            graph.connection.pause()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `save is skipped when the session is gone mid-playback`() =
        runTest {
            val graph = graph()
            coEvery { graph.getValidSession() } returns testSession() andThen null
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            every { graph.controller.isPlaying } returns true
            advanceTimeBy(15_000)
            runCurrent()
            every { graph.controller.isPlaying } returns false
            graph.connection.pause()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `disconnected controller degrades gracefully`() =
        runTest {
            val graph = graph(connected = false)
            graph.connection.play()
            graph.connection.pause()
            graph.connection.seekToBookSeconds(10.0)
            graph.connection.setPlaybackSpeed(2.0f)
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            coVerify(exactly = 0) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
            graph.connection.playbackState.test {
                assertNull(awaitItem().audiobook)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `signing out stops playback and clears the loaded book`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            graph.session.value = null
            runCurrent()
            verify { graph.controller.stop() }
            verify { graph.controller.clearMediaItems() }
            graph.connection.playbackState.test {
                assertNull(awaitItem().audiobook)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `stopForLogout flushes progress before stopping`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            graph.connection.stopForLogout()
            coVerifyOrder {
                graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 0.0, 300.0, any(), any())
                graph.controller.stop()
            }
            verify { graph.controller.clearMediaItems() }
            graph.connection.playbackState.test {
                assertNull(awaitItem().audiobook)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `stopForLogout still stops when the flush fails`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            coEvery {
                graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any())
            } throws RuntimeException("save boom")
            try {
                graph.connection.stopForLogout()
                fail("expected the flush failure to propagate")
            } catch (_: RuntimeException) {
            }
            verify { graph.controller.stop() }
            verify { graph.controller.clearMediaItems() }
            graph.connection.playbackState.test {
                assertNull(awaitItem().audiobook)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `player logout handler stops the connection for logout`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            PlaybackConnectionLogoutHandler(graph.connection).onLogout()
            verify { graph.controller.stop() }
            verify { graph.controller.clearMediaItems() }
            graph.connection.playbackState.test {
                assertNull(awaitItem().audiobook)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `player listener playing changes update the state`() =
        runTest {
            val graph = graph()
            graph.connection.playbackState.test {
                assertFalse(awaitItem().isPlaying)
                graph.connection.PlayerListener().onIsPlayingChanged(true)
                assertTrue(awaitItem().isPlaying)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `progress updates reflect the controller position`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 50_000L
            graph.connection.playbackState.test {
                awaitItem()
                advanceTimeBy(1_000)
                val state = awaitItem()
                assertEquals(50_000L, state.currentPositionMs)
                assertEquals(150.0, state.currentBookPositionSeconds, 0.001)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `playing off the end of a chapter deletes its downloads when auto-delete is on`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 98.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 99)
            coVerify(exactly = 0) { graph.deleteFinishedChapterDownloads(any(), any(), any()) }
            tickAt(graph, clock, bookSeconds = 100)
            coVerify(exactly = 1) { graph.deleteFinishedChapterDownloads("lib-1", "book-1", setOf(0)) }
        }

    @Test
    fun `skipping ahead to a later chapter deletes nothing`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 10.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 200)
            tickAt(graph, clock, bookSeconds = 201)
            coVerify(exactly = 0) { graph.deleteFinishedChapterDownloads(any(), any(), any()) }
        }

    @Test
    fun `a seek a moment past a chapter's end isn't listening through it`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 98.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 99)
            // a seek from outside the app lands a second past the chapter's end
            every { graph.controller.currentMediaItemIndex } returns 1
            every { graph.controller.currentPosition } returns 1_000L
            graph.connection.PlayerListener().onPositionDiscontinuity(
                mockk(relaxed = true),
                mockk(relaxed = true),
                Player.DISCONTINUITY_REASON_SEEK,
            )
            tickAt(graph, clock, bookSeconds = 102)
            // and the app's own seek the same way
            graph.connection.seekToBookSeconds(201.0)
            tickAt(graph, clock, bookSeconds = 202)
            coVerify(exactly = 0) { graph.deleteFinishedChapterDownloads(any(), any(), any()) }
        }

    @Test
    fun `playing off the end of the book finishes its last chapter`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 298.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 299)
            endOfBook(graph, clock)
            coVerify(exactly = 1) { graph.deleteFinishedChapterDownloads("lib-1", "book-1", setOf(2)) }
        }

    @Test
    fun `a seek to the very end doesn't finish the last chapter`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 250.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 251)
            graph.connection.seekToBookSeconds(300.0)
            tickAt(graph, clock, bookSeconds = 300)
            endOfBook(graph, clock)
            coVerify(exactly = 0) { graph.deleteFinishedChapterDownloads(any(), any(), any()) }
        }

    @Test
    fun `playing off the end of a chapter deletes nothing when auto-delete is off`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 98.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 99)
            tickAt(graph, clock, bookSeconds = 100)
            coVerify(exactly = 0) { graph.deleteFinishedChapterDownloads(any(), any(), any()) }
        }

    @Test
    fun `resuming in a later chapter deletes nothing`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            coEvery { graph.resolveResume(any(), any(), any()) } returns 200.0
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 200)
            tickAt(graph, clock, bookSeconds = 201)
            coVerify(exactly = 0) { graph.deleteFinishedChapterDownloads(any(), any(), any()) }
        }

    @Test
    fun `chapters finished in one book are not carried into the next`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 99.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 100)
            val nextBook = testAudiobook().copy(id = "book-2")
            graph.connection.playAudiobook(nextBook, startPositionSeconds = 199.0)
            graph.connection.playbackState.first { it.audiobook == nextBook }
            tickAt(graph, clock, bookSeconds = 200)
            coVerify { graph.deleteFinishedChapterDownloads("lib-1", "book-1", setOf(0)) }
            coVerify { graph.deleteFinishedChapterDownloads("lib-1", "book-2", setOf(1)) }
        }

    @Test
    fun `a failed auto-delete leaves playback running`() =
        runTest {
            val clock = ManualClock()
            val graph = graph(clock = clock, autoDeleteEnabled = true)
            coEvery { graph.deleteFinishedChapterDownloads(any(), any(), any()) } throws
                IllegalStateException("storage unavailable")
            graph.connection.playAudiobook(testAudiobook(), startPositionSeconds = 99.0)
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            tickAt(graph, clock, bookSeconds = 100)
            tickAt(graph, clock, bookSeconds = 101)
            coVerify { graph.deleteFinishedChapterDownloads("lib-1", "book-1", setOf(0)) }
            assertEquals(101.0, graph.connection.playbackState.value.currentBookPositionSeconds, 0.001)
        }

    @Test
    fun `a failed connection to the playback service is tried again when a book plays`() =
        runTest {
            val graph = graph(connectFailures = 1)
            assertEquals(1, graph.connector.connects)
            loadBook(graph)
            assertEquals(2, graph.connector.connects)
            assertEquals(
                "book-1",
                graph.connection.playbackState.value.audiobook
                    ?.id,
            )
        }

    @Test
    fun `losing the playback service unloads the book, and the next book connects again`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            graph.connector.onDisconnected()
            runCurrent()
            assertNull(graph.connection.playbackState.value.audiobook)
            loadBook(graph)
            assertEquals(2, graph.connector.connects)
            assertEquals(
                "book-1",
                graph.connection.playbackState.value.audiobook
                    ?.id,
            )
        }

    @Test
    fun `a pause from outside the app saves the place`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            every { graph.controller.currentPosition } returns 42_000L
            graph.connection.PlayerListener().onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), "lib-1", "book-1", 42.0, 300.0, any(), any()) }
        }

    @Test
    fun `a pause seen by both the app and the player saves once`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            every { graph.controller.currentPosition } returns 42_000L
            // the real controller tells its listeners about its own pause while pausing
            val listener = graph.connection.PlayerListener()
            every { graph.controller.pause() } answers {
                listener.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            }
            graph.connection.pause()
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `a seek from outside the app saves the place`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            every { graph.controller.currentPosition } returns 90_000L
            val position = mockk<Player.PositionInfo>(relaxed = true)
            graph.connection.PlayerListener().onPositionDiscontinuity(position, position, Player.DISCONTINUITY_REASON_SEEK)
            runCurrent()
            coVerify(exactly = 1) { graph.saveProgress(any(), any(), "lib-1", "book-1", 90.0, 300.0, any(), any()) }
        }

    @Test
    fun `a download that finishes while the book plays is played from the device, but not the track playing now`() =
        runTest {
            mockkStatic(Uri::class)
            try {
                val parsed = mutableListOf<String>()
                every { Uri.parse(capture(parsed)) } returns mockk(relaxed = true)
                val graph = graph()
                loadBook(graph)
                parsed.clear()
                coEvery { graph.resolveLocalTracks("book-1", any()) } returns mapOf(0 to "/d/0.mp3", 2 to "/d/2.mp3")
                graph.downloads.value = listOf(completed(0), completed(2))
                runCurrent()
                verify(exactly = 0) { graph.controller.replaceMediaItem(0, any()) }
                verify(exactly = 1) { graph.controller.replaceMediaItem(2, any()) }
                assertEquals(listOf("file:/d/2.mp3"), parsed)
            } finally {
                unmockkAll()
            }
        }

    @Test
    fun `while a book loads there's no position to read, since the player still holds the last book`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            coEvery { graph.prepare(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
            graph.connection.playAudiobook(testAudiobook().copy(id = "book-2"))
            runCurrent()
            assertNull(graph.connection.currentBookPositionSeconds())
        }

    private data class Graph(
        val connection: PlaybackConnection,
        val controller: Player,
        val session: MutableStateFlow<LoginSession?>,
        val getValidSession: GetValidSessionUseCase,
        val prepare: PreparePlaybackUseCase,
        val resolveResume: ResolveResumePositionUseCase,
        val saveProgress: SavePlaybackProgressUseCase,
        val deleteFinishedChapterDownloads: DeleteFinishedChapterDownloadsUseCase,
        val resolveLocalTracks: ResolveLocalTracksUseCase,
        val downloads: MutableStateFlow<List<TrackDownload>>,
        val pulledProgress: PulledProgressEvents,
        val connectivity: ConnectivityObserver,
        val connector: FakeConnector,
    )

    private fun TestScope.graph(
        connected: Boolean = true,
        clock: PlaybackClock = PlaybackClock(System::currentTimeMillis),
        autoDeleteEnabled: Boolean = false,
        connectFailures: Int = 0,
    ): Graph {
        val controller = mockk<Player>()
        every { controller.addListener(any()) } just Runs
        every { controller.isPlaying } returns false
        every { controller.duration } returns 300_000L
        every { controller.currentPosition } returns 0L
        every { controller.currentMediaItemIndex } returns 0
        every { controller.playbackState } returns Player.STATE_READY
        every { controller.playWhenReady } returns false
        every { controller.playbackParameters } returns PlaybackParameters(1.0f)
        every { controller.play() } just Runs
        every { controller.pause() } just Runs
        every { controller.prepare() } just Runs
        every { controller.seekTo(any<Long>()) } just Runs
        every { controller.seekTo(any<Int>(), any<Long>()) } just Runs
        every { controller.setMediaItems(any<List<MediaItem>>(), any<Int>(), any<Long>()) } just Runs
        every { controller.replaceMediaItem(any(), any()) } just Runs
        every { controller.setPlaybackSpeed(any()) } just Runs
        every { controller.stop() } just Runs
        every { controller.clearMediaItems() } just Runs
        val getValidSession = mockk<GetValidSessionUseCase>()
        coEvery { getValidSession() } returns testSession()
        val prepare = mockk<PreparePlaybackUseCase>()
        coEvery { prepare(any(), any(), any(), any()) } returns PlaybackPreparation.Ready(testDetail())
        val resolveResume = mockk<ResolveResumePositionUseCase>()
        coEvery { resolveResume(any(), any(), any()) } returns 0.0
        val saveProgress = mockk<SavePlaybackProgressUseCase>()
        coEvery { saveProgress(any(), any(), any(), any(), any(), any(), any(), any()) } returns ProgressSaveResult.SAVED
        val scope = CoroutineScope(backgroundScope.coroutineContext + StandardTestDispatcher(testScheduler))
        val session = MutableStateFlow<LoginSession?>(testSession())
        val observeSession = mockk<ObserveSessionUseCase>()
        every { observeSession() } returns session
        val appSettingsStore = mockk<AppSettingsStore>()
        every { appSettingsStore.settings } returns
            MutableStateFlow(AppSettings(autoDeleteFinishedDownloads = autoDeleteEnabled))
        val deleteFinishedChapterDownloads = mockk<DeleteFinishedChapterDownloadsUseCase>()
        coEvery { deleteFinishedChapterDownloads(any(), any(), any()) } returns
            DeleteFinishedChapterDownloadsResult.Deleted(0)
        val resolveLocalTracks = mockk<ResolveLocalTracksUseCase>()
        coEvery { resolveLocalTracks(any(), any()) } returns emptyMap()
        val downloads = MutableStateFlow<List<TrackDownload>>(emptyList())
        val observeBookDownloads = mockk<ObserveBookDownloadsUseCase>()
        every { observeBookDownloads(any()) } returns downloads
        val pulledProgress = PulledProgressEvents()
        val connectivity = mockk<ConnectivityObserver>()
        every { connectivity.isConnected() } returns true
        val connector = FakeConnector(if (connected) controller else null, failuresLeft = connectFailures)
        val connection =
            PlaybackConnection(
                getValidSessionUseCase = getValidSession,
                calculator = PlaybackPositionCalculator(),
                preparePlayback = prepare,
                resolveResumePosition = resolveResume,
                savePlaybackProgress = saveProgress,
                controllerConnector = connector,
                connectionScope = scope,
                observeSessionUseCase = observeSession,
                clock = clock,
                appSettingsStore = appSettingsStore,
                deleteFinishedChapterDownloads = deleteFinishedChapterDownloads,
                resolveLocalTracks = resolveLocalTracks,
                observeBookDownloads = observeBookDownloads,
                pulledProgressEvents = pulledProgress,
                connectivityObserver = connectivity,
                progressReadOrder = ProgressReadOrder(),
            )
        runCurrent()
        return Graph(
            connection,
            controller,
            session,
            getValidSession,
            prepare,
            resolveResume,
            saveProgress,
            deleteFinishedChapterDownloads,
            resolveLocalTracks,
            downloads,
            pulledProgress,
            connectivity,
            connector,
        )
    }

    private suspend fun TestScope.loadBook(
        graph: Graph,
        book: Audiobook = testAudiobook(),
    ) {
        graph.connection.playAudiobook(book)
        graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
        runCurrent()
        clearMocks(graph.saveProgress, graph.controller, answers = false)
    }

    private fun TestScope.listenPastSaveWait(
        graph: Graph,
        clearSaves: Boolean = true,
    ) {
        every { graph.controller.isPlaying } returns true
        advanceTimeBy(ProgressSyncPolicy.INTERVAL_SECONDS * 1_000L)
        runCurrent()
        every { graph.controller.isPlaying } returns false
        if (clearSaves) clearMocks(graph.saveProgress, answers = false)
    }

    /**
     * Makes the mocked player behave like a real MediaController on a seek (see
     * PlaybackConnectionControllerTest): it lands where it was sent and tells its listeners about
     * the seek twice, while seeking and again once the session's update for it arrives.
     */
    @OptIn(UnstableApi::class)
    private fun TestScope.reportOwnSeeks(graph: Graph) {
        val listener = graph.connection.PlayerListener()

        fun at(
            index: Int,
            offsetMs: Long,
        ) = Player.PositionInfo(null, index, null, null, index, offsetMs, offsetMs, C.INDEX_UNSET, C.INDEX_UNSET)

        fun landAt(
            index: Int,
            offsetMs: Long,
        ) {
            val before = at(graph.controller.currentMediaItemIndex, graph.controller.currentPosition)
            every { graph.controller.currentMediaItemIndex } returns index
            every { graph.controller.currentPosition } returns offsetMs
            listener.onPositionDiscontinuity(before, at(index, offsetMs), Player.DISCONTINUITY_REASON_SEEK)
            // the session confirms it a moment later
            backgroundScope.launch {
                listener.onPositionDiscontinuity(at(0, 0L), at(index, offsetMs), Player.DISCONTINUITY_REASON_SEEK)
            }
        }
        every { graph.controller.seekTo(any<Int>(), any<Long>()) } answers { landAt(firstArg(), secondArg()) }
        every { graph.controller.seekTo(any<Long>()) } answers {
            landAt(graph.controller.currentMediaItemIndex, firstArg<Long>().coerceAtLeast(0L))
        }
    }

    private class FakeConnector(
        private val controller: Player?,
        var failuresLeft: Int = 0,
    ) : MediaControllerConnector {
        var connects = 0
            private set
        var onDisconnected: () -> Unit = {}
            private set

        override suspend fun connect(onDisconnected: () -> Unit): Player? {
            connects++
            this.onDisconnected = onDisconnected
            if (failuresLeft > 0) {
                failuresLeft--
                throw IllegalStateException("the playback service isn't there")
            }
            return controller
        }
    }

    private class ManualClock : PlaybackClock {
        var timeMs = 1_000_000L

        override fun nowMs(): Long = timeMs
    }

    private fun TestScope.tickAt(
        graph: Graph,
        clock: ManualClock,
        bookSeconds: Int,
    ) {
        clock.timeMs += 1_000L
        every { graph.controller.currentMediaItemIndex } returns bookSeconds / 100
        every { graph.controller.currentPosition } returns bookSeconds % 100 * 1_000L
        advanceTimeBy(1_000L)
        runCurrent()
    }

    /** The player plays off the end of the book: it stops at the end of the last track and says so. */
    private fun TestScope.endOfBook(
        graph: Graph,
        clock: ManualClock,
    ) {
        clock.timeMs += 500L
        every { graph.controller.currentMediaItemIndex } returns 2
        every { graph.controller.currentPosition } returns 100_000L
        every { graph.controller.playbackState } returns Player.STATE_ENDED
        val ended = mockk<Player.Events>()
        every { ended.containsAny(*anyIntVararg()) } returns true
        graph.connection.PlayerListener().onEvents(graph.controller, ended)
        runCurrent()
    }

    private fun TestScope.collectNotices(graph: Graph): List<PlaybackNotice> {
        val notices = mutableListOf<PlaybackNotice>()
        backgroundScope.launch { graph.connection.notices.toList(notices) }
        return notices
    }

    @OptIn(UnstableApi::class)
    private fun playbackError(errorCode: Int) = PlaybackException("test", null, errorCode)

    private fun progressAt(
        seconds: Double,
        updatedAt: Long = 0L,
    ) = PlaybackProgress(seconds, durationSeconds = 300.0, isFinished = false, lastUpdateMillis = updatedAt)

    private fun testSession() =
        LoginSession(
            accessToken = "access-1",
            refreshToken = "refresh-1",
            userId = "user-1",
            username = "demo",
            baseUrl = "https://example.com",
        )

    private fun testAudiobook() =
        Audiobook(
            id = "book-1",
            libraryId = "lib-1",
            title = "The Book",
            author = "Author",
            coverUrl = "",
            series = null,
            durationInSeconds = 300,
        )

    private fun testTrack(
        index: Int,
        start: Long,
    ) = AudiobookTrack(
        index = index,
        startOffsetInSeconds = start,
        durationInSeconds = 100,
        title = "Track $index",
        remoteUrl = "https://example.com/$index.mp3",
        mimeType = "audio/mpeg",
    )

    private fun testChapters() =
        listOf(
            AudiobookChapter(title = "Chapter One", startInSeconds = 0, endInSeconds = 100),
            AudiobookChapter(title = "Chapter Two", startInSeconds = 100, endInSeconds = 200),
            AudiobookChapter(title = "Chapter Three", startInSeconds = 200, endInSeconds = null),
        )

    private fun testDetail() =
        AudiobookDetail(
            audiobook = testAudiobook(),
            description = null,
            chapters = testChapters(),
            tracks = listOf(testTrack(0, 0), testTrack(1, 100), testTrack(2, 200)),
            refreshedAtMillis = 0L,
        )

    @Test
    fun `sleep timer arms and pauses when the duration elapses`() =
        runTest {
            val graph = graph()
            graph.connection.startSleepTimer(30)
            val armed = graph.connection.playbackState.value.sleepTimer as SleepTimerState.Timer
            assertTrue(armed.endsAtMs > System.currentTimeMillis())
            advanceTimeBy(30 * 60_000L)
            runCurrent()
            assertEquals(SleepTimerState.Off, graph.connection.playbackState.value.sleepTimer)
            verify { graph.controller.pause() }
        }

    @Test
    fun `cancelled sleep timer never fires`() =
        runTest {
            val graph = graph()
            graph.connection.startSleepTimer(30)
            graph.connection.cancelSleepTimer()
            advanceTimeBy(31 * 60_000L)
            runCurrent()
            assertEquals(SleepTimerState.Off, graph.connection.playbackState.value.sleepTimer)
            verify(exactly = 0) { graph.controller.pause() }
        }

    @Test
    fun `rearming replaces the previous timer`() =
        runTest {
            val graph = graph()
            graph.connection.startSleepTimer(30)
            graph.connection.startSleepTimer(60)
            advanceTimeBy(31 * 60_000L)
            runCurrent()
            assertTrue(graph.connection.playbackState.value.sleepTimer is SleepTimerState.Timer)
            advanceTimeBy(30 * 60_000L)
            runCurrent()
            assertEquals(SleepTimerState.Off, graph.connection.playbackState.value.sleepTimer)
            verify { graph.controller.pause() }
        }

    @Test
    fun `sleep at chapter end fires when the position crosses the target`() =
        runTest {
            val graph = graph()
            loadBook(graph)
            listenPastSaveWait(graph)
            graph.connection.startSleepAtChapterEnd(50.0)
            advanceTimeBy(2_000L)
            runCurrent()
            assertTrue(graph.connection.playbackState.value.sleepTimer is SleepTimerState.EndOfChapter)
            every { graph.controller.currentPosition } returns 60_000L
            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(SleepTimerState.Off, graph.connection.playbackState.value.sleepTimer)
            verify { graph.controller.pause() }
            coVerify { graph.saveProgress("https://example.com", "access-1", "lib-1", "book-1", 60.0, 300.0, any(), any()) }
        }

    @Test
    fun `switching books disarms the sleep timer`() =
        runTest {
            val graph = graph()
            graph.connection.playAudiobook(testAudiobook())
            graph.connection.playbackState.first { it.audiobook != null && !it.isPreparing }
            graph.connection.startSleepTimer(30)
            graph.connection.playAudiobook(testAudiobook())
            runCurrent()
            assertEquals(SleepTimerState.Off, graph.connection.playbackState.value.sleepTimer)
        }

    @Test
    fun `remaining time ticks every second while paused`() =
        runTest {
            var nowMs = 1_000_000L
            val graph = graph(clock = PlaybackClock { nowMs })
            graph.connection.playbackState.test {
                awaitItem()
                graph.connection.startSleepTimer(30)
                val armed = awaitItem()
                assertTrue(armed.sleepTimer is SleepTimerState.Timer)
                assertEquals(30 * 60_000L, armed.sleepRemainingMs)
                nowMs += 5_000L
                advanceTimeBy(1_000L)
                val tick = awaitItem()
                assertEquals(30 * 60_000L - 5_000L, tick.sleepRemainingMs)
                graph.connection.startSleepAtChapterEnd(50.0)
                assertNull(awaitItem().sleepRemainingMs)
                graph.connection.cancelSleepTimer()
                assertNull(awaitItem().sleepRemainingMs)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `remainingMs counts down to zero and nulls when idle`() {
        assertNull(SleepTimerState.Off.remainingMs(1_000L))
        assertNull(SleepTimerState.EndOfChapter(50.0).remainingMs(1_000L))
        assertEquals(30_000L, SleepTimerState.Timer(endsAtMs = 31_000L).remainingMs(1_000L))
        assertEquals(0L, SleepTimerState.Timer(endsAtMs = 500L).remainingMs(1_000L))
    }
}
