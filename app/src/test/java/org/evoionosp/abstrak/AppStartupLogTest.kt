package org.evoionosp.abstrak
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsFiles
import org.evoionosp.abstrak.data.diagnostics.DiagnosticsLog
import org.evoionosp.abstrak.diagnostics.AppStateLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import timber.log.Timber

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppStartupLogTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

    @After
    fun restore() {
        Timber.uprootAll()
        Thread.setDefaultUncaughtExceptionHandler(previousHandler)
    }

    @Test
    fun `the startup breadcrumb uses the build version without package manager queries`() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        var packageManagerReads = 0
        val context =
            object : ContextWrapper(base) {
                override fun getPackageManager(): PackageManager {
                    packageManagerReads++
                    return base.packageManager
                }
            }
        val log = DiagnosticsLog(DiagnosticsFiles(folder.newFolder("no_backup"), folder.newFolder("cache")))
        val app = AbstrakApplication()
        app.javaClass.superclass
            .getDeclaredField("injected")
            .apply { isAccessible = true }
            .setBoolean(app, true)
        app.diagnosticsLog = log
        app.appStateLog = mockk<AppStateLog> { every { start() } throws StartupLogged() }
        ContextWrapper::class.java
            .getDeclaredMethod("attachBaseContext", Context::class.java)
            .apply { isAccessible = true }
            .invoke(app, context)
        assertThrows(StartupLogged::class.java) { app.onCreate() }
        assertEquals(0, packageManagerReads)
        assertTrue("App started, cold start: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" in log.read())
    }

    private class StartupLogged : RuntimeException()
}
