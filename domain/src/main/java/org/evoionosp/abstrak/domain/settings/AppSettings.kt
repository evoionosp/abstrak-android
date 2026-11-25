package org.evoionosp.abstrak.domain.settings

data class AppSettings(
    val themePreference: String = DEFAULT_THEME_PREFERENCE,
    /** Take the colors from the wallpaper (Android 12+) in place of [colorPalette]. Off by default. */
    val useDynamicColor: Boolean = false,
    val useCoverTheme: Boolean = true,
    val useMoonlessNight: Boolean = false,
    val sleepTimerMinutes: Int = DEFAULT_SLEEP_TIMER_MINUTES,
    val searchAllLibraries: Boolean = true,
    val downloadWifiOnly: Boolean = false,
    val autoDeleteFinishedDownloads: Boolean = false,
    /** Act as if there were no network, even when there is: nothing is sent to the server. */
    val useOfflineMode: Boolean = false,
    /** The launcher icon; the home screen shows it once the app goes to the background. */
    val appIcon: AppIcon = AppIcon.DEFAULT,
    /** The color palette the app's colors are generated from, by name. The presentation layer defines the palettes. */
    val colorPalette: String = DEFAULT_COLOR_PALETTE,
    /** How strongly the generated colors contrast, by name: REDUCED, STANDARD, MEDIUM or HIGH. */
    val contrastLevel: String = DEFAULT_CONTRAST_LEVEL,
) {
    companion object {
        const val DEFAULT_THEME_PREFERENCE = "SYSTEM"
        const val DEFAULT_COLOR_PALETTE = "HYDRANGEA"
        const val DEFAULT_CONTRAST_LEVEL = "STANDARD"
        const val DEFAULT_SLEEP_TIMER_MINUTES = 30
        const val MIN_SLEEP_TIMER_MINUTES = 1
        const val MAX_SLEEP_TIMER_MINUTES = 100
    }
}
