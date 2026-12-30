package org.evoionosp.abstrak.data.settings
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.domain.catalog.model.LibrarySort
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.settings.AppIcon
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore
import timber.log.Timber

private val Context.appSettingsDataStore by preferencesDataStore(
    name = "app_settings",
    corruptionHandler = resetCorruptSettings(),
)

/**
 * A settings file that can't be read any more is logged and replaced by the defaults. Left as it is, every read would
 * fail and every change would throw, until the app's data was cleared.
 */
internal fun resetCorruptSettings(): ReplaceFileCorruptionHandler<Preferences> =
    ReplaceFileCorruptionHandler { corruption ->
        Timber.w("The app settings file can't be read (%s): the defaults replace it", corruption.causeClasses())
        emptyPreferences()
    }

class AppSettingsDataStore internal constructor(
    private val dataStore: DataStore<Preferences>,
) : AppSettingsStore {
    constructor(context: Context) : this(context.appSettingsDataStore)

    private object Keys {
        val themePreference = stringPreferencesKey("theme_preference")
        val useDynamicColor = booleanPreferencesKey("use_dynamic_color")
        val useCoverTheme = booleanPreferencesKey("use_cover_theme")
        val useMoonlessNight = booleanPreferencesKey("use_moonless_night")
        val sleepTimerMinutes = intPreferencesKey("sleep_timer_minutes")
        val searchAllLibraries = booleanPreferencesKey("search_all_libraries")
        val downloadWifiOnly = booleanPreferencesKey("download_wifi_only")
        val autoDeleteFinishedDownloads = booleanPreferencesKey("auto_delete_finished_downloads")
        val useOfflineMode = booleanPreferencesKey("use_offline_mode")
        val appIcon = stringPreferencesKey("app_icon")
        val colorPalette = stringPreferencesKey("color_palette")
        val contrastLevel = stringPreferencesKey("contrast_level")
        val showNowPlayingBookProgress = booleanPreferencesKey("now_playing_book_progress")
        val useWavySeekBar = booleanPreferencesKey("wavy_seek_bar")
        val skipBackwardSeconds = intPreferencesKey("skip_backward_seconds")
        val skipForwardSeconds = intPreferencesKey("skip_forward_seconds")
        val mediaButtonsSkipChapters = booleanPreferencesKey("media_buttons_skip_chapters")
        val libraryAsList = booleanPreferencesKey("library_as_list")
        val libraryFinishedHiddenIn = stringPreferencesKey("library_finished_hidden_in")
        val libraryGroupBySeries = booleanPreferencesKey("library_group_by_series")
        val librarySortBy = stringPreferencesKey("library_sort_by")
        val librarySortDescending = booleanPreferencesKey("library_sort_descending")
    }

    override val settings: Flow<AppSettings> =
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    Timber.w(exception, "Reading the app settings failed; the defaults apply")
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }.map(::toAppSettings)

    override suspend fun setThemePreference(themePreference: String) {
        dataStore.edit { preferences ->
            preferences[Keys.themePreference] = themePreference
        }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.useDynamicColor] = enabled
        }
    }

    override suspend fun setCoverTheme(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.useCoverTheme] = enabled
        }
    }

    override suspend fun setMoonlessNight(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.useMoonlessNight] = enabled
        }
    }

    override suspend fun setSleepTimerMinutes(minutes: Int) {
        val coerced =
            minutes.coerceIn(
                AppSettings.MIN_SLEEP_TIMER_MINUTES,
                AppSettings.MAX_SLEEP_TIMER_MINUTES,
            )
        dataStore.edit { preferences ->
            preferences[Keys.sleepTimerMinutes] = coerced
        }
    }

    override suspend fun setSearchAllLibraries(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.searchAllLibraries] = enabled
        }
    }

    override suspend fun setDownloadWifiOnly(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.downloadWifiOnly] = enabled
        }
    }

    override suspend fun setAutoDeleteFinishedDownloads(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.autoDeleteFinishedDownloads] = enabled
        }
    }

    override suspend fun setOfflineMode(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.useOfflineMode] = enabled
        }
    }

    override suspend fun setAppIcon(icon: AppIcon) {
        dataStore.edit { preferences ->
            preferences[Keys.appIcon] = icon.name
        }
    }

    override suspend fun setColorPalette(palette: String) {
        dataStore.edit { preferences ->
            preferences[Keys.colorPalette] = palette
        }
    }

    override suspend fun setContrastLevel(level: String) {
        dataStore.edit { preferences ->
            preferences[Keys.contrastLevel] = level
        }
    }

    override suspend fun setShowNowPlayingBookProgress(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.showNowPlayingBookProgress] = enabled
        }
    }

    override suspend fun setUseWavySeekBar(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.useWavySeekBar] = enabled
        }
    }

    override suspend fun setSkipBackwardSeconds(seconds: Int) {
        dataStore.edit { preferences ->
            preferences[Keys.skipBackwardSeconds] = seconds
        }
    }

    override suspend fun setSkipForwardSeconds(seconds: Int) {
        dataStore.edit { preferences ->
            preferences[Keys.skipForwardSeconds] = seconds
        }
    }

    override suspend fun setMediaButtonsSkipChapters(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[Keys.mediaButtonsSkipChapters] = enabled
        }
    }

    override suspend fun updateLibraryView(change: (LibraryView) -> LibraryView) {
        dataStore.edit { preferences ->
            val view = change(toLibraryView(preferences))
            preferences[Keys.libraryAsList] = view.asList
            preferences[Keys.libraryGroupBySeries] = view.groupBySeries
            preferences[Keys.librarySortBy] = view.sort.by.name
            preferences[Keys.librarySortDescending] = view.sort.isDescending
            val hiddenIn = view.finishedHiddenIn
            if (hiddenIn == null) {
                preferences.remove(Keys.libraryFinishedHiddenIn)
            } else {
                preferences[Keys.libraryFinishedHiddenIn] = hiddenIn
            }
        }
    }

    private fun toLibraryView(preferences: Preferences): LibraryView =
        LibraryView(
            asList = preferences[Keys.libraryAsList] ?: false,
            finishedHiddenIn = preferences[Keys.libraryFinishedHiddenIn],
            groupBySeries = preferences[Keys.libraryGroupBySeries] ?: false,
            sort =
                LibrarySort(
                    by =
                        LibrarySort.By.entries.firstOrNull { it.name == preferences[Keys.librarySortBy] }
                            ?: LibrarySort.By.TITLE,
                    isDescending = preferences[Keys.librarySortDescending] ?: false,
                ),
        )

    private fun toAppSettings(preferences: Preferences): AppSettings =
        AppSettings(
            themePreference =
                preferences[Keys.themePreference]
                    ?: AppSettings.DEFAULT_THEME_PREFERENCE,
            useDynamicColor = preferences[Keys.useDynamicColor] ?: false,
            useCoverTheme = preferences[Keys.useCoverTheme] ?: true,
            useMoonlessNight = preferences[Keys.useMoonlessNight] ?: false,
            sleepTimerMinutes =
                (preferences[Keys.sleepTimerMinutes] ?: AppSettings.DEFAULT_SLEEP_TIMER_MINUTES)
                    .coerceIn(
                        AppSettings.MIN_SLEEP_TIMER_MINUTES,
                        AppSettings.MAX_SLEEP_TIMER_MINUTES,
                    ),
            searchAllLibraries = preferences[Keys.searchAllLibraries] ?: true,
            downloadWifiOnly = preferences[Keys.downloadWifiOnly] ?: false,
            autoDeleteFinishedDownloads = preferences[Keys.autoDeleteFinishedDownloads] ?: false,
            useOfflineMode = preferences[Keys.useOfflineMode] ?: false,
            appIcon = AppIcon.fromName(preferences[Keys.appIcon]),
            colorPalette = preferences[Keys.colorPalette] ?: AppSettings.DEFAULT_COLOR_PALETTE,
            contrastLevel = preferences[Keys.contrastLevel] ?: AppSettings.DEFAULT_CONTRAST_LEVEL,
            showNowPlayingBookProgress = preferences[Keys.showNowPlayingBookProgress] ?: false,
            useWavySeekBar = preferences[Keys.useWavySeekBar] ?: true,
            skipBackwardSeconds =
                AppSettings.skipSecondsOrDefault(
                    preferences[Keys.skipBackwardSeconds],
                    AppSettings.DEFAULT_SKIP_BACKWARD_SECONDS,
                ),
            skipForwardSeconds =
                AppSettings.skipSecondsOrDefault(
                    preferences[Keys.skipForwardSeconds],
                    AppSettings.DEFAULT_SKIP_FORWARD_SECONDS,
                ),
            mediaButtonsSkipChapters = preferences[Keys.mediaButtonsSkipChapters] ?: false,
            libraryView = toLibraryView(preferences),
        )
}
