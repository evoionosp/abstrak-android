package org.evoionosp.abstrak.presentation.auth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.designsystem.theme.screenBackgroundBrush
import org.evoionosp.abstrak.presentation.ui.event.ObserveAsEvents
import org.evoionosp.abstrak.presentation.ui.localnetwork.openAppSettings
import org.evoionosp.abstrak.presentation.ui.localnetwork.rememberAndroidWouldAsk
import org.evoionosp.abstrak.presentation.ui.localnetwork.rememberLocalNetworkAccessRequest

sealed interface AuthAction {
    data class ProtocolChange(
        val protocol: String,
    ) : AuthAction

    data class UrlChange(
        val url: String,
    ) : AuthAction

    data object CheckServer : AuthAction

    data object EditServer : AuthAction

    data class UsernameChange(
        val username: String,
    ) : AuthAction

    data class PasswordChange(
        val password: String,
    ) : AuthAction

    data object Login : AuthAction

    /** Asks Android for local network access again, by checking the server again. */
    data object AskForLocalNetworkAccess : AuthAction

    /** Opens the app's settings, where local network access is once Android won't ask for it. */
    data object OpenAppSettings : AuthAction
}

@Composable
fun AuthRoute(
    onOpenSettings: () -> Unit,
    onOpenServerConnection: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val askAndroid = rememberLocalNetworkAccessRequest(viewModel::onLocalNetworkAnswer)
    val androidWouldAsk = rememberAndroidWouldAsk()
    ObserveAsEvents(viewModel.localNetworkDialogs) { askAndroid() }
    ObserveAsEvents(viewModel.appSettingsRequests) { context.openAppSettings() }
    LifecycleResumeEffect(viewModel) {
        viewModel.onResumed(androidWouldAsk = androidWouldAsk())
        onPauseOrDispose { }
    }
    val openAppSettings = dropUnlessResumed { context.openAppSettings() }
    AuthScreen(
        state = state,
        onAction = { action ->
            when (action) {
                is AuthAction.ProtocolChange -> viewModel.onProtocolChange(action.protocol)
                is AuthAction.UrlChange -> viewModel.onBaseUrlChange(action.url)
                AuthAction.CheckServer -> viewModel.checkLoginSetup()
                AuthAction.EditServer -> viewModel.clearServerState()
                is AuthAction.UsernameChange -> viewModel.onUsernameChange(action.username)
                is AuthAction.PasswordChange -> viewModel.onPasswordChange(action.password)
                AuthAction.Login -> viewModel.login()
                AuthAction.AskForLocalNetworkAccess -> viewModel.checkLoginSetup()
                AuthAction.OpenAppSettings -> openAppSettings()
            }
        },
        onOpenSettings = onOpenSettings,
        onOpenServerConnection = onOpenServerConnection,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    state: AuthUiState,
    onAction: (AuthAction) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenServerConnection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.ime)
                .navigationBarsPadding()
                .background(screenBackgroundBrush())
                // so what scrolls into view isn't under the status bar
                .statusBarsPadding()
                .verticalScroll(rememberScrollState()),
    ) {
        TopAppBar(
            title = { Text(text = stringResource(R.string.auth_app_title)) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            actions = {
                FilledTonalIconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.auth_settings_icon_desc),
                    )
                }
            },
        )
        Column(
            modifier = Modifier.padding(horizontal = AbstrakSpacing.content, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(AbstrakSpacing.item),
        ) {
            WelcomeHeader()
            val server = state.server
            if (server is ServerStep.Checked) {
                ServerStatusCard(server = server, onClick = { onAction(AuthAction.EditServer) })
                CredentialsCard(
                    username = state.username,
                    password = state.password,
                    isSigningIn = server.isSigningIn,
                    onAction = onAction,
                )
            } else {
                ConnectToServerCard(state = state, onAction = onAction)
                if (server is ServerStep.LocalNetworkDenied) {
                    LocalNetworkCard(androidWillAsk = server.androidWillAsk, onAction = onAction)
                } else {
                    Text(
                        text = stringResource(R.string.auth_server_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                TextButton(
                    onClick = onOpenServerConnection,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.auth_trouble_connecting),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
