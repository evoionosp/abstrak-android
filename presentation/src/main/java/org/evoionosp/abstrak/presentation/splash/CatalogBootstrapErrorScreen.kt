package org.evoionosp.abstrak.presentation.splash
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.domain.library.model.CatalogError
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.button.LoadingButton
import org.evoionosp.abstrak.presentation.designsystem.component.dialog.ConfirmDialog

/** The startup error, whose Log out asks first, as Profile's does. */
@Composable
fun CatalogBootstrapErrorRoute(
    error: CatalogError,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    isOfflineMode: Boolean = false,
    onTurnOffOfflineMode: () -> Unit = {},
    isLoadingCatalog: Boolean = false,
    isLoggingOut: Boolean = false,
) {
    var showLogoutDialog by rememberSaveable { mutableStateOf(false) }
    CatalogBootstrapErrorScreen(
        error = error,
        onRetry = onRetry,
        onLogout = { showLogoutDialog = true },
        modifier = modifier,
        isOfflineMode = isOfflineMode,
        onTurnOffOfflineMode = onTurnOffOfflineMode,
        isLoadingCatalog = isLoadingCatalog,
        isLoggingOut = isLoggingOut,
    )
    if (showLogoutDialog) {
        ConfirmDialog(
            title = stringResource(R.string.logout_confirm_title),
            message = stringResource(R.string.logout_confirm_message),
            confirmLabel = stringResource(R.string.preferences_logout),
            onConfirm = onLogout,
            onDismiss = { showLogoutDialog = false },
            destructive = true,
            inProgress = isLoggingOut,
        )
    }
}

/** [isLoadingCatalog] and [isLoggingOut] say which action runs: until it's done, the buttons wait. */
@Composable
fun CatalogBootstrapErrorScreen(
    error: CatalogError,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    isOfflineMode: Boolean = false,
    onTurnOffOfflineMode: () -> Unit = {},
    isLoadingCatalog: Boolean = false,
    isLoggingOut: Boolean = false,
) {
    val idle = !isLoadingCatalog && !isLoggingOut
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.startup_catalog_error_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.startup_catalog_error_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                // offline mode turns every request into a network error; saying so shows the way out
                text =
                    stringResource(
                        if (isOfflineMode) R.string.startup_catalog_offline_mode else error.toMessageResId(),
                    ),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        LoadingButton(
            text = stringResource(if (isOfflineMode) R.string.startup_turn_off_offline_mode else R.string.retry),
            isLoading = isLoadingCatalog,
            onClick = if (isOfflineMode) onTurnOffOfflineMode else onRetry,
            modifier = Modifier.fillMaxWidth(),
            loadingText = stringResource(R.string.loading),
            enabled = idle,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton(onClick = onLogout, enabled = idle) {
                Text(text = stringResource(R.string.preferences_logout))
            }
        }
    }
}

@StringRes
private fun CatalogError.toMessageResId(): Int =
    when (this) {
        CatalogError.AUTH -> R.string.error_login_failed
        CatalogError.NETWORK -> R.string.error_server_unreachable
        CatalogError.LOCAL_NETWORK_ACCESS -> R.string.local_network_needed
        CatalogError.CONNECTIVITY_UNAVAILABLE -> R.string.error_network
        CatalogError.NO_AUDIOBOOK_LIBRARIES -> R.string.home_no_libraries
        CatalogError.NOT_FOUND -> R.string.error_unknown
        CatalogError.SUPERSEDED, CatalogError.UNKNOWN -> R.string.error_unknown
    }
