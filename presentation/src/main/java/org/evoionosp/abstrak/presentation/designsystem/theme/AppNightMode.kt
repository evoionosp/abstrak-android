package org.evoionosp.abstrak.presentation.designsystem.theme
import android.app.UiModeManager
import android.content.Context
import android.os.Build

/**
 * Sets the per-app night mode, so the splash screen (drawn before any app code runs) follows the app's
 * theme from the next cold start. Changing it is a uiMode configuration change, which recreates the activity.
 */
fun applyAppNightMode(
    context: Context,
    preference: ThemePreference,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(preference.toApplicationNightMode())
}

fun ThemePreference.toApplicationNightMode(): Int =
    when (this) {
        ThemePreference.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        ThemePreference.DARK -> UiModeManager.MODE_NIGHT_YES
        ThemePreference.LIGHT -> UiModeManager.MODE_NIGHT_NO
    }
