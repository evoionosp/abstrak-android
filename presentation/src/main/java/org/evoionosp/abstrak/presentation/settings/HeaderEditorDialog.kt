package org.evoionosp.abstrak.presentation.settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import org.evoionosp.abstrak.domain.connection.model.ServerRequestHeader
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.form.FormDialog
import org.evoionosp.abstrak.presentation.ui.form.formField

internal sealed interface HeaderDialogState {
    data object Hidden : HeaderDialogState

    data object Add : HeaderDialogState

    data class Edit(
        val header: ServerRequestHeader,
    ) : HeaderDialogState
}

@Composable
internal fun HeaderEditorDialog(
    initial: ServerRequestHeader?,
    headers: List<ServerRequestHeader>,
    onDismiss: () -> Unit,
    onSave: (ServerRequestHeader) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var value by remember(initial) { mutableStateOf(initial?.value.orEmpty()) }
    // a field's error shows once it was typed in, or once a save was tried
    var nameEdited by remember(initial) { mutableStateOf(false) }
    var valueEdited by remember(initial) { mutableStateOf(false) }
    var saveTried by remember(initial) { mutableStateOf(false) }
    val cleaned = remember(name, value) { ServerRequestHeader(name, value).clean() }
    val duplicate =
        remember(cleaned.name, headers, initial) {
            headers.any { it.name == cleaned.name && it.id != initial?.id }
        }
    val nameError =
        when {
            cleaned.name.isEmpty() -> stringResource(R.string.server_connection_header_name_required)
            duplicate -> stringResource(R.string.server_connection_header_duplicate)
            else -> null
        }
    val valueError =
        if (cleaned.value.isEmpty()) {
            stringResource(R.string.server_connection_header_value_required)
        } else {
            null
        }
    val canSave = nameError == null && valueError == null
    val shownNameError = nameError?.takeIf { nameEdited || saveTried }
    val shownValueError = valueError?.takeIf { valueEdited || saveTried }
    val save = {
        if (canSave) {
            onSave(initial?.copy(name = name, value = value) ?: ServerRequestHeader(name, value))
        } else {
            saveTried = true
        }
    }
    FormDialog(
        title =
            stringResource(
                if (initial == null) {
                    R.string.server_connection_add_header
                } else {
                    R.string.server_connection_edit_header
                },
            ),
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = save, enabled = canSave) {
                Text(text = stringResource(R.string.server_connection_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel))
            }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                nameEdited = true
            },
            label = { Text(text = stringResource(R.string.server_connection_header_name)) },
            singleLine = true,
            isError = shownNameError != null,
            supportingText = shownNameError?.let { { Text(text = it) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().formField(),
        )
        OutlinedTextField(
            value = value,
            onValueChange = {
                value = it
                valueEdited = true
            },
            label = { Text(text = stringResource(R.string.server_connection_header_value)) },
            singleLine = true,
            isError = shownValueError != null,
            supportingText = shownValueError?.let { { Text(text = it) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            modifier = Modifier.fillMaxWidth().formField(),
        )
    }
}
