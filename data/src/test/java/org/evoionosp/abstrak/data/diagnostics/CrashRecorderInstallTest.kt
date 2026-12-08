package org.evoionosp.abstrak.data.diagnostics
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CrashRecorderInstallTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val before = Thread.getDefaultUncaughtExceptionHandler()

    @After
    fun restore() {
        Thread.setDefaultUncaughtExceptionHandler(before)
    }

    @Test
    fun `the recorder goes first and hands crashes on to the handler before it`() {
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).versionName = "0.1.1-foss-release"
        val handedOn = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, throwable -> handedOn += throwable }
        CrashRecorder.install(context)
        val installed = Thread.getDefaultUncaughtExceptionHandler()
        assertTrue(installed is CrashRecorder)
        val crash = IllegalStateException("boom")
        installed!!.uncaughtException(Thread.currentThread(), crash)
        assertSame(crash, handedOn.single())
        val record = CrashRecorder.recordedCrashes(DiagnosticsFiles(context).crashes).single()
        assertTrue(record.lines()[1].startsWith("App: 0.1.1-foss-release ("))
        assertTrue("java.lang.IllegalStateException: boom" in record)
    }
}
