package com.luminesway.infinityclinic.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.PasswordField
import com.luminesway.infinityclinic.ui.logoPainter
import com.luminesway.infinityclinic.resources.*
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
                AuthResult.TooManyAttempts -> error = Res.string.auth_too_many_attempts
                AuthResult.NetworkError -> snackbar.showSnackbar(
                    getString(Res.string.error_server_unavailable),
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
                AuthResult.ClientOutdated -> snackbar.showSnackbar(
                    getString(Res.string.client_outdated),
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Centered and capped at 400dp; scrolls when the window (or the on-screen keyboard) leaves no room.
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val viewport = maxHeight // read outside the scroll, where the height is still finite
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.heightIn(min = viewport).widthIn(max = 400.dp).fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // First screen of the app: the brand introduces it.
                    Image(logoPainter(), contentDescription = null, modifier = Modifier.size(72.dp))
                    Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(12.dp))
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
                    PasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = stringResource(Res.string.auth_password),
                        supportingText = if (isRegister) stringResource(Res.string.auth_password_hint, MIN_PASSWORD_LENGTH) else null,
                    )
                    error?.let {
                        Text(stringResource(it, MIN_PASSWORD_LENGTH), color = MaterialTheme.colorScheme.error)
                    }
                    LoadingButton(
                        text = stringResource(if (isRegister) Res.string.auth_register_action else Res.string.auth_login_action),
                        loading = loading,
                        onClick = ::submit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { isRegister = !isRegister; error = null }) {
                        Text(stringResource(if (isRegister) Res.string.auth_have_account else Res.string.auth_no_account))
                    }
                }
            }
        }
    }
}
