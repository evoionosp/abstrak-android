package org.evoionosp.abstrak.presentation.settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.dialog.ConfirmDialog
import org.evoionosp.abstrak.presentation.designsystem.component.header.CollapsingTitleScaffold
import org.evoionosp.abstrak.presentation.designsystem.component.list.AbstrakListItem
import org.evoionosp.abstrak.presentation.designsystem.component.list.AbstrakListItemDefaults
import org.evoionosp.abstrak.presentation.designsystem.component.list.ListGroup
import org.evoionosp.abstrak.presentation.designsystem.component.list.NavigationListItem
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents

@Composable
fun ProfileRoute(
    onBackClick: () -> Unit,
    onLoggedOut: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isLoggingOut by viewModel.isLoggingOut.collectAsStateWithLifecycle()
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    ObserveAsEvents(viewModel.loggedOut) {
        showLogoutDialog = false
        onLoggedOut()
    }
    ProfileScreen(
        state = state,
        onBackClick = onBackClick,
        onLogoutClick = { showLogoutDialog = true },
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    )
    if (showLogoutDialog) {
        ConfirmDialog(
            title = stringResource(R.string.logout_confirm_title),
            message = stringResource(R.string.logout_confirm_message),
            confirmLabel = stringResource(R.string.preferences_logout),
            onConfirm = viewModel::logout,
            onDismiss = { showLogoutDialog = false },
            destructive = true,
            inProgress = isLoggingOut,
        )
    }
}

@Composable
fun ProfileScreen(
    state: ProfileUiState?,
    onBackClick: () -> Unit,
    onLogoutClick: () -> Unit,
    modifier: Modifier = Modifier,
    miniTrailPadding: Dp = 0.dp,
) {
    CollapsingTitleScaffold(
        title = stringResource(R.string.profile_title),
        onBack = onBackClick,
        modifier = modifier,
        miniTrailPadding = miniTrailPadding,
    ) {
        state?.let { profile ->
            item {
                ListGroup(title = stringResource(R.string.profile_account)) {
                    AbstrakListItem(headline = stringResource(R.string.profile_username), supporting = profile.username)
                }
            }
            item {
                ListGroup(title = stringResource(R.string.profile_server)) {
                    AbstrakListItem(
                        headline = stringResource(R.string.profile_server_url),
                        supporting = profile.serverUrl,
                    )
                }
            }
        }
        item {
            val onErrorContainer = MaterialTheme.colorScheme.onErrorContainer
            ListGroup(
                title = null,
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ) {
                NavigationListItem(
                    headline = stringResource(R.string.preferences_logout),
                    supporting = stringResource(R.string.preferences_logout_summary),
                    onClick = onLogoutClick,
                    leading = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            tint = onErrorContainer,
                        )
                    },
                    trailing = null,
                    colors =
                        AbstrakListItemDefaults.colors(
                            headlineColor = onErrorContainer,
                            supportingColor = onErrorContainer.copy(alpha = 0.8f),
                        ),
                )
            }
        }
    }
}
