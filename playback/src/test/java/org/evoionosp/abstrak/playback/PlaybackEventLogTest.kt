package org.evoionosp.abstrak.playback
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import java.net.UnknownHostException
import java.time.Duration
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
import timber.log.Timber

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackEventLogTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val logged = CapturingTree()
    private var nowMillis = 0L
    private val eventLog = PlaybackEventLog { nowMillis }
    private var player: ExoPlayer? = null

    @Before
    fun plant() {
        Timber.plant(logged)
    }

    @After
    fun tearDown() {
        player?.release()
        Timber.uproot(logged)
    }

    private fun idleUntil(condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            Thread.sleep(2)
        }
        check(condition()) { "still waiting" }
    }

    private fun realPlayer(): ExoPlayer =
        ExoPlayer.Builder(context).build().also {
            it.addAnalyticsListener(eventLog)
            player = it
        }

    private fun track(index: Int) =
        MediaItem
            .Builder()
            .setMediaId(index.toString())
            .setUri("file:///nowhere/book-1/track-$index.mp3")
            .build()

    private val noTrack =
        EventTime(0L, Timeline.EMPTY, 0, null, 0L, Timeline.EMPTY, 0, null, 0L, 0L)

    private fun loadEventInfo() = LoadEventInfo(1L, DataSpec(Uri.parse("https://abs.example.com/api/items/li_1/file/2")), 0L)

    private fun errors() = logged.entries.filter { it.priority >= Log.WARN }

    @Test
    fun `a player error is logged once, as an error with its code, where it happened and its cause`() {
        val player = realPlayer()
        player.setMediaItem(track(3))
        player.prepare()
        idleUntil { player.playerError != null && errors().isNotEmpty() }
        val error = errors().single()
        assertEquals(Log.ERROR, error.priority)
        assertTrue(error.message, error.message.startsWith("Playback failed: ERROR_CODE_IO_FILE_NOT_FOUND at track 3 at 0 s"))
        assertTrue("PlaybackException" in error.message)
        assertTrue(error.throwable == null)
        assertFalse("nowhere" in error.message.lines().first())
    }

    @Test
    fun `player errors never hand private messages to a Timber tree`() {
        val error = PlaybackException("Loading https://MyNas.local/audio failed", IOException("DN: CN=homeNAS, O=Family"), 2001)
        eventLog.onPlayerError(noTrack, error)
        val written = errors().single()
        assertTrue(written.throwable == null)
        assertFalse("MyNas" in written.message)
        assertFalse("homeNAS" in written.message)
        assertFalse("Family" in written.message)
        assertTrue("PlaybackException" in written.message)
        assertTrue("java.io.IOException" in written.message)
        assertTrue("\tat " in written.message)
    }

    @Test
    fun `a player error over HTTP names the status`() {
        val status =
            HttpDataSource.InvalidResponseCodeException(
                404,
                "Not Found",
                null,
                emptyMap(),
                DataSpec(Uri.parse("https://abs.example.com/api/items/li_1/file/2")),
                ByteArray(0),
            )
        eventLog.onPlayerError(noTrack, PlaybackException("Source error", status, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals(
            "Playback failed: ERROR_CODE_IO_BAD_HTTP_STATUS at no track, HTTP 404",
            errors()
                .single()
                .message
                .lines()
                .first(),
        )
    }

    @Test
    fun `load errors the player retries are held back to one line a minute, naming the classes, never the address`() {
        val error =
            HttpDataSource.HttpDataSourceException(
                UnknownHostException("abs.example.com"),
                DataSpec(Uri.EMPTY),
                HttpDataSource.HttpDataSourceException.TYPE_OPEN,
            )
        repeat(5) { eventLog.onLoadError(noTrack, loadEventInfo(), MediaLoadData(C.DATA_TYPE_MEDIA), error, false) }
        nowMillis = 60_000L
        eventLog.onLoadError(noTrack, loadEventInfo(), MediaLoadData(C.DATA_TYPE_MEDIA), error, false)
        assertEquals(
            listOf(
                "Loading no track failed: HttpDataSourceException caused by UnknownHostException; the player tries again",
                "Loading no track failed: HttpDataSourceException caused by UnknownHostException; the player tries again" +
                    " (4 more like it held back)",
            ),
            errors().map { it.message },
        )
        assertTrue(errors().all { it.priority == Log.WARN && "example.com" !in it.message })
    }

    @Test
    fun `a cancelled load is no error`() {
        eventLog.onLoadError(noTrack, loadEventInfo(), MediaLoadData(C.DATA_TYPE_MEDIA), IOException("cancelled"), true)
        assertTrue(logged.entries.isEmpty())
    }

    @Test
    fun `audio output and decoder errors are warnings, held back like load errors`() {
        repeat(3) { eventLog.onAudioSinkError(noTrack, IllegalStateException("AudioTrack write failed")) }
        eventLog.onAudioCodecError(noTrack, IllegalStateException("codec"))
        assertEquals(1, errors().size)
        assertTrue(errors().single().message.startsWith("The audio output failed at no track; the player carries on"))
    }

    @Test
    fun `a decoder error says so`() {
        eventLog.onAudioCodecError(noTrack, IllegalStateException("codec"))
        assertTrue(errors().single().message.startsWith("The audio decoder failed at no track; the player carries on"))
    }

    @Test
    fun `play, pause, seeks, tracks, speed and the end leave breadcrumbs, with no address or title`() {
        val player = realPlayer()
        player.setMediaItems(listOf(track(0), track(1)))
        player.play()
        player.seekTo(1, 30_000L)
        player.setPlaybackSpeed(1.5f)
        player.pause()
        idleUntil { logged.entries.size >= 5 }
        eventLog.onPlaybackStateChanged(noTrack, Player.STATE_ENDED)
        val breadcrumbs = logged.entries.filter { it.priority == Log.INFO }.map { it.message }
        assertEquals(
            listOf(
                "Tracks set: 2, playing from track 0 at 0 s",
                "Play at track 0 at 0 s (USER_REQUEST)",
                "Seek from track 0 at 0 s to track 1 at 30 s",
                "Speed 1.5x",
                "Pause at track 1 at 30 s (USER_REQUEST)",
                "Playback ended at no track",
            ),
            breadcrumbs,
        )
        assertTrue(breadcrumbs.none { "nowhere" in it || "book-1" in it })
    }

    @Test
    fun `a pause the system makes says why`() {
        eventLog.onPlayWhenReadyChanged(noTrack, false, Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY)
        eventLog.onPlaybackSuppressionReasonChanged(noTrack, Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
        eventLog.onPlaybackSuppressionReasonChanged(noTrack, Player.PLAYBACK_SUPPRESSION_REASON_NONE)
        assertEquals(
            listOf(
                "Pause at no track (AUDIO_BECOMING_NOISY)",
                "Playback held back at no track (TRANSIENT_AUDIO_FOCUS_LOSS)",
                "Playback no longer held back, at no track",
            ),
            logged.entries.map { it.message },
        )
    }
}
