package org.evoionosp.abstrak.presentation.settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.header.CollapsingTitleScaffold
import org.evoionosp.abstrak.presentation.designsystem.component.list.GroupDivider
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup
import org.evoionosp.abstrak.presentation.designsystem.component.list.NavigationListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.SwitchListItem
import org.evoionosp.abstrak.presentation.settings.components.AboutListItem
import org.evoionosp.abstrak.presentation.ui.link.openIfAble

@Composable
fun PreferencesRoute(
    onBackClick: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenServerConnection: () -> Unit,
    onOpenStorageDownloads: () -> Unit,
    onOpenReportBug: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    viewModel: PreferencesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val openPrivacyPolicy = dropUnlessResumed { uriHandler.openIfAble(PRIVACY_POLICY_URL) }
    PreferencesScreen(
        state = state,
        onBackClick = onBackClick,
        onAction = { action ->
            when (action) {
                PreferencesAction.OpenAppearance -> onOpenAppearance()
                PreferencesAction.OpenNowPlaying -> onOpenNowPlaying()
                PreferencesAction.OpenServerConnection -> onOpenServerConnection()
                PreferencesAction.OpenStorageDownloads -> onOpenStorageDownloads()
                PreferencesAction.OpenReportBug -> onOpenReportBug()
                PreferencesAction.OpenPrivacyPolicy -> openPrivacyPolicy()
                is PreferencesAction.SearchAllLibrariesChange -> viewModel.onAction(action)
            }
        },
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
}

@Composable
fun PreferencesScreen(
    state: PreferencesUiState?,
    onBackClick: () -> Unit,
    onAction: (PreferencesAction) -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    CollapsingTitleScaffold(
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
                    headline = stringResource(R.string.preferences_playback),
                    supporting = stringResource(R.string.preferences_now_playing_summary),
                    onClick = { onAction(PreferencesAction.OpenNowPlaying) },
                    leading = { PreferenceIcon(Icons.Rounded.PlayCircle) },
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
            // with the settings, so it doesn't move down as the Search group comes in above it
            item {
                ListGroup(title = stringResource(R.string.preferences_about)) {
                    NavigationListItem(
                        headline = stringResource(R.string.preferences_report_bug),
                        supporting = stringResource(R.string.preferences_report_bug_summary),
                        onClick = { onAction(PreferencesAction.OpenReportBug) },
                        leading = { PreferenceIcon(Icons.Rounded.BugReport) },
                    )
                    GroupDivider()
                    NavigationListItem(
                        headline = stringResource(R.string.preferences_privacy_policy),
                        supporting = stringResource(R.string.preferences_privacy_policy_summary),
                        onClick = { onAction(PreferencesAction.OpenPrivacyPolicy) },
                        leading = { PreferenceIcon(Icons.Rounded.PrivacyTip) },
                        trailing = { OpensInBrowserIcon() },
                    )
                    GroupDivider()
                    AboutListItem(leading = { PreferenceIcon(Icons.Rounded.Info) })
                }
            }
        }
    }
}

/** Google Play requires a link to it in the app. The page is `PRIVACY.md`, as the last release has it. */
internal const val PRIVACY_POLICY_URL = "https://github.com/evoionosp/abstrak-android/blob/master/PRIVACY.md"

/** In place of a page's chevron: the row leaves the app. */
@Composable
private fun OpensInBrowserIcon() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
