package org.evoionosp.abstrak.playback
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * A media button that starts the playback service while the app isn't running, over a real session and controller:
 * Media3 hands the key's play to the session callback's resumption, as it does here for a controller's play.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaButtonStartTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val player = BookSlotPlayer()
    private var resume: suspend (forPlayback: Boolean) -> MediaSession.MediaItemsWithStartPosition? = { null }
    private var stops = 0
    private val start = MediaButtonStart(scope, hasMedia = { player.mediaItemCount > 0 }) { stops++ }
    private lateinit var session: MediaSession
    private lateinit var controller: MediaController

    @Before
    fun setUp() {
        session =
            MediaSession
                .Builder(context, player)
                .setId("media-button-start-test")
                .setCallback(PlaybackSessionCallback(context.packageName, scope, { resume(it) }, start) { null })
                .build()
        val connecting = MediaController.Builder(context, session.token).buildAsync()
        idleUntil { connecting.isDone }
        controller = connecting.get()
    }

    @After
    fun tearDown() {
        controller.release()
        session.release()
        scope.cancel()
        idle()
    }

    @Test
    fun `a play with nothing to resume shows a notification for a moment and stops, so Android doesn't stop the app`() {
        // what PlaybackService.onStartCommand does for a media button, then Media3 with its play
        start.onMediaButton()
        controller.play()
        idleUntil { stops > 0 }
        assertEquals(1, stops)
        idleFor(Duration.ofSeconds(2))
        assertEquals(1, stops)
    }

    @Test
    fun `a play that resumes the last book is left to Media3, which shows the notification as it plays`() {
        resume = { MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId("0").build()), 0, 20_000L) }
        start.onMediaButton()
        controller.play()
        idleFor(Duration.ofSeconds(2))
        assertEquals(1, player.mediaItemCount)
        assertEquals(0, stops)
    }

    @Test
    fun `a resumption still on its way when the wait is over is waited for`() {
        val answer = CompletableDeferred<MediaSession.MediaItemsWithStartPosition?>()
        resume = { answer.await() }
        start.onMediaButton()
        controller.play()
        idleFor(Duration.ofSeconds(2))
        assertEquals(0, stops)
        answer.complete(null)
        idle()
        assertEquals(1, stops)
    }

    @Test
    fun `a stuck resumption stops within the foreground budget and a late answer installs nothing`() {
        val answer = CompletableDeferred<MediaSession.MediaItemsWithStartPosition?>()
        resume = { withContext(NonCancellable) { answer.await() } }
        start.onMediaButton()
        controller.play()
        idleFor(Duration.ofSeconds(4))
        assertEquals(1, stops)
        answer.complete(MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId("0").build()), 0, 0L))
        idle()
        assertEquals(0, player.mediaItemCount)
        assertEquals(1, stops)
    }

    @Test
    fun `repeated keys cannot extend a stuck resumption's foreground budget`() {
        resume = { CompletableDeferred<MediaSession.MediaItemsWithStartPosition?>().await() }
        start.onMediaButton()
        controller.play()
        repeat(4) {
            idleFor(Duration.ofMillis(800))
            start.onMediaButton()
        }
        assertEquals(1, stops)
    }

    @Test
    fun `a new media button can resume after an earlier empty start stopped the service`() {
        start.onMediaButton()
        controller.play()
        idleUntil { stops == 1 }
        resume = { MediaSession.MediaItemsWithStartPosition(listOf(MediaItem.Builder().setMediaId("0").build()), 0, 0L) }
        start.onMediaButton()
        controller.play()
        idle()
        assertEquals(1, player.mediaItemCount)
        assertEquals(1, stops)
    }

    @Test
    fun `a key that plays nothing on its own, with nothing loaded, stops it once the wait is over`() {
        start.onMediaButton()
        controller.seekToNext()
        idleFor(Duration.ofMillis(MediaButtonStart.SETTLE_MILLIS - 100))
        assertEquals(0, stops)
        idleFor(Duration.ofMillis(200))
        assertEquals(1, stops)
    }

    @Test
    fun `with a book loaded, a media button is Media3's alone`() {
        player.load()
        idle()
        start.onMediaButton()
        controller.play()
        idleFor(Duration.ofSeconds(2))
        assertEquals(0, stops)
    }

    @Test
    fun `the app's own play with nothing to resume stops nothing`() {
        controller.play()
        idleFor(Duration.ofSeconds(2))
        assertEquals(0, stops)
    }

    @Test
    fun `stopping without playing shows the notification, then takes it down and stops the service`() {
        val service = Robolectric.buildService(QuietService::class.java).create().get()
        service.stopWithoutPlaying()
        val shadow = shadowOf(service)
        assertNotEquals(0, shadow.lastForegroundNotificationId)
        assertTrue(shadow.isForegroundStopped)
        assertTrue(shadow.notificationShouldRemoved)
        assertTrue(shadow.isStoppedBySelf)
        val notifications = context.getSystemService(NotificationManager::class.java)
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))

    private fun idleFor(time: Duration) = shadowOf(Looper.getMainLooper()).idleFor(time)

    private fun idleUntil(condition: () -> Boolean) {
        repeat(200) {
            if (condition()) return
            idle()
        }
        check(condition()) { "still waiting" }
    }

    class QuietService : Service() {
        override fun onBind(intent: Intent?): IBinder? = null
    }

    /** A player that keeps the items it's given, as ExoPlayer does; with none, a play asks for resumption. */
    private class BookSlotPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var items: List<MediaItem> = emptyList()

        override fun getState(): State =
            State
                .Builder()
                .setAvailableCommands(
                    Player.Commands
                        .Builder()
                        .addAllCommands()
                        .build(),
                ).setPlaylist(
                    ImmutableList.copyOf(
                        items.map { item -> MediaItemData.Builder(item.mediaId).setMediaItem(item).build() },
                    ),
                ).build()

        fun load() {
            items = listOf(MediaItem.Builder().setMediaId("0").build())
            invalidateState()
        }

        override fun handleSetMediaItems(
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<*> {
            items = mediaItems.toList()
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int,
        ): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
