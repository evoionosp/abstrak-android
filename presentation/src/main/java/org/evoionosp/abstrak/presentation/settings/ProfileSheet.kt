package org.evoionosp.abstrak.presentation.settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.list.GroupDivider
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup
import org.evoionosp.abstrak.presentation.designsystem.component.list.NavigationListItem
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet

/** The sheet the Home and Library profile button opens. */
@Composable
fun ProfileSheetRoute(
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenPreferences: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ProfileSheet(
        state = state,
        onDismiss = onDismiss,
        onOpenProfile = onOpenProfile,
        onOpenPreferences = onOpenPreferences,
    )
}

/**
 * Two rows: the account (its username over its server's address), which opens the Profile page,
 * and Preferences.
 */
@Composable
fun ProfileSheet(
    state: ProfileUiState,
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenPreferences: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AbstrakBottomSheet(onDismiss = onDismiss, title = null, modifier = modifier) {
        ListGroup(title = null) {
            NavigationListItem(
                headline = state.username,
                supporting = state.serverUrl,
                supportingMaxLines = 1,
                onClick = onOpenProfile,
                leading = { SheetRowIcon(Icons.Rounded.Person) },
            )
            GroupDivider()
            NavigationListItem(
                headline = stringResource(R.string.preferences_title),
                onClick = onOpenPreferences,
                leading = { SheetRowIcon(Icons.Rounded.Settings) },
            )
        }
    }
}

@Composable
private fun SheetRowIcon(imageVector: ImageVector) {
    Icon(
        imageVector = imageVector,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
    )
}
