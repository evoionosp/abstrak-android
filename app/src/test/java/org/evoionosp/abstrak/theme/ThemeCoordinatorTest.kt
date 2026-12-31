package org.evoionosp.abstrak.theme

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import org.evoionosp.abstrak.domain.testing.FakeAppSettingsStore
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import timber.log.Timber

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ThemeCoordinatorTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val nightMode: Int
        get() = shadowOf(context.getSystemService(UiModeManager::class.java)).applicationNightMode

    @Test
    fun `the splash screen's night mode follows the app's theme`() =
        runTest(UnconfinedTestDispatcher()) {
            val settings = FakeAppSettingsStore(AppSettings(themePreference = ThemePreference.DARK.name))
            ThemeCoordinator(context, settings, backgroundScope).start()
            assertEquals(UiModeManager.MODE_NIGHT_YES, nightMode)
            settings.setThemePreference(ThemePreference.LIGHT.name)
            assertEquals(UiModeManager.MODE_NIGHT_NO, nightMode)
        }

    @Test
    fun `settings that can't be read leave warnings, and the app goes on`() =
        runTest(UnconfinedTestDispatcher()) {
            val unreadable =
                object : AppSettingsStore by FakeAppSettingsStore() {
                    override val settings = flow<AppSettings> { throw IllegalStateException("corrupted") }
                }
            val warnings = mutableListOf<String>()
            val tree =
                object : Timber.Tree() {
                    override fun log(
                        priority: Int,
                        tag: String?,
                        message: String,
                        t: Throwable?,
                    ) {
                        if (priority == Log.WARN) warnings += message.lines().first()
                    }
                }
            Timber.plant(tree)
            try {
                ThemeCoordinator(context, unreadable, backgroundScope).start()
            } finally {
                Timber.uproot(tree)
            }
            assertEquals(
                listOf(
                    "Could not follow the theme preference with the night mode",
                    "Could not prepare the color schemes ahead of time",
                ),
                warnings,
            )
        }
}
