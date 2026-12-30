package org.evoionosp.abstrak.presentation.settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString

@Composable
internal fun SettingsIntro(
    text: String,
    modifier: Modifier = Modifier,
) {
    SettingsIntro(text = AnnotatedString(text), modifier = modifier)
}

@Composable
internal fun SettingsIntro(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
