package com.luminesway.infinityclinic.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import demo1.app.shared.generated.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    snackbar: SnackbarHostState,
    onAuthenticated: (AuthResponse) -> Unit,
    onBack: () -> Unit,
    api: AuthApi = remember { AuthApi() },
) {
    var isRegister by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<StringResource?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        validateCredentials(email, password)?.let {
            error = when (it) {
                CredentialsError.INVALID_EMAIL -> Res.string.error_invalid_email
                CredentialsError.PASSWORD_TOO_SHORT -> Res.string.error_password_too_short
            }
            return
        }
        error = null
        loading = true
        scope.launch {
            val result = if (isRegister) api.register(email, password) else api.login(email, password)
            loading = false
            when (result) {
                is AuthResult.Success -> onAuthenticated(result.session)
                AuthResult.InvalidCredentials -> error = Res.string.error_invalid_credentials
                AuthResult.EmailTaken -> error = Res.string.error_email_taken
                AuthResult.InvalidData -> error = Res.string.error_invalid_email
                AuthResult.NetworkError -> snackbar.showSnackbar(
                    getString(Res.string.error_server_unavailable),
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(Res.drawable.ic_arrow_back), stringResource(Res.string.action_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp).widthIn(max = 400.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(if (isRegister) Res.string.auth_register_title else Res.string.auth_login_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text(stringResource(Res.string.auth_email)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(Res.string.auth_password)) },
                supportingText = if (isRegister) {
                    { Text(stringResource(Res.string.auth_password_hint, MIN_PASSWORD_LENGTH)) }
                } else null,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Text(stringResource(it, MIN_PASSWORD_LENGTH), color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = ::submit, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text(stringResource(if (isRegister) Res.string.auth_register_action else Res.string.auth_login_action))
            }
            TextButton(onClick = { isRegister = !isRegister; error = null }) {
                Text(stringResource(if (isRegister) Res.string.auth_have_account else Res.string.auth_no_account))
            }
        }
    }
}
