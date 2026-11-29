package org.evoionosp.abstrak.presentation.ui.sync
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet

/**
 * The library's sync status in full, and the switch to use the app offline, as a Material 3
 * Expressive segmented list.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibrarySyncSheet(
    model: LibrarySyncStatusModel,
    lastSyncedAtMillis: Long?,
    isOfflineMode: Boolean,
    onOfflineModeChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AbstrakBottomSheet(
        onDismiss = onDismiss,
        title = null,
        contentPadding = LibrarySyncSheetDefaults.ContentPadding,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SegmentedListItem(
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
            leadingContent = { SyncToneIcon(tone = model.tone) },
            supportingContent =
                lastSyncedAtMillis?.let { millis ->
                    { Text(stringResource(R.string.library_sync_last_synced, formatSyncTime(millis))) }
                },
            content = { Text(model.text()) },
        )
        SegmentedListItem(
            checked = isOfflineMode,
            onCheckedChange = onOfflineModeChange,
            shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
            leadingContent = {
                Icon(
                    imageVector = Icons.Rounded.WifiOff,
                    contentDescription = null,
                    modifier = Modifier.padding(8.dp),
                )
            },
            trailingContent = { Switch(checked = isOfflineMode, onCheckedChange = null) },
            supportingContent = { Text(stringResource(R.string.library_sync_offline_mode_desc)) },
            content = { Text(stringResource(R.string.library_sync_offline_mode)) },
        )
    }
}

@Composable
private fun SyncToneIcon(tone: LibrarySyncTone) {
    val (containerColor, contentColor) = tone.containerColors()
    Surface(shape = CircleShape, color = containerColor, contentColor = contentColor) {
        Icon(
            imageVector = tone.icon,
            contentDescription = null,
            modifier = Modifier.padding(8.dp).size(24.dp),
        )
    }
}

@Composable
private fun formatSyncTime(millis: Long): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        millis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )

object LibrarySyncSheetDefaults {
    val ContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)
}
