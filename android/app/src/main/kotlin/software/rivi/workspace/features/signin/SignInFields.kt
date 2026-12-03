package software.rivi.workspace.features.signin

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import software.rivi.workspace.kit.auth.SecondFactor

/** No capitals and no corrections: addresses, passwords and codes are typed as they are. */
private fun keys(type: KeyboardType, action: ImeAction) =
    KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = type, imeAction = action)

/** The first step's fields: the workspace's address, the person's address and the password. */
@Composable
fun CredentialFields(model: SignInModel, onSubmit: () -> Unit) {
    val address = remember { FocusRequester() }
    val email = remember { FocusRequester() }
    val password = remember { FocusRequester() }
    var showingPassword by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { (if (model.address.text.isEmpty()) address else email).requestFocus() }

    OutlinedTextField(
        state = model.address,
        label = { Text("Workspace address") },
        placeholder = { Text("workspace.example.com") },
        supportingText = { Text("The address you open your workspace at in a browser.") },
        lineLimits = TextFieldLineLimits.SingleLine,
        enabled = !model.busy,
        keyboardOptions = keys(KeyboardType.Uri, ImeAction.Next),
        onKeyboardAction = KeyboardActionHandler { email.requestFocus() },
        modifier = Modifier.fillMaxWidth().focusRequester(address),
    )
    OutlinedTextField(
        state = model.email,
        label = { Text("Email") },
        placeholder = { Text("you@example.com") },
        lineLimits = TextFieldLineLimits.SingleLine,
        enabled = !model.busy,
        keyboardOptions = keys(KeyboardType.Email, ImeAction.Next),
        onKeyboardAction = KeyboardActionHandler { password.requestFocus() },
        modifier =
            Modifier.fillMaxWidth().focusRequester(email).semantics { contentType = ContentType.Username + ContentType.EmailAddress },
    )
    OutlinedSecureTextField(
        state = model.password,
        label = { Text("Password") },
        enabled = !model.busy,
        textObfuscationMode = if (showingPassword) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        trailingIcon = {
            IconButton(onClick = { showingPassword = !showingPassword }) {
                Icon(
                    if (showingPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (showingPassword) "Hide password" else "Show password",
                )
            }
        },
        keyboardOptions = keys(KeyboardType.Password, ImeAction.Go),
        onKeyboardAction = KeyboardActionHandler { onSubmit() },
        modifier = Modifier.fillMaxWidth().focusRequester(password).semantics { contentType = ContentType.Password },
    )
}

/** The second step: where the code comes from, and the code. */
@Composable
fun CodeFields(model: SignInModel, onSubmit: () -> Unit) {
    val code = remember { FocusRequester() }
    LaunchedEffect(Unit) { code.requestFocus() }
    val authenticator = model.factor == SecondFactor.Authenticator
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf(SecondFactor.Authenticator to "Authenticator", SecondFactor.BackupCode to "Backup code")
            .forEachIndexed { index, (factor, label) ->
                SegmentedButton(
                    selected = model.factor == factor,
                    onClick = { model.factor = factor },
                    shape = SegmentedButtonDefaults.itemShape(index, 2),
                    enabled = !model.busy,
                ) { Text(label) }
            }
    }
    OutlinedTextField(
        state = model.code,
        label = { Text(if (authenticator) "Six-digit code" else "Backup code") },
        placeholder = { Text(if (authenticator) "123456" else "Backup code") },
        lineLimits = TextFieldLineLimits.SingleLine,
        enabled = !model.busy,
        keyboardOptions = keys(if (authenticator) KeyboardType.NumberPassword else KeyboardType.Ascii, ImeAction.Go),
        onKeyboardAction = KeyboardActionHandler { onSubmit() },
        modifier = Modifier.fillMaxWidth().focusRequester(code).semantics { contentType = ContentType.SmsOtpCode },
    )
}
