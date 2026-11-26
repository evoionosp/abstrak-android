package org.evoionosp.abstrak.presentation.settings
import org.evoionosp.abstrak.domain.settings.AppIcon
import org.evoionosp.abstrak.presentation.designsystem.theme.ColorPalette
import org.evoionosp.abstrak.presentation.designsystem.theme.ContrastLevel
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference

data class SettingsUiState(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val useDynamicColor: Boolean = false,
    val useCoverTheme: Boolean = true,
    val useMoonlessNight: Boolean = false,
    val appIcon: AppIcon = AppIcon.DEFAULT,
    val colorPalette: ColorPalette = ColorPalette.DEFAULT,
    val contrastLevel: ContrastLevel = ContrastLevel.DEFAULT,
    /** Whether Now Playing shows the whole-book progress bar under the cover. */
    val showNowPlayingBookProgress: Boolean = false,
    /** Whether Now Playing's seek bar is the wavy one; otherwise a standard slider. */
    val useWavySeekBar: Boolean = true,
    /** Whether these are the stored settings yet, rather than the defaults shown until they load. */
    val isLoaded: Boolean = false,
)
