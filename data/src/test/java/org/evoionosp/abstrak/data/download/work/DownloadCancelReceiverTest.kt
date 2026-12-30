package org.evoionosp.abstrak.data.download.work
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.android.EntryPointAccessors
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadCancelReceiverTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val crashes = CopyOnWriteArrayList<Throwable>()
    private val handlerBefore = Thread.getDefaultUncaughtExceptionHandler()
    private val logged = CapturingTree()

    @Before
    fun setUp() {
        Thread.setDefaultUncaughtExceptionHandler { _, error -> crashes += error }
        Timber.plant(logged)
        mockkStatic(EntryPointAccessors::class)
    }

    @After
    fun tearDown() {
        unmockkStatic(EntryPointAccessors::class)
        Timber.uproot(logged)
        Thread.setDefaultUncaughtExceptionHandler(handlerBefore)
    }

    @Test
    fun `a cancel from the notification that fails leaves the app running and is logged`() {
        val tried = CountDownLatch(1)
        val repository =
            mockk<DownloadRepository> {
                coEvery { cancelBook("li_1") } answers {
                    tried.countDown()
                    throw IllegalStateException("database is locked")
                }
            }
        every { EntryPointAccessors.fromApplication(any(), DownloadWorkerEntryPoint::class.java) } returns
            mockk { every { downloadRepository() } returns repository }
        context.sendBroadcast(
            Intent(context, DownloadCancelReceiver::class.java)
                .setAction(DownloadCancelReceiver.ACTION_CANCEL_DOWNLOAD)
                .putExtra(DownloadCancelReceiver.EXTRA_BOOK, "li_1"),
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(tried.await(5, TimeUnit.SECONDS))
        val deadline = System.currentTimeMillis() + 5_000
        while (logged.entries.none { it.priority == Log.WARN } && crashes.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        // a crash would have come by now, on the receiver's thread
        Thread.sleep(200)
        assertEquals(emptyList<Throwable>(), crashes)
        val warning = logged.entries.single { it.priority == Log.WARN }
        assertEquals("Cancelling the download of li_1 from its notification failed", warning.message.lines().first())
    }
}
