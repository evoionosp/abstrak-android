package org.evoionosp.abstrak.presentation.settings
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListItemChevron
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet
import org.evoionosp.abstrak.presentation.ui.catalog.LocalCatalogAvailability
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncStatusModel
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncTone
import org.evoionosp.abstrak.presentation.ui.sync.SyncIndicator
import org.evoionosp.abstrak.presentation.ui.sync.containerColors
import org.evoionosp.abstrak.presentation.ui.sync.icon
import org.evoionosp.abstrak.presentation.ui.sync.librarySyncStatusModel
import org.evoionosp.abstrak.presentation.ui.sync.text
import org.evoionosp.abstrak.presentation.ui.time.rememberCurrentTimeMillis

@Composable
fun ProfileSheetRoute(
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenPreferences: () -> Unit,
    viewModel: ProfileSheetViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ProfileSheet(
        state = state,
        nowMillis = rememberCurrentTimeMillis(),
        onDismiss = onDismiss,
        onOpenProfile = onOpenProfile,
        onOpenPreferences = onOpenPreferences,
        onOfflineModeChange = viewModel::setOfflineMode,
    )
}

/** What the profile button opens: the account and the settings, then the library's last sync and offline mode. */
@Composable
fun ProfileSheet(
    state: ProfileSheetUiState,
    nowMillis: Long,
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenPreferences: () -> Unit,
    onOfflineModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    AbstrakBottomSheet(
        onDismiss = onDismiss,
        title = null,
        modifier = modifier,
        skipPartiallyExpanded = true,
        contentPadding = ProfileSheetDefaults.ContentPadding,
        scrollable = true,
    ) {
        AccountRows(account = state.account, onOpenProfile = onOpenProfile, onOpenPreferences = onOpenPreferences)
        SyncRows(
            sync = librarySyncStatusModel(state.syncIndicator, LocalCatalogAvailability.current, nowMillis),
            lastSyncedAtMillis = (state.syncIndicator as? SyncIndicator.Known)?.status?.lastSyncedAtMillis,
            isOfflineMode = state.isOfflineMode,
            onOfflineModeChange = onOfflineModeChange,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountRows(
    account: ProfileUiState?,
    onOpenProfile: () -> Unit,
    onOpenPreferences: () -> Unit,
) {
    val count = if (account != null) 2 else 1
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (account != null) {
            SegmentedListItem(
                onClick = onOpenProfile,
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = count),
                leadingContent = { RowIcon(Icons.Rounded.Person) },
                trailingContent = { ListItemChevron() },
                supportingContent = { Text(text = account.serverUrl, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                content = { Text(account.username) },
            )
        }
        SegmentedListItem(
            onClick = onOpenPreferences,
            shapes = ListItemDefaults.segmentedShapes(index = count - 1, count = count),
            leadingContent = { RowIcon(Icons.Rounded.Settings) },
            trailingContent = { ListItemChevron() },
            content = { Text(stringResource(R.string.preferences_title)) },
        )
    }
}

/** Offline mode's switch, under how the library's sync stands while there's one to speak of. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SyncRows(
    sync: LibrarySyncStatusModel?,
    lastSyncedAtMillis: Long?,
    isOfflineMode: Boolean,
    onOfflineModeChange: (Boolean) -> Unit,
) {
    val count = if (sync != null) 2 else 1
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (sync != null) {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = 0, count = count),
                leadingContent = { SyncToneIcon(tone = sync.tone) },
                supportingContent =
                    lastSyncedAtMillis?.let { millis ->
                        { Text(stringResource(R.string.library_sync_last_synced, formatSyncTime(millis))) }
                    },
                content = { Text(sync.text()) },
            )
        }
        SegmentedListItem(
            checked = isOfflineMode,
            onCheckedChange = onOfflineModeChange,
            shapes = ListItemDefaults.segmentedShapes(index = count - 1, count = count),
            leadingContent = { RowIcon(Icons.Rounded.WifiOff) },
            trailingContent = { Switch(checked = isOfflineMode, onCheckedChange = null) },
            supportingContent = { Text(stringResource(R.string.library_sync_offline_mode_desc)) },
            content = { Text(stringResource(R.string.library_sync_offline_mode)) },
        )
    }
}

/** As wide as the sync's icon in its circle, so the rows' text lines up. */
@Composable
private fun RowIcon(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        modifier = Modifier.padding(ProfileSheetDefaults.IconPadding).size(ProfileSheetDefaults.IconSize),
    )
}

@Composable
private fun SyncToneIcon(tone: LibrarySyncTone) {
    val (containerColor, contentColor) = tone.containerColors()
    Surface(shape = CircleShape, color = containerColor, contentColor = contentColor) { RowIcon(tone.icon) }
}

@Composable
private fun formatSyncTime(millis: Long): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        millis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )

private object ProfileSheetDefaults {
    val ContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)
    val IconSize = 24.dp
    val IconPadding = 8.dp
}
