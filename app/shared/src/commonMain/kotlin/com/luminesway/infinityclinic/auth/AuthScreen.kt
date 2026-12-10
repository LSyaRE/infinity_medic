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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MfaCodeField
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource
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
    // H12: which fields [error] is about, drawn in the error color.
    var errorFields by remember { mutableStateOf(LoginField.entries.toSet()) }
    var loading by remember { mutableStateOf(false) }
    // F4, R-24: right password and the account has a second factor; the code step replaces the form.
    var mfa by remember { mutableStateOf<AuthResult.MfaRequired?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun showServerProblem(message: StringResource) =
        snackbar.showSnackbar(getString(message), withDismissAction = true, duration = SnackbarDuration.Long)

    fun submit() {
        if (loading) return
        validateCredentials(email, password)?.let {
            error = when (it) {
                CredentialsError.INVALID_EMAIL -> Res.string.error_invalid_email
                CredentialsError.PASSWORD_TOO_SHORT -> Res.string.error_password_too_short
            }
            errorFields = setOf(if (it == CredentialsError.INVALID_EMAIL) LoginField.EMAIL else LoginField.PASSWORD)
            return
        }
        error = null
        loading = true
        scope.launch {
            val result = if (isRegister) api.register(email, password) else api.login(email, password)
            loading = false
            when (result) {
                is AuthResult.Success -> onAuthenticated(result.session)
                AuthResult.InvalidCredentials -> { error = Res.string.error_invalid_credentials; errorFields = LoginField.entries.toSet() }
                AuthResult.EmailTaken -> { error = Res.string.error_email_taken; errorFields = setOf(LoginField.EMAIL) }
                AuthResult.InvalidData -> { error = Res.string.error_invalid_email; errorFields = setOf(LoginField.EMAIL) }
                AuthResult.TooManyAttempts -> error = Res.string.auth_too_many_attempts
                AuthResult.NetworkError -> showServerProblem(Res.string.error_server_unavailable)
                AuthResult.ClientOutdated -> showServerProblem(Res.string.client_outdated)
                is AuthResult.MfaRequired -> { mfa = result; password = "" }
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
                    val step = mfa
                    if (step != null) {
                        MfaStep(
                            step = step,
                            api = api,
                            onAuthenticated = onAuthenticated,
                            onBack = { why -> mfa = null; error = why; errorFields = emptySet() },
                            onServerProblem = { scope.launch { showServerProblem(it) } },
                        )
                        return@Column
                    }
                    Text(
                        stringResource(if (isRegister) Res.string.auth_register_title else Res.string.auth_login_title),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    // H12: the form starts on the e-mail; Next goes to the password, Done (Enter) signs in.
                    val emailFocus = remember { FocusRequester() }
                    val passwordFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { emailFocus.requestFocus() }
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text(stringResource(Res.string.auth_email)) },
                        singleLine = true,
                        isError = error != null && LoginField.EMAIL in errorFields,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { passwordFocus.requestFocus() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(emailFocus),
                    )
                    PasswordField(
                        value = password,
                        onValueChange = { password = it },
                        label = stringResource(Res.string.auth_password),
                        supportingText = if (isRegister) stringResource(Res.string.auth_password_hint, MIN_PASSWORD_LENGTH) else null,
                        isError = error != null && LoginField.PASSWORD in errorFields,
                        onDone = ::submit,
                        modifier = Modifier.focusRequester(passwordFocus),
                    )
                    error?.let {
                        // Announced when it appears, and next to the fields it marks.
                        Text(
                            stringResource(it, MIN_PASSWORD_LENGTH), color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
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

/** H12: the sign-in fields an error points at. */
private enum class LoginField { EMAIL, PASSWORD }

/** How many wrong codes and how long the server keeps a sign-in challenge (F4): past either, back to the password. */
private const val CHALLENGE_TRIES = 5
private val CHALLENGE_TTL = 5.minutes

/**
 * The second step of sign-in (F4, R-24): the app's six digits, sent on the sixth, or a recovery code. The server
 * answers the same 401 to a wrong code and a dead challenge, so the step counts tries and time itself to tell them
 * apart; [onBack] returns to the password, with why (the challenge is surely gone, or the server answered something
 * this step can't use) or null when the user went back.
 */
@Composable
private fun ColumnScope.MfaStep(
    step: AuthResult.MfaRequired,
    api: AuthApi,
    onAuthenticated: (AuthResponse) -> Unit,
    onBack: (why: StringResource?) -> Unit,
    onServerProblem: (StringResource) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    var recovery by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<StringResource?>(null) }
    var loading by remember { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    val started = remember(step) { TimeSource.Monotonic.markNow() }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (loading || !canSubmitMfaCode(code)) return
        loading = true
        scope.launch {
            val result = api.verifyMfa(step.challenge, code)
            loading = false
            when (result) {
                is AuthResult.Success -> onAuthenticated(result.session)
                AuthResult.InvalidCredentials, AuthResult.InvalidData -> {
                    tries++
                    if (tries >= CHALLENGE_TRIES || started.elapsedNow() > CHALLENGE_TTL) onBack(Res.string.auth_mfa_expired)
                    else { error = Res.string.auth_mfa_wrong; code = "" }
                }
                AuthResult.TooManyAttempts -> error = Res.string.auth_too_many_attempts
                AuthResult.ClientOutdated -> onServerProblem(Res.string.client_outdated)
                AuthResult.NetworkError -> onServerProblem(Res.string.error_server_unavailable)
                // H12: /auth/mfa never answers these; if a server does, the challenge is no use: start again.
                AuthResult.EmailTaken, is AuthResult.MfaRequired -> onBack(Res.string.auth_mfa_restart)
            }
        }
    }

    Text(stringResource(Res.string.auth_mfa_title), style = MaterialTheme.typography.headlineMedium)
    Text(
        stringResource(if (recovery) Res.string.auth_mfa_body_recovery else Res.string.auth_mfa_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    MfaCodeField(
        value = code,
        onValueChange = { code = it; error = null },
        onComplete = ::submit,
        acceptsRecovery = recovery,
        supportingText = error?.let { stringResource(it) },
        isError = error != null,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    LoadingButton(
        text = stringResource(Res.string.auth_mfa_verify),
        loading = loading,
        onClick = ::submit,
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(onClick = { recovery = !recovery; code = ""; error = null }) {
        Text(stringResource(if (recovery) Res.string.auth_mfa_use_app else Res.string.auth_mfa_use_recovery))
    }
    TextButton(onClick = { onBack(null) }) { Text(stringResource(Res.string.action_back)) }
}
