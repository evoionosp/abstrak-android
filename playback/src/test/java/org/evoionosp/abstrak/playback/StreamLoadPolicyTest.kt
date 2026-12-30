package org.evoionosp.abstrak.playback
import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.core.app.ApplicationProvider
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A real ExoPlayer streaming from a server that never answers: before the book played it gives up at once. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StreamLoadPolicyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val health = StreamHealth(scope) { 0L }
    private lateinit var player: ExoPlayer

    @Before
    fun setUp() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
            }
        server.start()
        // the stream's own limit, made short: no first byte for this long and the try is over
        val client = OkHttpClient.Builder().readTimeout(READ_LIMIT_MILLIS, TimeUnit.MILLISECONDS).build()
        player =
            ExoPlayer
                .Builder(context)
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(OkHttpDataSource.Factory(client))
                        .setLoadErrorHandlingPolicy(StreamLoadPolicy(health)),
                ).build()
        health.onBookLoaded()
    }

    @After
    fun tearDown() {
        player.release()
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun `before the book has played, a stream the server never sends is tried once and the player stops`() {
        play()
        val error = awaitError(within = Duration.ofSeconds(5))
        assertTrue("$error", error.errorCode in IO_ERRORS)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `once the book has played, the player keeps trying, as it plays on from what it has`() {
        health.onPlaying()
        play()
        idleFor(Duration.ofSeconds(3))
        assertNull(player.playerError)
        assertTrue("asked ${server.requestCount} times", server.requestCount >= 2)
    }

    private fun play() {
        player.setMediaItem(MediaItem.fromUri(server.url("/api/items/book-1/file/1").toString()))
        player.prepare()
        player.play()
    }

    private fun awaitError(within: Duration): PlaybackException {
        val deadline = System.nanoTime() + within.toNanos()
        while (player.playerError == null) {
            check(System.nanoTime() < deadline) { "the player didn't stop" }
            idleFor(Duration.ofMillis(50))
        }
        return player.playerError!!
    }

    /**
     * The player works on threads of its own, timed by the test's clock, and tells the main thread, which runs here only
     * while it's idled: both move on together, as the network's own time does.
     */
    private fun idleFor(time: Duration) {
        val until = System.nanoTime() + time.toNanos()
        while (System.nanoTime() < until) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MILLIS))
            Thread.sleep(STEP_MILLIS)
        }
    }

    private companion object {
        const val READ_LIMIT_MILLIS = 400L
        const val STEP_MILLIS = 10L
        val IO_ERRORS = PlaybackException.ERROR_CODE_IO_UNSPECIFIED until 3000
    }
}
