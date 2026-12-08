package org.evoionosp.abstrak.playback
import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.time.Duration
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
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

/** The session's player as the notification, a headset or a car reach it: through a MediaSession, from a controller. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val tracks = TrackPlayer()
    private val navigator = ChapterNavigator(PlaybackPositionCalculator())
    private val player = SessionPlayer(tracks, navigator)
    private lateinit var session: MediaSession
    private lateinit var controller: MediaController

    @Before
    fun setUp() {
        navigator.use(book())
        session = MediaSession.Builder(context, player).setId("abstrak-session-player-test").build()
        val connecting = MediaController.Builder(context, session.token).buildAsync()
        idleUntil { connecting.isDone }
        controller = connecting.get()
    }

    @After
    fun tearDown() {
        controller.release()
        session.release()
        player.release()
        idle()
    }

    @Test
    fun `previous and next jump back and ahead by the skip lengths, into the next file and back`() {
        moveTo(track = 1, positionMs = 50_000L)
        controller.seekToNext()
        idle()
        assertPlace(track = 1, positionMs = 80_000L)
        controller.seekToNext()
        idle()
        assertPlace(track = 2, positionMs = 10_000L)
        controller.seekToPrevious()
        idle()
        assertPlace(track = 1, positionMs = 95_000L)
    }

    @Test
    fun `next still jumps ahead on a book's last file`() {
        moveTo(track = 2, positionMs = 10_000L)
        assertTrue(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        controller.seekToNext()
        idle()
        assertPlace(track = 2, positionMs = 40_000L)
    }

    @Test
    fun `whichever way they go, nothing outside the app moves a whole file`() {
        moveTo(track = 1, positionMs = 0L)
        assertFalse(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertFalse(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
        player.skip = SessionSkip(skipsChapters = true)
        idle()
        assertFalse(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertFalse(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM))
    }

    @Test
    fun `rewind and fast forward jump the skip lengths, and new lengths apply at once`() {
        player.skip = SessionSkip(backwardSeconds = 10, forwardSeconds = 45)
        moveTo(track = 1, positionMs = 50_000L)
        assertEquals(10_000L, controller.seekBackIncrement)
        assertEquals(45_000L, controller.seekForwardIncrement)
        controller.seekBack()
        idle()
        assertPlace(track = 1, positionMs = 40_000L)
        controller.seekForward()
        idle()
        assertPlace(track = 1, positionMs = 85_000L)
    }

    @Test
    fun `fast forward three times in quick succession moves three lengths, across a file's end`() {
        moveTo(track = 0, positionMs = 50_000L)
        repeat(3) { controller.seekForward() }
        idle()
        assertPlace(track = 1, positionMs = 40_000L)
    }

    @Test
    fun `a skip goes across files, and stops at the book's start and end`() {
        moveTo(track = 1, positionMs = 5_000L)
        controller.seekBack()
        idle()
        assertPlace(track = 0, positionMs = 90_000L)
        moveTo(track = 0, positionMs = 5_000L)
        controller.seekBack()
        idle()
        assertPlace(track = 0, positionMs = 0L)
        moveTo(track = 2, positionMs = 90_000L)
        controller.seekForward()
        idle()
        assertPlace(track = 2, positionMs = 100_000L)
    }

    @Test
    fun `going by chapters, previous and next go to the chapter before or after, inside one file too`() {
        player.skip = SessionSkip(skipsChapters = true)
        moveTo(track = 1, positionMs = 20_000L)
        controller.seekToNext()
        idle()
        assertPlace(track = 1, positionMs = 50_000L)
        idleFor(Duration.ofMillis(600))
        controller.seekToPrevious()
        idle()
        assertPlace(track = 1, positionMs = 0L)
    }

    @Test
    fun `going by chapters, a second press while the first jump settles does nothing`() {
        player.skip = SessionSkip(skipsChapters = true)
        moveTo(track = 0, positionMs = 10_000L)
        controller.seekToNext()
        controller.seekToNext()
        idle()
        assertPlace(track = 0, positionMs = 50_000L)
        idleFor(Duration.ofMillis(600))
        controller.seekToNext()
        idle()
        assertPlace(track = 1, positionMs = 0L)
    }

    @Test
    fun `in a book without chapters, previous and next jump the skip lengths even going by chapters`() {
        navigator.use(book(chapters = emptyList()))
        player.skip = SessionSkip(skipsChapters = true)
        moveTo(track = 1, positionMs = 50_000L)
        controller.seekToPrevious()
        idle()
        assertPlace(track = 1, positionMs = 35_000L)
    }

    @Test
    fun `without the book's files to go by, a skip stays in the file playing`() {
        navigator.clear()
        moveTo(track = 1, positionMs = 90_000L)
        controller.seekForward()
        idle()
        assertPlace(track = 1, positionMs = 100_000L)
    }

    @Test
    fun `switching between the two keeps next there`() {
        moveTo(track = 2, positionMs = 10_000L)
        assertTrue(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        player.skip = SessionSkip(skipsChapters = true)
        idle()
        assertTrue(controller.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
    }

    private fun moveTo(
        track: Int,
        positionMs: Long,
    ) {
        tracks.moveTo(track, positionMs)
        idle()
    }

    private fun assertPlace(
        track: Int,
        positionMs: Long,
    ) {
        assertEquals(track, tracks.currentMediaItemIndex)
        assertEquals(positionMs, tracks.currentPosition)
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

    /** Three 100 s files, two chapters in each. */
    private fun book(chapters: List<AudiobookChapter> = (0..5).map { AudiobookChapter("Chapter $it", it * 50L, null) }) =
        NavigableBook(
            audiobookId = "book-1",
            chapters = chapters,
            tracks = (0..2).map { AudiobookTrack(it, it * 100L, 100L, "Track $it", "https://example.com/$it.mp3", "audio/mpeg") },
            totalSeconds = 300.0,
        )

    /** A paused book of three 100 s tracks, its commands available as ExoPlayer's are: no next on the last track. */
    private class TrackPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        private var state =
            State
                .Builder()
                .setPlaylist(
                    (0..2).map {
                        MediaItemData
                            .Builder("track-$it")
                            .setMediaItem(MediaItem.Builder().setMediaId("track-$it").build())
                            .setDurationUs(TRACK_DURATION_US)
                            .build()
                    },
                ).setCurrentMediaItemIndex(0)
                .setContentPositionMs(0L)
                .setPlaybackState(Player.STATE_READY)
                .build()

        override fun getState(): State {
            val index = state.currentMediaItemIndex
            val lastIndex = state.timeline.windowCount - 1
            return state
                .buildUpon()
                .setAvailableCommands(
                    Player.Commands
                        .Builder()
                        .addAllCommands()
                        .removeIf(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, index == 0)
                        .removeIf(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, index == lastIndex)
                        .removeIf(Player.COMMAND_SEEK_TO_NEXT, index == lastIndex)
                        .build(),
                ).build()
        }

        fun moveTo(
            track: Int,
            positionMs: Long,
        ) {
            state =
                state
                    .buildUpon()
                    .setCurrentMediaItemIndex(track)
                    .setContentPositionMs(positionMs)
                    .build()
            invalidateState()
        }

        override fun handleSeek(
            mediaItemIndex: Int,
            positionMs: Long,
            seekCommand: Int,
        ): ListenableFuture<*> {
            state =
                state
                    .buildUpon()
                    .apply { if (mediaItemIndex != C.INDEX_UNSET) setCurrentMediaItemIndex(mediaItemIndex) }
                    .setContentPositionMs(positionMs.coerceAtLeast(0L))
                    .build()
            return Futures.immediateVoidFuture()
        }

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()

        private companion object {
            const val TRACK_DURATION_US = 100_000_000L
        }
    }
}
