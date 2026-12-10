package com.luminesway.infinityclinic

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.PasswordField
import com.luminesway.infinityclinic.resources.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import java.io.File
import java.util.prefs.Preferences

// Only the certificate's path is remembered, never its password (R-45).
private val prefs = Preferences.userRoot().node("com/luminesway/infinityclinic")
private const val CERTIFICATE_KEY = "signingCertificate"

@Composable
internal actual fun rememberPdfSaver(onDone: (saved: Boolean) -> Unit): (bytes: ByteArray, fileName: String, document: StringResource) -> Unit {
    val save = rememberFileSaver(onDone)
    var pending by remember { mutableStateOf<Triple<ByteArray, String, StringResource>?>(null) }
    pending?.let { (bytes, fileName, document) ->
        SignPdfDialog(
            pdf = bytes,
            document = stringResource(document),
            onSave = { pdf -> pending = null; save(pdf, fileName) },
            onDismiss = { pending = null; onDone(false) },
        )
    }
    return { bytes, fileName, document -> pending = Triple(bytes, fileName, document) }
}

/**
 * Asks whether to sign the PDF before saving it (R-45): pick the `.p12`, type its password, and [onSave] gets the
 * signed bytes; "download without e-signature" hands [pdf] over as it is. A wrong password or file stays here with
 * its error. Until both certificate and password are there, the supporting line says what signing needs.
 * Opens with the password focused and closes on Esc (not while signing), handled here so it doesn't depend on
 * the window's back handling reaching this dialog (P12).
 *
 * @param document what is being signed, as said in a sentence («la receta»): the title names it.
 */
@Composable
private fun SignPdfDialog(pdf: ByteArray, document: String, onSave: (ByteArray) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var certificate by remember { mutableStateOf(prefs.get(CERTIFICATE_KEY, null)?.let(::File)?.takeIf { it.isFile }) }
    var password by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var signing by remember { mutableStateOf(false) }
    val picker = rememberFilePickerLauncher(type = FileKitType.File(setOf("p12", "pfx"))) { picked ->
        if (picked != null) {
            certificate = picked.file
            prefs.put(CERTIFICATE_KEY, picked.file.absolutePath)
            failed = false
        }
    }
    val sign = {
        val p12 = certificate
        if (p12 != null && password.isNotEmpty() && !signing) {
            signing = true
            scope.launch {
                val chars = password.toCharArray()
                val signed = withContext(Dispatchers.Default) {
                    runCatching { signPdf(pdf, p12.readBytes(), chars) }.also { chars.fill(' ') }.getOrNull()
                }
                signing = false
                if (signed != null) onSave(signed) else { failed = true; password = "" }
            }
        }
    }
    val dismiss = { if (!signing) onDismiss() }
    val passwordFocus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.pdf_sign_title, document)) },
        text = {
            Column(
                Modifier.widthIn(max = 420.dp).onPreviewKeyEvent { event ->
                    (event.type == KeyEventType.KeyDown && event.key == Key.Escape).also { if (it) dismiss() }
                },
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(stringResource(Res.string.pdf_sign_body))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        certificate?.name ?: stringResource(Res.string.pdf_sign_no_certificate),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { picker.launch() }, enabled = !signing) {
                        Text(stringResource(Res.string.pdf_sign_choose_certificate))
                    }
                }
                PasswordField(
                    value = password,
                    onValueChange = { password = it; failed = false },
                    label = stringResource(Res.string.pdf_sign_password),
                    supportingText = when {
                        failed -> stringResource(Res.string.pdf_sign_failed)
                        certificate == null || password.isEmpty() -> stringResource(Res.string.pdf_sign_needs)
                        else -> ""
                    },
                    isError = failed,
                    modifier = Modifier.focusRequester(passwordFocus),
                )
                // Here, inside the dialog's own composition, so the field is attached when focus is asked for.
                LaunchedEffect(Unit) { passwordFocus.requestFocus() }
            }
        },
        confirmButton = {
            LoadingButton(
                text = stringResource(Res.string.pdf_sign_confirm),
                loading = signing,
                onClick = sign,
                enabled = certificate != null && password.isNotEmpty(),
            )
        },
        dismissButton = {
            TextButton(onClick = { onSave(pdf) }, enabled = !signing) { Text(stringResource(Res.string.pdf_save_unsigned)) }
        },
    )
}
