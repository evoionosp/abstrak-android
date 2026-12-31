package org.evoionosp.abstrak.playback

import android.app.Application
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The service as Android runs it, with its fields set by hand in place of Hilt. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val player = ExoPlayer.Builder(context).build()
    private val settings = FakeAppSettingsStore()
    private val navigator = ChapterNavigator(PlaybackPositionCalculator())
    private val android = Robolectric.buildService(PlaybackService::class.java)
    private val service = android.get()

    @Before
    fun setUp() {
        // no Hilt graph here: the fields are set below instead
        ReflectionHelpers.setField(PlaybackService::class.java.superclass, service, "injected", true)
        service.player = player
        service.sessionArtwork = mockk { every { bitmapLoader(any(), any()) } returns mockk(relaxed = true) }
        service.playbackBookmarks = mockk()
        service.playbackConnection = mockk(relaxed = true)
        service.appSettingsStore = settings
        service.chapterNavigator = navigator
        service.streamHealth = StreamHealth(CoroutineScope(Dispatchers.Main))
        android.create()
        idle()
    }

    @After
    fun tearDown() {
        if (!player.isReleased) android.destroy()
    }

    @Test
    fun `the session's buttons follow the skip settings, by chapter only in a book that has some`() {
        assertEquals(sessionButtons(service, SessionSkip()), buttons())
        runBlocking { settings.setSkipBackwardSeconds(5) }
        idle()
        val lengths = SessionSkip(backwardSeconds = 5)
        assertEquals(sessionButtons(service, lengths), buttons())
        runBlocking { settings.setMediaButtonsSkipChapters(true) }
        idle()
        assertEquals(sessionButtons(service, lengths), buttons())
        val chapters = listOf(AudiobookChapter("Arrakis", 0L, 600L), AudiobookChapter("Caladan", 600L, 1_200L))
        navigator.use(NavigableBook("dune", chapters, emptyList(), totalSeconds = 1_200.0))
        idle()
        assertEquals(sessionButtons(service, lengths.copy(skipsChapters = true)), buttons())
    }

    @Test
    fun `a media button that leaves nothing to play stops the service`() {
        val key =
            Intent(
                Intent.ACTION_MEDIA_BUTTON,
            ).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
        service.onStartCommand(key, 0, 1)
        assertFalse(shadowOf(service).isStoppedBySelf)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MediaButtonStart.SETTLE_MILLIS))
        assertTrue(shadowOf(service).isStoppedBySelf)
    }

    @Test
    fun `closing the service lets go of the player`() {
        android.destroy()
        assertTrue(player.isReleased)
    }

    private fun session(): MediaSession = checkNotNull(service.onGetSession(mockk(relaxed = true)))

    private fun buttons(): List<CommandButton> = session().mediaButtonPreferences

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
