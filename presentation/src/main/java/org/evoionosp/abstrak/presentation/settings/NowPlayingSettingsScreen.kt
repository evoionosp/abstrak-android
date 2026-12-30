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
import org.evoionosp.abstrak.presentation.designsystem.component.header.CollapsingTitleScaffold
import org.evoionosp.abstrak.presentation.designsystem.component.list.DropdownListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.GroupDivider
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup
import org.evoionosp.abstrak.presentation.designsystem.component.list.SwitchListItem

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

@Composable
fun NowPlayingSettingsScreen(
    state: NowPlayingSettingsUiState?,
    onBackClick: () -> Unit,
    onAction: (NowPlayingSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    CollapsingTitleScaffold(
        title = stringResource(R.string.preferences_playback),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        state?.let { loaded ->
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
                    GroupDivider()
                    SwitchListItem(
                        headline = stringResource(R.string.preferences_media_buttons_skip_chapters),
                        supporting = stringResource(R.string.preferences_media_buttons_skip_chapters_desc),
                        checked = loaded.mediaButtonsSkipChapters,
                        onCheckedChange = { onAction(NowPlayingSettingsAction.SkipChaptersChange(it)) },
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
