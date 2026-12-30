package org.evoionosp.abstrak.presentation.settings
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.button.DialogButtons
import org.evoionosp.abstrak.presentation.designsystem.component.sheet.AbstrakBottomSheet
import org.evoionosp.abstrak.presentation.ui.form.formField
import org.evoionosp.abstrak.presentation.ui.form.formInView

@Composable
internal fun UserAgentSheet(
    current: String,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = rememberTextFieldState(initialText = current)
    // a phone in landscape, with the keyboard up, leaves one row under the sheet's handle: the field takes one line,
    // scrolling sideways, closer to its outline, with Save beside it
    val oneRow = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    AbstrakBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.server_connection_user_agent),
        // opened half way, the field could sit under the keyboard, below the sheet's visible part
        skipPartiallyExpanded = true,
        scrollable = true,
    ) {
        Text(
            text = stringResource(R.string.server_connection_user_agent_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier.fillMaxWidth().formInView(keyboard = WindowInsets.ime),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val field: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(
                    state = draft,
                    label = { Text(text = stringResource(R.string.server_connection_user_agent)) },
                    lineLimits = if (oneRow) TextFieldLineLimits.SingleLine else UserAgentSheetDefaults.FieldLines,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    onKeyboardAction = { onSave(draft.text.toString()) },
                    contentPadding =
                        if (oneRow) {
                            val padding = UserAgentSheetDefaults.OneRowFieldPadding
                            OutlinedTextFieldDefaults.contentPadding(top = padding, bottom = padding)
                        } else {
                            OutlinedTextFieldDefaults.contentPadding()
                        },
                    modifier = modifier.formField(),
                )
            }
            val save: @Composable () -> Unit = {
                FilledTonalButton(onClick = { onSave(draft.text.toString()) }) {
                    Text(text = stringResource(R.string.server_connection_save))
                }
            }
            val reset: @Composable () -> Unit = {
                TextButton(onClick = onReset) {
                    Text(text = stringResource(R.string.server_connection_user_agent_reset))
                }
            }
            if (oneRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    field(Modifier.weight(1f))
                    save()
                }
                Box(modifier = Modifier.align(Alignment.End)) { reset() }
            } else {
                field(Modifier.fillMaxWidth())
                DialogButtons(
                    mainButton = save,
                    secondaryButton = reset,
                    spacing = 12.dp,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }
    }
}

internal object UserAgentSheetDefaults {
    val FieldLines = TextFieldLineLimits.MultiLine(minHeightInLines = 2, maxHeightInLines = 4)

    /** Above and below the field's line in landscape, a quarter of Material's, so it fits under the handle at 200 % text. */
    val OneRowFieldPadding = 4.dp
}
