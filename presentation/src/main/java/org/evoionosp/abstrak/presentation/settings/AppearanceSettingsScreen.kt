package org.evoionosp.abstrak.presentation.settings
import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.list.GroupDivider
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup
import org.evoionosp.abstrak.presentation.designsystem.component.list.RadioListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.SwitchListItem
import org.evoionosp.abstrak.presentation.designsystem.theme.ThemePreference
import org.evoionosp.abstrak.presentation.designsystem.theme.colorMode
import org.evoionosp.abstrak.presentation.designsystem.theme.isDynamicColorSupported
import org.evoionosp.abstrak.presentation.settings.components.AppIconPicker
import org.evoionosp.abstrak.presentation.settings.components.ColorPalettePicker

private data class ThemeOption(
    val preference: ThemePreference,
    @StringRes val label: Int,
    @StringRes val description: Int,
)

private val themeOptions =
    listOf(
        ThemeOption(ThemePreference.SYSTEM, R.string.theme_system_default, R.string.theme_system_default_desc),
        ThemeOption(ThemePreference.DARK, R.string.theme_dark, R.string.theme_dark_desc),
        ThemeOption(ThemePreference.LIGHT, R.string.theme_light, R.string.theme_light_desc),
    )

@Composable
fun AppearanceSettingsScreen(
    settingsState: SettingsUiState,
    onBackClick: () -> Unit,
    onAction: (AppearanceAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    SettingsScaffold(
        title = stringResource(R.string.preferences_appearance),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        item {
            SettingsIntro(text = stringResource(R.string.preferences_appearance_intro))
        }
        item {
            ListGroup(title = stringResource(R.string.preferences_app_theme)) {
                themeOptions.forEachIndexed { index, option ->
                    if (index > 0) GroupDivider()
                    RadioListItem(
                        headline = stringResource(option.label),
                        supporting = stringResource(option.description),
                        selected = settingsState.themePreference == option.preference,
                        onClick = { onAction(AppearanceAction.ThemePreferenceChange(option.preference)) },
                    )
                }
                GroupDivider()
                SwitchListItem(
                    headline = stringResource(R.string.theme_moonless_night),
                    supporting = stringResource(R.string.theme_moonless_night_desc),
                    checked = settingsState.useMoonlessNight,
                    onCheckedChange = { onAction(AppearanceAction.MoonlessNightChange(it)) },
                    enabled = settingsState.themePreference != ThemePreference.LIGHT,
                )
            }
        }
        item {
            ListGroup(title = stringResource(R.string.preferences_color)) {
                ColorPalettePicker(
                    selected = settingsState.colorPalette,
                    contrastLevel = settingsState.contrastLevel,
                    isDark = MaterialTheme.colorMode.isDark,
                    enabled = !(settingsState.useDynamicColor && isDynamicColorSupported()),
                    onPaletteSelect = { onAction(AppearanceAction.ColorPaletteChange(it)) },
                    onContrastSelect = { onAction(AppearanceAction.ContrastLevelChange(it)) },
                )
                GroupDivider()
                SwitchListItem(
                    headline = stringResource(R.string.use_dynamic_color),
                    supporting = stringResource(R.string.use_dynamic_color_desc),
                    checked = settingsState.useDynamicColor,
                    onCheckedChange = { onAction(AppearanceAction.DynamicColorChange(it)) },
                )
            }
        }
        item {
            ListGroup(title = stringResource(R.string.preferences_app_icon)) {
                AppIconPicker(
                    selected = settingsState.appIcon,
                    onVariantSelect = { onAction(AppearanceAction.AppIconVariantChange(it)) },
                    onPaletteSelect = { onAction(AppearanceAction.AppIconPaletteChange(it)) },
                )
            }
        }
        item { NowPlayingAppearance(settingsState = settingsState, onAction = onAction) }
    }
}

/** How Now Playing looks: tinted by the cover, its whole-book progress bar, and whether its seek bar waves. */
@Composable
private fun NowPlayingAppearance(
    settingsState: SettingsUiState,
    onAction: (AppearanceAction) -> Unit,
) {
    ListGroup(title = stringResource(R.string.preferences_now_playing)) {
        SwitchListItem(
            headline = stringResource(R.string.now_playing_cover_theme),
            supporting = stringResource(R.string.now_playing_cover_theme_desc),
            checked = settingsState.useCoverTheme,
            onCheckedChange = { onAction(AppearanceAction.CoverThemeChange(it)) },
        )
        GroupDivider()
        SwitchListItem(
            headline = stringResource(R.string.preferences_now_playing_book_progress),
            supporting = stringResource(R.string.preferences_now_playing_book_progress_desc),
            checked = settingsState.showNowPlayingBookProgress,
            onCheckedChange = { onAction(AppearanceAction.NowPlayingBookProgressChange(it)) },
        )
        GroupDivider()
        SwitchListItem(
            headline = stringResource(R.string.preferences_now_playing_wavy_seek_bar),
            supporting = stringResource(R.string.preferences_now_playing_wavy_seek_bar_desc),
            checked = settingsState.useWavySeekBar,
            onCheckedChange = { onAction(AppearanceAction.WavySeekBarChange(it)) },
        )
    }
}
