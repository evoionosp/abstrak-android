package org.evoionosp.abstrak.presentation.auth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes

@Composable
fun ServerStatusCard(
    state: AuthUiState,
    onClick: () -> Unit,
) {
    state.serverStatus?.let { status ->
        TonalCard(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            // the server can't change under a sign-in
            enabled = !state.isLoggingIn,
            onClickLabel = stringResource(R.string.auth_change_server),
            shape = AbstrakShapes.card,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // at most two lines; a tap opens the whole address for editing
            Text(
                text = state.protocol + state.baseUrl,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    stringResource(
                        R.string.server_label,
                        status.app,
                        status.serverVersion,
                    ),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(R.string.language_label, status.language),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status.authLoginCustomMessage.isNotBlank()) {
                Text(
                    text = AnnotatedString.fromHtml(status.authLoginCustomMessage),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
