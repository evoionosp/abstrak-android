package org.evoionosp.abstrak
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.evoionosp.abstrak.data.diagnostics.CrashRecorder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CrashRecorderEarlyInstallTest {
    private val base = ApplicationProvider.getApplicationContext<Context>()
    private val handlerBefore = Thread.getDefaultUncaughtExceptionHandler()

    @After
    fun restore() {
        Thread.setDefaultUncaughtExceptionHandler(handlerBefore)
    }

    @Test
    fun `the crash recorder is in place once the app's context is attached, before content providers start`() {
        val handedOn = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> handedOn += error }
        val app = AbstrakApplication()
        // what Android calls first, before any content provider and onCreate
        ContextWrapper::class.java
            .getDeclaredMethod("attachBaseContext", Context::class.java)
            .apply { isAccessible = true }
            .invoke(app, base)
        val installed = Thread.getDefaultUncaughtExceptionHandler()
        assertTrue(installed is CrashRecorder)
        val crash = IllegalStateException("a content provider failed to start")
        installed!!.uncaughtException(Thread.currentThread(), crash)
        assertSame(crash, handedOn.single())
        val records = File(base.noBackupFilesDir, "diagnostics/crashes").listFiles()!!
        assertEquals(1, records.size)
        assertTrue("java.lang.IllegalStateException: a content provider failed to start" in records.single().readText())
    }
}
