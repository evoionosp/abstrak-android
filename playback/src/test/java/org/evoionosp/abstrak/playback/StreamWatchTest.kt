package org.evoionosp.abstrak.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the service's player reports, as [StreamHealth] hears it. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StreamWatchTest {
    private val now = EventTime(0L, Timeline.EMPTY, 0, null, 0L, Timeline.EMPTY, 0, null, 0L, 0L)
    private val audio = MediaLoadData(C.DATA_TYPE_MEDIA)
    private var told = 0

    @Test
    fun `a book has played once the player says it plays, not as it starts to`() =
        runTest {
            val health = StreamHealth(backgroundScope) { currentTime }
            val watch = StreamWatch(health)
            health.onBookLoaded()
            watch.onIsPlayingChanged(now, false)
            assertFalse(health.hasPlayed)
            watch.onIsPlayingChanged(now, true)
            assertTrue(health.hasPlayed)
        }

    @Test
    fun `failed loads of the stream count from when the load began, and a downloaded file's don't`() =
        runTest {
            val watch = playing()
            advanceTimeBy(9_000L)
            watch.onLoadError(now, load("file:///data/book-1/track-0.mp3", tookMillis = 9_000L), audio, IOException("gone"), false)
            advanceTimeBy(60_000L)
            assertEquals(0, told)
            fail(watch, tookMillis = 9_000L)
            advanceTimeBy(900L)
            assertEquals(0, told)
            advanceTimeBy(200L)
            assertEquals(1, told)
        }

    @Test
    fun `whatever says the stream gave what was asked, or the player stopped, ends the failing stretch`() =
        runTest {
            val watch = playing()
            val ends =
                listOf<Pair<String, () -> Unit>>(
                    "a load done" to { watch.onLoadCompleted(now, load(STREAM), audio) },
                    "the buffer full" to { watch.onIsLoadingChanged(now, false) },
                    "ready to play on" to { watch.onPlaybackStateChanged(now, Player.STATE_READY) },
                    "stopped on an error" to {
                        watch.onPlayerError(
                            now,
                            PlaybackException("stream", null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED),
                        )
                    },
                )
            for ((what, end) in ends) {
                fail(watch)
                advanceTimeBy(5_000L)
                end()
                advanceTimeBy(30_000L)
                assertEquals(what, 0, told)
            }
        }

    @Test
    fun `loading going on, or a wait for data, doesn't end it`() =
        runTest {
            val watch = playing()
            fail(watch)
            watch.onIsLoadingChanged(now, true)
            watch.onPlaybackStateChanged(now, Player.STATE_BUFFERING)
            advanceTimeBy(10_100L)
            assertEquals(1, told)
        }

    private fun TestScope.playing(): StreamWatch {
        val health = StreamHealth(backgroundScope) { currentTime }
        health.troubled.onEach { told++ }.launchIn(backgroundScope)
        health.onBookLoaded()
        runCurrent()
        return StreamWatch(health).also { it.onIsPlayingChanged(now, true) }
    }

    private fun TestScope.fail(
        watch: StreamWatch,
        tookMillis: Long = 0L,
    ) = watch.onLoadError(now, load(STREAM, tookMillis), audio, IOException("no answer"), false)

    /** A load of [address] that ends now, after [tookMillis]. */
    private fun TestScope.load(
        address: String,
        tookMillis: Long = 0L,
    ): LoadEventInfo {
        val uri = Uri.parse(address)
        return LoadEventInfo(1L, DataSpec(uri), uri, emptyMap(), currentTime, tookMillis, 0L)
    }

    private companion object {
        const val STREAM = "https://abs.example.com/api/items/li_1/file/2"
    }
}
