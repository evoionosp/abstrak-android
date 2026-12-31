package org.evoionosp.abstrak.playback
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSessionService
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.usecase.RestoreLastBookUseCase
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.testing.FakeAudiobookRepository
import org.evoionosp.abstrak.domain.testing.FakeLastBookStore
import org.evoionosp.abstrak.domain.testing.FakeSessionStore
import org.evoionosp.abstrak.domain.testing.testAudiobook
import org.evoionosp.abstrak.domain.testing.testDetail
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber

/** A headset's play while the app isn't running, and the manifest that lets it, and the system, resume the last book. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackButtonReceiverTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val session = LoginSession("access-1", "refresh-1", "user-1", "demo", "https://example.com", signInId = "sign-in-1")
    private val lastBook = FakeLastBookStore()
    private val catalog =
        FakeAudiobookRepository().apply {
            setAudiobooks("lib-1", listOf(testAudiobook()))
            setDetail("lib-1", "book-1", testDetail())
        }
    private val receiver = PlaybackButtonReceiver { RestoreLastBookUseCase(lastBook, FakeSessionStore(session), catalog, catalog) }
    private val logged = CapturingTree()

    @Before
    fun setUp() {
        Timber.plant(logged)
    }

    @After
    fun tearDown() {
        Timber.uproot(logged)
    }

    private fun play() =
        Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))

    @Test
    fun `a play with a last book to resume starts the playback service`() =
        runTest {
            lastBook.lastBook = LastBook(session.accountKey, "lib-1", "book-1", PlaybackProgress(120.0, 300.0, false, 1L))
            receiver.handle(context, play())
            assertEquals(ComponentName(context, PlaybackService::class.java), shadowOf(context).nextStartedService.component)
        }

    @Test
    fun `a play with none leaves the service stopped, as it would start in the foreground and play nothing`() =
        runTest {
            receiver.handle(context, play())
            assertNull(shadowOf(context).nextStartedService)
            assertEquals(
                listOf("No last book to resume for a media button: the playback service stays stopped"),
                logged.entries.filter { it.priority == Log.INFO }.map { it.message },
            )
        }

    @Test
    fun `a play sent by the system starts the service, and lets go of the broadcast`() {
        lastBook.lastBook = LastBook(session.accountKey, "lib-1", "book-1", PlaybackProgress(120.0, 300.0, false, 1L))
        send(receiver)
        assertEquals(ComponentName(context, PlaybackService::class.java), shadowOf(context).nextStartedService.component)
        assertTrue(isOver(receiver))
    }

    @Test
    fun `a play that can't be handled is a warning, starts nothing, and lets go of the broadcast`() {
        val error = IllegalStateException("database is locked")
        val failing = PlaybackButtonReceiver { throw error }
        send(failing)
        assertNull(shadowOf(context).nextStartedService)
        val warning = logged.entries.single { it.priority == Log.WARN }
        assertEquals("A media button's play couldn't be handled", warning.message.lines().first())
        assertSame(error, warning.throwable)
        assertTrue(isOver(failing))
    }

    private fun send(receiver: PlaybackButtonReceiver) {
        // the manifest's own would answer too
        shadowOf(context).clearRegisteredReceivers()
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_MEDIA_BUTTON), Context.RECEIVER_EXPORTED)
        context.sendBroadcast(play())
        shadowOf(Looper.getMainLooper()).idle()
        context.unregisterReceiver(receiver)
    }

    private fun isOver(receiver: PlaybackButtonReceiver): Boolean = shadowOf(shadowOf(receiver).originalPendingResult).future.isDone

    @Test
    fun `other keys, and a play's release, are left alone`() {
        lastBook.lastBook = LastBook(session.accountKey, "lib-1", "book-1", PlaybackProgress(120.0, 300.0, false, 1L))
        val next = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT)
        receiver.onReceive(context, Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, next))
        val released = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY)
        receiver.onReceive(context, Intent(Intent.ACTION_MEDIA_BUTTON).putExtra(Intent.EXTRA_KEY_EVENT, released))
        receiver.onReceive(context, Intent(Intent.ACTION_MEDIA_BUTTON))
        assertNull(shadowOf(context).nextStartedService)
    }

    @Test
    fun `the manifest has the media button receiver, and the service the system finds to resume from`() {
        val packageManager = context.packageManager
        val receivers = packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(context.packageName), 0)
        // Media3 takes it for playback resumption only when there's exactly one
        assertEquals(listOf(PlaybackButtonReceiver::class.java.name), receivers.map { it.activityInfo.name })
        for (action in listOf(
            MediaLibraryService.SERVICE_INTERFACE,
            MediaSessionService.SERVICE_INTERFACE,
            // how the system's media controls find the last book to resume
            "android.media.browse.MediaBrowserService",
            Intent.ACTION_MEDIA_BUTTON,
        )) {
            val services = packageManager.queryIntentServices(Intent(action).setPackage(context.packageName), 0)
            assertEquals(action, listOf(PlaybackService::class.java.name), services.map { it.serviceInfo.name })
        }
    }
}
