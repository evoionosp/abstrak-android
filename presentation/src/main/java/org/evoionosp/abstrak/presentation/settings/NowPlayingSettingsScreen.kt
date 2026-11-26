package org.evoionosp.abstrak.presentation.settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import org.evoionosp.abstrak.presentation.designsystem.component.list.SwitchListItem

/** The Now Playing settings page, opened from its row in Preferences. */
@Composable
fun NowPlayingSettingsRoute(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    viewModel: NowPlayingSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    NowPlayingSettingsScreen(
        state = state,
        onBackClick = onBackClick,
        onAction = viewModel::onAction,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
}

/**
 * Now Playing's progress bars (the whole-book bar under the cover, and whether the seek bar waves)
 * and how far its skip buttons jump, once [state] has loaded.
 */
@Composable
fun NowPlayingSettingsScreen(
    state: NowPlayingSettingsUiState?,
    onBackClick: () -> Unit,
    onAction: (NowPlayingSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    SettingsScaffold(
        title = stringResource(R.string.preferences_now_playing),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        state?.let { loaded ->
            item {
                ListGroup(title = stringResource(R.string.now_playing_settings_progress)) {
                    SwitchListItem(
                        headline = stringResource(R.string.preferences_now_playing_book_progress),
                        supporting = stringResource(R.string.preferences_now_playing_book_progress_desc),
                        checked = loaded.showBookProgress,
                        onCheckedChange = { onAction(NowPlayingSettingsAction.BookProgressChange(it)) },
                    )
                    GroupDivider()
                    SwitchListItem(
                        headline = stringResource(R.string.preferences_now_playing_wavy_seek_bar),
                        supporting = stringResource(R.string.preferences_now_playing_wavy_seek_bar_desc),
                        checked = loaded.useWavySeekBar,
                        onCheckedChange = { onAction(NowPlayingSettingsAction.WavySeekBarChange(it)) },
                    )
                }
            }
            item {
                ListGroup(title = stringResource(R.string.now_playing_settings_skip)) {
                    SkipSecondsListItem(
                        headline = stringResource(R.string.preferences_now_playing_skip_backward),
                        supporting = stringResource(R.string.preferences_now_playing_skip_backward_desc),
                        seconds = loaded.skipBackwardSeconds,
                        onSelect = { onAction(NowPlayingSettingsAction.SkipBackwardChange(it)) },
                    )
                    GroupDivider()
                    SkipSecondsListItem(
                        headline = stringResource(R.string.preferences_now_playing_skip_forward),
                        supporting = stringResource(R.string.preferences_now_playing_skip_forward_desc),
                        seconds = loaded.skipForwardSeconds,
                        onSelect = { onAction(NowPlayingSettingsAction.SkipForwardChange(it)) },
                    )
                }
            }
        }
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
