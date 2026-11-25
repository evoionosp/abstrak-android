package org.evoionosp.abstrak.presentation.settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.list.DropdownListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.GroupDivider
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup
import org.evoionosp.abstrak.presentation.designsystem.component.list.NavigationListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.SwitchListItem

@Composable
fun PreferencesRoute(
    onBackClick: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenServerConnection: () -> Unit,
    onOpenStorageDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    viewModel: PreferencesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    PreferencesScreen(
        state = state,
        onBackClick = onBackClick,
        onAction = { action ->
            when (action) {
                PreferencesAction.OpenAppearance -> onOpenAppearance()
                PreferencesAction.OpenServerConnection -> onOpenServerConnection()
                PreferencesAction.OpenStorageDownloads -> onOpenStorageDownloads()
                else -> viewModel.onAction(action)
            }
        },
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
}

/** The pages under Preferences, then the Now Playing and Search settings once [state] has loaded. */
@Composable
fun PreferencesScreen(
    state: PreferencesUiState?,
    onBackClick: () -> Unit,
    onAction: (PreferencesAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    SettingsScaffold(
        title = stringResource(R.string.preferences_title),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        item {
            ListGroup(title = null) {
                NavigationListItem(
                    headline = stringResource(R.string.preferences_appearance),
                    supporting = stringResource(R.string.preferences_appearance_summary),
                    onClick = { onAction(PreferencesAction.OpenAppearance) },
                    leading = { PreferenceIcon(Icons.Rounded.Palette) },
                )
                GroupDivider()
                NavigationListItem(
                    headline = stringResource(R.string.preferences_server_connection),
                    supporting = stringResource(R.string.preferences_server_connection_summary),
                    onClick = { onAction(PreferencesAction.OpenServerConnection) },
                    leading = { PreferenceIcon(Icons.Rounded.Dns) },
                )
                GroupDivider()
                NavigationListItem(
                    headline = stringResource(R.string.preferences_storage_downloads),
                    supporting = stringResource(R.string.preferences_storage_downloads_summary),
                    onClick = { onAction(PreferencesAction.OpenStorageDownloads) },
                    leading = { PreferenceIcon(Icons.Rounded.Download) },
                )
            }
        }
        state?.let { loaded ->
            item { NowPlayingPreferences(state = loaded, onAction = onAction) }
            item {
                ListGroup(title = stringResource(R.string.preferences_search)) {
                    SwitchListItem(
                        headline = stringResource(R.string.preferences_search_all_libraries),
                        supporting = stringResource(R.string.preferences_search_all_libraries_desc),
                        checked = loaded.searchAllLibraries,
                        onCheckedChange = { onAction(PreferencesAction.SearchAllLibrariesChange(it)) },
                    )
                }
            }
        }
    }
}

/** Now Playing's book progress bar, its seek bar's style, and how far its skip buttons jump. */
@Composable
private fun NowPlayingPreferences(
    state: PreferencesUiState,
    onAction: (PreferencesAction) -> Unit,
) {
    ListGroup(title = stringResource(R.string.preferences_now_playing)) {
        SwitchListItem(
            headline = stringResource(R.string.preferences_now_playing_book_progress),
            supporting = stringResource(R.string.preferences_now_playing_book_progress_desc),
            checked = state.showNowPlayingBookProgress,
            onCheckedChange = { onAction(PreferencesAction.NowPlayingBookProgressChange(it)) },
        )
        GroupDivider()
        SwitchListItem(
            headline = stringResource(R.string.preferences_now_playing_wavy_seek_bar),
            supporting = stringResource(R.string.preferences_now_playing_wavy_seek_bar_desc),
            checked = state.useWavySeekBar,
            onCheckedChange = { onAction(PreferencesAction.WavySeekBarChange(it)) },
        )
        GroupDivider()
        SkipSecondsListItem(
            headline = stringResource(R.string.preferences_now_playing_skip_backward),
            supporting = stringResource(R.string.preferences_now_playing_skip_backward_desc),
            seconds = state.skipBackwardSeconds,
            onSelect = { onAction(PreferencesAction.SkipBackwardChange(it)) },
        )
        GroupDivider()
        SkipSecondsListItem(
            headline = stringResource(R.string.preferences_now_playing_skip_forward),
            supporting = stringResource(R.string.preferences_now_playing_skip_forward_desc),
            seconds = state.skipForwardSeconds,
            onSelect = { onAction(PreferencesAction.SkipForwardChange(it)) },
        )
    }
}

@Composable
private fun SkipSecondsListItem(
    headline: String,
    supporting: String,
    seconds: Int,
    onSelect: (Int) -> Unit,
) {
    val labels =
        AppSettings.SKIP_SECONDS_OPTIONS.associateWith {
            stringResource(
                R.string.preferences_skip_seconds,
                it,
            )
        }
    val descriptions =
        AppSettings.SKIP_SECONDS_OPTIONS.associateWith {
            pluralStringResource(
                R.plurals.preferences_skip_seconds_desc,
                it,
                it,
            )
        }
    DropdownListItem(
        headline = headline,
        supporting = supporting,
        options = AppSettings.SKIP_SECONDS_OPTIONS,
        selected = seconds,
        onSelect = onSelect,
        label = { labels[it] ?: it.toString() },
        optionDescription = { descriptions[it] ?: it.toString() },
    )
}

@Composable
private fun PreferenceIcon(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
    )
}
