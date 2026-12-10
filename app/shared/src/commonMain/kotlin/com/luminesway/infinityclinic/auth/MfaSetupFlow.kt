package com.luminesway.infinityclinic.auth

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import io.github.alexzhirkevich.qrose.options.QrBrush
import io.github.alexzhirkevich.qrose.options.solid
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.rememberFileSaver
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MfaCodeField
import com.luminesway.infinityclinic.ui.PasswordField
import com.luminesway.infinityclinic.ui.SettingRow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The Base32 secret in blocks of four, so it can be typed into the authenticator app by hand. */
internal fun groupedSecret(secret: String): String = secret.chunked(4).joinToString(" ")

/**
 * Enrolling the second factor (F4, R-24), in three steps: the secret for the authenticator app (scanned from its QR
 * code, typed in, or opened with its `otpauth://` link on a phone), the app's first code, then the ten recovery codes, shown once: finishing
 * needs a tick that they were saved. Used from the profile and by the clinic gate when a clinic requires it (D4).
 *
 * Enrolling ends the account's other sessions; this one stays. An account that already has it goes straight to [onDone].
 *
 * @param onDone runs after the recovery codes were saved (or if the account already had a second factor).
 * @param onSessionExpired runs if the server no longer knows [token].
 */
@Composable
fun MfaSetupFlow(token: String, onDone: () -> Unit, onSessionExpired: () -> Unit, modifier: Modifier = Modifier) {
    val api = remember { AuthApi() }
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf<MfaSetup?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<StringResource?>(null) }
    var enabling by remember { mutableStateOf(false) }
    var codes by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(attempt) {
        failed = false
        when (val result = api.setupMfa(token)) {
            is ApiResult.Ok -> setup = result.value
            ApiResult.Conflict -> onDone() // already enrolled, e.g. from another device
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }

    fun enable() {
        if (enabling || !canSubmitMfaCode(code)) return
        enabling = true
        scope.launch {
            val result = api.enableMfa(token, code)
            enabling = false
            when (result) {
                is ApiResult.Ok -> codes = result.value.codes
                ApiResult.Rejected -> { error = Res.string.auth_mfa_wrong; code = "" }
                ApiResult.SessionExpired -> onSessionExpired()
                else -> error = Res.string.mfa_failed
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val shown = codes
        val current = setup
        when {
            shown != null -> RecoveryCodesStep(shown, onDone)
            failed -> {
                Text(stringResource(Res.string.mfa_failed), color = MaterialTheme.colorScheme.error)
                Button(onClick = { attempt++ }) { Text(stringResource(Res.string.server_retry)) }
            }
            current == null -> CircularProgressIndicator()
            else -> {
                Text(stringResource(Res.string.mfa_setup_step_app), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.mfa_setup_app_body), style = MaterialTheme.typography.bodyMedium)
                OtpauthQr(current.otpauthUri)
                SecretWithCopy(current.secret)
                val uri = LocalUriHandler.current
                // Where no app handles otpauth:// (most desktops), the secret above is the way.
                TextButton(onClick = { runCatching { uri.openUri(current.otpauthUri) } }) { Text(stringResource(Res.string.mfa_setup_open_app)) }
                Text(stringResource(Res.string.mfa_setup_step_code), style = MaterialTheme.typography.titleSmall)
                MfaCodeField(
                    code, { code = it; error = null }, onComplete = ::enable,
                    supportingText = error?.let { stringResource(it) }, isError = error != null,
                )
                LoadingButton(stringResource(Res.string.mfa_enable), loading = enabling, onClick = ::enable, enabled = canSubmitMfaCode(code))
            }
        }
    }
}

/**
 * O5: the `otpauth://` URI as a QR code for the authenticator app to scan, ~200dp, dark modules in `onSurface` on
 * `surfaceContainerLowest` with a quiet zone around them, so it scans in light and dark themes. The URI carries the
 * secret: it is drawn, never logged.
 */
@Composable
private fun OtpauthQr(otpauthUri: String) {
    val colors = MaterialTheme.colorScheme
    val dark = QrBrush.solid(colors.onSurface)
    val painter = rememberQrCodePainter(otpauthUri, colors.onSurface) {
        colors { this.dark = dark; frame = dark; ball = dark }
    }
    val description = stringResource(Res.string.mfa_qr_description)
    Box(
        Modifier.background(colors.surfaceContainerLowest, MaterialTheme.shapes.medium)
            .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.medium)
            .padding(16.dp), // quiet zone: four modules or more at this size
    ) {
        Image(painter, contentDescription = description, modifier = Modifier.size(200.dp))
    }
}

/** The Base32 secret in groups of four, selectable, with «Copiar»; «Copiado» confirms it (announced politely). */
@Composable
private fun SecretWithCopy(secret: String) {
    @Suppress("DEPRECATION") // LocalClipboard needs a platform ClipEntry; plain text is all this copies
    val clipboard = LocalClipboardManager.current
    var copied by remember(secret) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SelectionContainer(Modifier.weight(1f, fill = false)) {
            Text(groupedSecret(secret), style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 1.5.sp))
        }
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = { clipboard.setText(AnnotatedString(secret)); copied = true }) {
            Text(stringResource(Res.string.mfa_secret_copy))
        }
        if (copied) {
            Text(
                stringResource(Res.string.mfa_secret_copied),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** The ten recovery codes, shown once: selectable, downloadable, and [onDone] only after ticking that they were saved. */
@Composable
private fun RecoveryCodesStep(codes: List<String>, onDone: () -> Unit) {
    var saved by remember { mutableStateOf(false) }
    val save = rememberFileSaver { }
    Text(stringResource(Res.string.mfa_codes_title), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(Res.string.mfa_codes_body), style = MaterialTheme.typography.bodyMedium)
    SelectionContainer {
        Text(codes.joinToString("\n"), style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
    }
    OutlinedButton(onClick = { save(codes.joinToString("\n", postfix = "\n").encodeToByteArray(), "infinity-clinic-recovery-codes.txt") }) {
        Text(stringResource(Res.string.mfa_codes_download))
    }
    CheckboxRow(saved, { saved = it }, stringResource(Res.string.mfa_codes_saved))
    Button(onClick = onDone, enabled = saved) { Text(stringResource(Res.string.mfa_done)) }
}

/**
 * Profile › Security: whether the account has a second factor, and enrolling, renewing the recovery codes or removing
 * it (both ask for password and a code). Only where the app talks to the central server: the desktop's local server
 * never asks for it, and its account there is enrolled from the web or the phone.
 * ponytail: desktop can't enroll the central account; add a "remote profile" call if desktop-only users appear.
 */
@Composable
internal fun MfaSection(token: String, notify: (String) -> Unit, onSessionExpired: () -> Unit) {
    val api = remember { AuthApi() }
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf<Boolean?>(null) }
    var reload by remember { mutableStateOf(0) }
    var dialog by remember { mutableStateOf<MfaDialog?>(null) }
    var codes by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(reload) {
        when (val me = api.me(token)) {
            is ApiResult.Ok -> enabled = me.value.mfaEnabled
            ApiResult.SessionExpired -> onSessionExpired()
            else -> enabled = null
        }
    }
    val on = enabled ?: return
    SettingRow(Res.string.mfa_title, Res.string.mfa_hint, value = stringResource(if (on) Res.string.mfa_on else Res.string.mfa_off)) {
        if (!on) OutlinedButton(onClick = { dialog = MfaDialog.ENROLL }) { Text(stringResource(Res.string.mfa_enable)) }
    }
    if (on) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { dialog = MfaDialog.RENEW }) { Text(stringResource(Res.string.mfa_renew)) }
        TextButton(
            onClick = { dialog = MfaDialog.DISABLE },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
        ) { Text(stringResource(Res.string.mfa_disable)) }
    }
    val close: () -> Unit = { dialog = null; codes = null; reload++ }
    when (dialog) {
        MfaDialog.ENROLL -> AlertDialog(
            onDismissRequest = {},
            title = { DialogTitle(stringResource(Res.string.mfa_title)) },
            text = { MfaSetupFlow(token, onDone = { close(); scope.launch { notify(getString(Res.string.mfa_enabled)) } }, onSessionExpired = onSessionExpired) },
            confirmButton = {},
            dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.action_cancel)) } },
        )
        MfaDialog.RENEW -> {
            val shown = codes
            if (shown != null) AlertDialog(
                onDismissRequest = {},
                title = { DialogTitle(stringResource(Res.string.mfa_renew)) },
                text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { RecoveryCodesStep(shown, close) } },
                confirmButton = {},
            ) else MfaConfirmDialog(Res.string.mfa_renew, Res.string.mfa_renew_body, destructive = false, onDismiss = close, onSessionExpired = onSessionExpired) { p, c ->
                api.renewRecoveryCodes(token, p, c).also { if (it is ApiResult.Ok) codes = it.value.codes }
            }
        }
        MfaDialog.DISABLE -> MfaConfirmDialog(Res.string.mfa_disable, Res.string.mfa_disable_body, destructive = true, onDismiss = close, onSessionExpired = onSessionExpired) { p, c ->
            api.disableMfa(token, p, c).also { if (it is ApiResult.Ok) { close(); notify(getString(Res.string.mfa_disabled)) } }
        }
        null -> {}
    }
}

private enum class MfaDialog { ENROLL, RENEW, DISABLE }

/** Password and a code (app or recovery) before renewing or removing the second factor; a wrong pair stays here. */
@Composable
private fun MfaConfirmDialog(
    title: StringResource,
    body: StringResource,
    destructive: Boolean,
    onDismiss: () -> Unit,
    onSessionExpired: () -> Unit,
    send: suspend (password: String, code: String) -> ApiResult<*>,
) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<StringResource?>(null) }
    var busy by remember { mutableStateOf(false) }
    val ready = password.isNotEmpty() && canSubmitMfaCode(code)
    fun confirm() {
        if (!ready || busy) return
        busy = true
        scope.launch {
            val result = send(password, code)
            busy = false
            when (result) {
                is ApiResult.Ok -> {}
                ApiResult.Rejected -> { error = Res.string.mfa_confirm_wrong; code = "" }
                ApiResult.SessionExpired -> onSessionExpired()
                else -> error = Res.string.mfa_failed
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { DialogTitle(stringResource(title)) },
        text = {
            Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(body))
                PasswordField(password, { password = it; error = null }, stringResource(Res.string.auth_password))
                MfaCodeField(
                    code, { code = it; error = null }, onComplete = ::confirm, acceptsRecovery = true,
                    supportingText = error?.let { stringResource(it) }, isError = error != null,
                )
            }
        },
        confirmButton = {
            LoadingButton(
                text = stringResource(title), loading = busy, onClick = ::confirm, enabled = ready,
                colors = if (destructive) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)
                else ButtonDefaults.buttonColors(),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
