package org.evoionosp.abstrak.playback
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.evoionosp.abstrak.domain.bookmark.model.Bookmark
import org.evoionosp.abstrak.domain.bookmark.usecase.AddBookmarkResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber

/** The session's callback over a real session and controller, so Media3 calls it as it would for a headset or a car. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackSessionCallbackTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val logged = CapturingTree()
    private var addBookmark: suspend () -> AddBookmarkResult? = { null }
    private var resume: suspend (forPlayback: Boolean) -> MediaSession.MediaItemsWithStartPosition? = { null }
    private val player = EmptyPlayer()
    private lateinit var session: MediaSession
    private lateinit var controller: MediaController

    @Before
    fun setUp() {
        Timber.plant(logged)
        session =
            MediaSession
                .Builder(context, player)
                .setId("callback-test")
                .setCallback(PlaybackSessionCallback(context.packageName, scope, { resume(it) }) { addBookmark() })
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
        Timber.uproot(logged)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))

    private fun idleUntil(condition: () -> Boolean) {
        repeat(200) {
            if (condition()) return
            idle()
        }
        check(condition()) { "still waiting" }
    }

    private fun breadcrumbs() = logged.entries.filter { it.priority == Log.INFO }.map { it.message }

    @Test
    fun `play with no book loaded asks for the last book, and with none plays nothing, leaving breadcrumbs`() {
        controller.play()
        idleUntil { breadcrumbs().size == 2 }
        assertEquals(listOf("Resuming playback, asked for by the app", "No last book to resume for the app"), breadcrumbs())
        assertTrue(player.setItems.single().isEmpty())
        // nothing to resume isn't a failure: Media3 says nothing either
        assertTrue(logged.entries.none { it.priority >= Log.WARN })
    }

    @Test
    fun `play with no book loaded hands the player the last book where it was left`() {
        val items = listOf(MediaItem.Builder().setMediaId("0").build(), MediaItem.Builder().setMediaId("1").build())
        resume = { forPlayback -> MediaSession.MediaItemsWithStartPosition(items, 1, 20_000L).takeIf { forPlayback } }
        controller.play()
        idleUntil { player.setItems.isNotEmpty() }
        assertEquals(listOf("0", "1"), player.setItems.single().map { it.mediaId })
        assertEquals(1 to 20_000L, player.startedAt)
    }

    @Test
    fun `the resumption controls asking what the last book is get it, with the player left alone`() {
        val item = MediaItem.Builder().setMediaId("1").build()
        var askedForPlayback: Boolean? = null
        resume = { forPlayback ->
            askedForPlayback = forPlayback
            MediaSession.MediaItemsWithStartPosition(listOf(item), 0, 20_000L)
        }
        val info = session.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { resume(it) }) { addBookmark() }
                .onPlaybackResumption(session, info, false)
        idleUntil { result.isDone }
        assertEquals(listOf(item), result.get().mediaItems)
        assertEquals(false, askedForPlayback)
        assertTrue(player.setItems.isEmpty())
        assertEquals("The last book, asked for by the app for its resumption controls", breadcrumbs().first())
    }

    @Test
    fun `a resumption that fails is a warning, and plays nothing`() {
        val error = IllegalStateException("database is locked")
        resume = { throw error }
        controller.play()
        idleUntil { logged.entries.any { it.priority == Log.WARN } }
        val warning = logged.entries.single { it.priority == Log.WARN }
        assertEquals("Resuming playback for the app failed", warning.message.lines().first())
        assertSame(error, warning.throwable)
        idleUntil { player.setItems.isNotEmpty() }
        assertTrue(player.setItems.single().isEmpty())
    }

    @Test
    fun `media items without an address, as a car or a voice assistant asks for them, leave a breadcrumb`() {
        controller.setMediaItem(MediaItem.Builder().setMediaId("li_1").build())
        idleUntil { breadcrumbs().isNotEmpty() }
        assertEquals(listOf("1 media items from the app can't play: the app can't resolve them"), breadcrumbs())
    }

    @Test
    fun `a bookmark command that fails is a warning naming the controller, and answers with an error`() {
        val error = IllegalStateException("database is locked")
        addBookmark = { throw error }
        val info = session.connectedControllers.first { it.packageName == context.packageName }
        val result =
            PlaybackSessionCallback(context.packageName, scope, { resume(it) }) { addBookmark() }
                .onCustomCommand(session, info, PlaybackCommands.ADD_BOOKMARK, Bundle.EMPTY)
        idleUntil { result.isDone }
        assertEquals(SessionError.ERROR_UNKNOWN, result.get().resultCode)
        val warning = logged.entries.single { it.priority == Log.WARN }
        assertEquals("Adding a bookmark from the app failed", warning.message.lines().first())
        assertSame(error, warning.throwable)
    }

    @Test
    fun `a bookmark command answers once the bookmark is in, or there already, and with an error when nothing was marked`() {
        val bookmark = Bookmark("book-1", 252.0, "Chapter 1 · 4:12", createdAtMillis = 1L)
        val answers =
            listOf(
                AddBookmarkResult.Added(bookmark) to SessionResult.RESULT_SUCCESS,
                AddBookmarkResult.AlreadyBookmarked(bookmark) to SessionResult.RESULT_SUCCESS,
                AddBookmarkResult.Failed(bookmark, IllegalStateException("disk full")) to SessionError.ERROR_INVALID_STATE,
                null to SessionError.ERROR_INVALID_STATE,
            )
        for ((added, code) in answers) {
            addBookmark = { added }
            val result = controller.sendCustomCommand(PlaybackCommands.ADD_BOOKMARK, Bundle.EMPTY)
            idleUntil { result.isDone }
            assertEquals(added.toString(), code, result.get().resultCode)
        }
    }

    @Test
    fun `a foreground start Android refuses is a warning`() {
        ForegroundStartLog.onForegroundServiceStartNotAllowedException()
        assertEquals(Log.WARN, logged.entries.single().priority)
    }

    /** A player with nothing loaded, which can take media items: what a play asks resumption of. It keeps none. */
    private class EmptyPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
        val setItems = mutableListOf<List<MediaItem>>()
        var startedAt: Pair<Int, Long>? = null

        override fun getState(): State =
            State
                .Builder()
                .setAvailableCommands(
                    Player.Commands
                        .Builder()
                        .addAllCommands()
                        .build(),
                ).setPlaylist(ImmutableList.of())
                .build()

        override fun handleSetMediaItems(
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<*> {
            setItems += mediaItems.toList()
            startedAt = startIndex to startPositionMs
            return Futures.immediateVoidFuture()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> = Futures.immediateVoidFuture()

        override fun handleRelease(): ListenableFuture<*> = Futures.immediateVoidFuture()
    }
}
