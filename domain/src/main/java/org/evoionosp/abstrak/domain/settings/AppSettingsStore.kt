package org.evoionosp.abstrak.domain.settings
import kotlinx.coroutines.flow.Flow
import org.evoionosp.abstrak.domain.catalog.model.LibraryView

interface AppSettingsStore {
    val settings: Flow<AppSettings>

    suspend fun setThemePreference(themePreference: String)

    suspend fun setDynamicColor(enabled: Boolean)

    suspend fun setCoverTheme(enabled: Boolean)

    suspend fun setMoonlessNight(enabled: Boolean)

    suspend fun setSleepTimerMinutes(minutes: Int)

    suspend fun setSearchAllLibraries(enabled: Boolean)

    suspend fun setDownloadWifiOnly(enabled: Boolean)

    suspend fun setAutoDeleteFinishedDownloads(enabled: Boolean)

    suspend fun setOfflineMode(enabled: Boolean)

    suspend fun setAppIcon(icon: AppIcon)

    suspend fun setColorPalette(palette: String)

    suspend fun setContrastLevel(level: String)

    suspend fun setShowNowPlayingBookProgress(enabled: Boolean)

    suspend fun setUseWavySeekBar(enabled: Boolean)

    suspend fun setSkipBackwardSeconds(seconds: Int)

    suspend fun setSkipForwardSeconds(seconds: Int)

    suspend fun setMediaButtonsSkipChapters(enabled: Boolean)

    /** Changes the stored view in one step, so two changes made together both stay. */
    suspend fun updateLibraryView(change: (LibraryView) -> LibraryView)
}
