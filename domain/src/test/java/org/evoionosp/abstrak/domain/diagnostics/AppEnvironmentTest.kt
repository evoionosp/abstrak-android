package org.evoionosp.abstrak.domain.diagnostics
import org.junit.Assert.assertEquals
import org.junit.Test

class AppEnvironmentTest {
    private val pixel =
        AppEnvironment(
            versionName = "0.1.1-foss-release",
            versionCode = 101,
            androidRelease = "14",
            apiLevel = 34,
            manufacturer = "Google",
            model = "Pixel 8",
            installer = "org.fdroid.fdroid",
        )

    @Test
    fun `the app version carries the flavor, the build type and the version code`() {
        assertEquals("0.1.1-foss-release (101)", pixel.appVersion)
    }

    @Test
    fun `the Android version carries the API level`() {
        assertEquals("Android 14 (API 34)", pixel.androidVersion)
    }

    @Test
    fun `the device names the manufacturer once`() {
        assertEquals("Google Pixel 8", pixel.device)
        assertEquals("samsung SM-S918B", pixel.copy(manufacturer = "samsung", model = "SM-S918B").device)
        assertEquals("OnePlus CPH2449", pixel.copy(manufacturer = "OnePlus", model = "OnePlus CPH2449").device)
    }
}
