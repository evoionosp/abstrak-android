package org.evoionosp.abstrak.domain.settings

import org.evoionosp.abstrak.domain.catalog.model.LibraryView

data class AppSettings(
    val themePreference: String = DEFAULT_THEME_PREFERENCE,
    /** Take the colors from the wallpaper (Android 12+) in place of [colorPalette]. */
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
    /** How strongly the generated colors contrast, by name: STANDARD, MEDIUM or HIGH. */
    val contrastLevel: String = DEFAULT_CONTRAST_LEVEL,
    /** Whether Now Playing shows how far through the whole book the listener is, under the cover. */
    val showNowPlayingBookProgress: Boolean = false,
    val useWavySeekBar: Boolean = true,
    /** How far the skip back button jumps, one of [SKIP_SECONDS_OPTIONS]. */
    val skipBackwardSeconds: Int = DEFAULT_SKIP_BACKWARD_SECONDS,
    /** How far the skip forward button jumps, one of [SKIP_SECONDS_OPTIONS]. */
    val skipForwardSeconds: Int = DEFAULT_SKIP_FORWARD_SECONDS,
    /**
     * Whether the skip buttons outside the app (the notification's, a headset's, a car's) go to the previous or
     * next chapter instead of jumping [skipBackwardSeconds] and [skipForwardSeconds].
     */
    val mediaButtonsSkipChapters: Boolean = false,
    val libraryView: LibraryView = LibraryView(),
) {
    companion object {
        const val DEFAULT_THEME_PREFERENCE = "SYSTEM"
        const val DEFAULT_COLOR_PALETTE = "HYDRANGEA"
        const val DEFAULT_CONTRAST_LEVEL = "STANDARD"
        const val DEFAULT_SKIP_BACKWARD_SECONDS = 15
        const val DEFAULT_SKIP_FORWARD_SECONDS = 30
        val SKIP_SECONDS_OPTIONS = listOf(5, 10, 15, 30)

        fun skipSecondsOrDefault(
            stored: Int?,
            default: Int,
        ): Int = stored?.takeIf { it in SKIP_SECONDS_OPTIONS } ?: default

        const val DEFAULT_SLEEP_TIMER_MINUTES = 30
        const val MIN_SLEEP_TIMER_MINUTES = 1
        const val MAX_SLEEP_TIMER_MINUTES = 100
    }
}
