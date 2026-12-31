package org.evoionosp.abstrak.presentation.auth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard

/**
 * Why the check stopped: the server is on the local network, and Android turned down local network access. Asks
 * again, or, once Android won't, opens the app's settings.
 */
@Composable
fun LocalNetworkCard(
    androidWillAsk: Boolean,
    onAction: (AuthAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    TonalCard(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                imageVector = Icons.Rounded.Lan,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.local_network_needed),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (!androidWillAsk) {
            Text(
                text = stringResource(R.string.local_network_settings_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val label = if (androidWillAsk) R.string.local_network_ask_again else R.string.local_network_open_settings
        FilledTonalButton(
            onClick = {
                onAction(
                    if (androidWillAsk) AuthAction.AskForLocalNetworkAccess else AuthAction.OpenAppSettings,
                )
            },
            modifier = Modifier.align(Alignment.End),
        ) {
            Text(text = stringResource(label))
        }
    }
}
