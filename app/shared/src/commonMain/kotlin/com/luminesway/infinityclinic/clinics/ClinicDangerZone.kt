package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.audit.AccessEntry
import com.luminesway.infinityclinic.audit.AccessLog
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.patients.today
import com.luminesway.infinityclinic.rememberFileSaver
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.SettingRow
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * R-33, the end of the clinic's edit page, for its administrator: «Exportar todos los datos» saves the full ZIP, and
 * «Terminar y eliminar» erases the clinic for good once typed its name. The server refuses to erase until an export
 * newer than the clinic's last change exists, and says so here.
 */
@Composable
internal fun ClinicDangerZone(
    session: AuthResponse,
    clinic: Clinic,
    notify: (String) -> Unit,
    onTerminated: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val api = remember { ClinicApi() }
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var terminating by remember { mutableStateOf(false) }
    val save = rememberFileSaver { saved -> if (saved) scope.launch { notify(getString(Res.string.clinic_exported)) } }
    // C37: the page goes once the final log is saved (or the dialog cancelled), not before.
    val saveTail = rememberFileSaver { onTerminated() }
    val export: () -> Unit = {
        exporting = true
        scope.launch {
            val result = api.export(session.token, clinic.id)
            exporting = false
            when (result) {
                is ApiResult.Ok -> save(result.value, exportFileName(today()))
                ApiResult.SessionExpired -> onSessionExpired()
                else -> notify(getString(Res.string.clinic_export_failed))
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    FormSection(Res.string.clinic_section_danger, Res.string.clinic_section_danger_hint) {
        SettingRow(Res.string.clinic_export, Res.string.clinic_export_hint) {
            OutlinedButton(onClick = export, enabled = !exporting) { Text(stringResource(Res.string.clinic_export_action)) }
        }
        Spacer(Modifier.height(8.dp))
        SettingRow(Res.string.clinic_terminate, Res.string.clinic_terminate_hint, destructive = true) {
            OutlinedButton(
                onClick = { terminating = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(Res.string.clinic_terminate)) }
        }
    }
    if (terminating) {
        TerminateClinicDialog(
            session, clinic, onDismiss = { terminating = false },
            onTerminated = { tail ->
                terminating = false
                if (tail.isEmpty()) {
                    scope.launch { notify(getString(Res.string.clinic_terminated, clinic.name)) }
                    onTerminated()
                } else {
                    // C37, C20: the accesses after the export, which the ZIP lacks, in the shape of its bitacora.json.
                    scope.launch {
                        notify(getString(Res.string.clinic_terminated, clinic.name) + " " + getString(Res.string.clinic_terminated_log_tail))
                    }
                    saveTail(Json.encodeToString(AccessLog(intact = true, entries = tail)).encodeToByteArray(), finalAccessLogFileName(today()))
                }
            },
            onSessionExpired = onSessionExpired,
        )
    }
}

/**
 * Asks for the clinic's name before erasing it; a refusal (no fresh export, wrong name, records of a clinic that shares
 * patients) stays here as the field's error.
 * [onTerminated] gets the access-log lines written after the export (C37).
 */
@Composable
private fun TerminateClinicDialog(
    session: AuthResponse,
    clinic: Clinic,
    onDismiss: () -> Unit,
    onTerminated: (accessLogTail: List<AccessEntry>) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val api = remember { ClinicApi() }
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<StringResource?>(null) }
    var sending by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val matches = typed.trim() == clinic.name
    val confirm = {
        if (matches && !sending) {
            sending = true
            scope.launch {
                val (result, sharedRecords) = api.terminate(session.token, clinic.id, typed)
                sending = false
                when (result) {
                    is ApiResult.Ok -> onTerminated(result.value.accessLogTail)
                    ApiResult.Conflict -> error = if (sharedRecords) Res.string.clinic_terminate_shared_records else Res.string.clinic_terminate_not_exported
                    ApiResult.Rejected -> error = Res.string.clinic_terminate_wrong_name
                    ApiResult.SessionExpired -> onSessionExpired()
                    else -> error = Res.string.clinic_terminate_failed
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { DialogTitle(stringResource(Res.string.clinic_terminate_title, clinic.name)) },
        text = {
            Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(Res.string.clinic_terminate_body))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it; error = null },
                    label = { Text(stringResource(Res.string.clinic_terminate_name)) },
                    supportingText = error?.let { { Text(stringResource(it)) } },
                    isError = error != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        },
        confirmButton = {
            LoadingButton(
                text = stringResource(Res.string.clinic_terminate),
                loading = sending,
                onClick = confirm,
                enabled = matches,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            )
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !sending) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
