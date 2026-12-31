package org.evoionosp.abstrak.presentation.auth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.button.LoadingButton
import org.evoionosp.abstrak.presentation.designsystem.component.card.TonalCard
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakShapes
import org.evoionosp.abstrak.presentation.designsystem.theme.AbstrakSpacing
import org.evoionosp.abstrak.presentation.ui.form.formButtons
import org.evoionosp.abstrak.presentation.ui.form.formField
import org.evoionosp.abstrak.presentation.ui.form.formInView

@Composable
fun CredentialsCard(
    username: String,
    password: String,
    isSigningIn: Boolean,
    onAction: (AuthAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    TonalCard(
        modifier = modifier.fillMaxWidth().formInView(keyboard = WindowInsets.ime),
        shadowElevation = 3.dp,
        contentPadding = PaddingValues(AbstrakSpacing.content),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.auth_credentials_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        OutlinedTextField(
            value = username,
            onValueChange = { onAction(AuthAction.UsernameChange(it)) },
            modifier = Modifier.fillMaxWidth().formField(),
            label = { Text(stringResource(R.string.username_label)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
            shape = AbstrakShapes.field,
        )
        OutlinedTextField(
            value = password,
            onValueChange = { onAction(AuthAction.PasswordChange(it)) },
            modifier = Modifier.fillMaxWidth().formField(),
            label = { Text(stringResource(R.string.password_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
            keyboardActions =
                KeyboardActions(
                    onDone = {
                        keyboardController?.hide()
                        if (!isSigningIn) onAction(AuthAction.Login)
                    },
                ),
            shape = AbstrakShapes.field,
        )
        LoadingButton(
            text = stringResource(R.string.login_button),
            loadingText = stringResource(R.string.logging_in),
            isLoading = isSigningIn,
            onClick = {
                keyboardController?.hide()
                onAction(AuthAction.Login)
            },
            enabled = !isSigningIn,
            modifier = Modifier.fillMaxWidth().formButtons(),
        )
    }
}
