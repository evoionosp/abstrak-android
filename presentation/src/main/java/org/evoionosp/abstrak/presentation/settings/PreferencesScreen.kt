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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.presentation.R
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
    val searchAllLibraries by viewModel.searchAllLibraries.collectAsStateWithLifecycle()
    PreferencesScreen(
        searchAllLibraries = searchAllLibraries,
        onBackClick = onBackClick,
        onOpenAppearance = onOpenAppearance,
        onOpenServerConnection = onOpenServerConnection,
        onOpenStorageDownloads = onOpenStorageDownloads,
        onSearchAllLibrariesChange = viewModel::onSearchAllLibrariesChange,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
}

@Composable
fun PreferencesScreen(
    searchAllLibraries: Boolean?,
    onBackClick: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenServerConnection: () -> Unit,
    onOpenStorageDownloads: () -> Unit,
    onSearchAllLibrariesChange: (Boolean) -> Unit,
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
                    onClick = onOpenAppearance,
                    leading = { PreferenceIcon(Icons.Rounded.Palette) },
                )
                GroupDivider()
                NavigationListItem(
                    headline = stringResource(R.string.preferences_server_connection),
                    supporting = stringResource(R.string.preferences_server_connection_summary),
                    onClick = onOpenServerConnection,
                    leading = { PreferenceIcon(Icons.Rounded.Dns) },
                )
                GroupDivider()
                NavigationListItem(
                    headline = stringResource(R.string.preferences_storage_downloads),
                    supporting = stringResource(R.string.preferences_storage_downloads_summary),
                    onClick = onOpenStorageDownloads,
                    leading = { PreferenceIcon(Icons.Rounded.Download) },
                )
            }
        }
        searchAllLibraries?.let { allLibraries ->
            item {
                ListGroup(title = stringResource(R.string.preferences_search)) {
                    SwitchListItem(
                        headline = stringResource(R.string.preferences_search_all_libraries),
                        supporting = stringResource(R.string.preferences_search_all_libraries_desc),
                        checked = allLibraries,
                        onCheckedChange = onSearchAllLibrariesChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreferenceIcon(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
    )
}
