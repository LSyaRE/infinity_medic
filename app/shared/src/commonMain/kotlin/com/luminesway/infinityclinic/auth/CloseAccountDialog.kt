package com.luminesway.infinityclinic.auth

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.PasswordField
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Asks for the password before closing the account, and says what happens to the data: the account can be reopened
 * for a year, then it is erased; its clinics and patients are kept (R-31).
 * [onClosed] runs once the server has closed it; a wrong password stays here with its error.
 */
@Composable
fun CloseAccountDialog(session: AuthResponse, onDismiss: () -> Unit, onClosed: () -> Unit, onSessionExpired: () -> Unit) {
    val api = remember { AuthApi() }
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<org.jetbrains.compose.resources.StringResource?>(null) }
    var closing by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val confirm = {
        if (password.isNotEmpty() && !closing) {
            closing = true
            scope.launch {
                val result = api.closeAccount(session.token, password)
                closing = false
                when (result) {
                    is ApiResult.Ok -> onClosed()
                    ApiResult.Rejected -> { error = Res.string.account_delete_wrong_password; password = "" }
                    ApiResult.SessionExpired -> onSessionExpired()
                    else -> error = Res.string.account_delete_failed
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!closing) onDismiss() },
        title = { DialogTitle(stringResource(Res.string.account_delete_title)) },
        text = {
            Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(Res.string.account_delete_body, session.email))
                PasswordField(
                    value = password,
                    onValueChange = { password = it; error = null },
                    label = stringResource(Res.string.account_delete_password),
                    supportingText = error?.let { stringResource(it) }.orEmpty(),
                    isError = error != null,
                    modifier = Modifier.focusRequester(focus),
                )
            }
        },
        confirmButton = {
            LoadingButton(
                text = stringResource(Res.string.account_delete),
                loading = closing,
                onClick = confirm,
                enabled = password.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !closing) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
