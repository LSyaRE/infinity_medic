package com.luminesway.infinityclinic.sync

import androidx.compose.foundation.selection.selectableGroup
import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.ui.draw.clip
import com.luminesway.infinityclinic.ui.focusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.getPlatform
import com.luminesway.infinityclinic.clinics.Province
import com.luminesway.infinityclinic.clinics.Typology
import com.luminesway.infinityclinic.clinics.label
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.patients.label
import com.luminesway.infinityclinic.settings.LocalAppSettings
import com.luminesway.infinityclinic.ui.PasswordField
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.MfaCodeField
import com.luminesway.infinityclinic.auth.canSubmitMfaCode
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/**
 * Runs the sync of [session] for everything inside it: provides [LocalSync], syncs every 5 minutes once connected,
 * tells through [snackbar] when new conflicts appear and shows the dialog to resolve them. Only on desktop with a
 * sync server set; elsewhere it just shows [content].
 */
@Composable
fun SyncHost(session: AuthResponse, snackbar: SnackbarHostState, content: @Composable () -> Unit) {
    val storage = remember { getPlatform().syncStorage }
    val url = LocalAppSettings.current.serverUrl
    val sync = remember(session, url) {
        if (storage != null && url != null) SyncController(storage, url, session.email, session.token) else null
    }
    var resolving by remember(sync) { mutableStateOf(false) }
    if (sync != null) {
        LaunchedEffect(sync, sync.remoteToken) {
            if (sync.remoteToken == null) return@LaunchedEffect
            var known = sync.state.conflicts.size
            while (true) {
                val open = sync.sync()
                if (open > known) launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        getString(Res.string.sync_conflicts_notice, open), getString(Res.string.sync_resolve),
                        withDismissAction = true, duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) resolving = true
                }
                known = open
                delay(5.minutes)
            }
        }
        if (resolving) SyncConflictDialog(sync, onClose = { resolving = false })
    }
    CompositionLocalProvider(LocalSync provides sync, LocalOpenConflicts provides { resolving = true }, content = content)
}

/** Opens the conflict dialog of [SyncHost]: from Configuración › Servidor and the header's [SyncStatusPill]. */
internal val LocalOpenConflicts = staticCompositionLocalOf<() -> Unit> { {} }

/** Status and actions of the sync, for Settings › Server on desktop. Nothing until a sync server is saved. */
@Composable
fun SyncSection(modifier: Modifier = Modifier) {
    val sync = LocalSync.current
    val openConflicts = LocalOpenConflicts.current
    val scope = rememberCoroutineScope()
    var askPassword by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(Res.string.sync_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(if (sync == null) Res.string.sync_need_url else Res.string.sync_body),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (sync == null) return@Column
        val progress = sync.progress
        if (sync.running) {
            if (progress != null) {
                LinearProgressIndicator({ progress.first.toFloat() / progress.second.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                Text(stringResource(Res.string.sync_running, progress.first, progress.second), style = MaterialTheme.typography.bodySmall)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        } else {
            Text(
                sync.state.lastSync?.let { stringResource(Res.string.sync_last, displayTime(it)) } ?: stringResource(Res.string.sync_never),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        for (clinic in sync.state.pending) {
            Text(stringResource(Res.string.sync_pending_clinic, clinic), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        sync.error?.let { Text(stringResource(it.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { if (sync.remoteToken == null) askPassword = true else scope.launch { sync.sync() } },
                enabled = !sync.running,
            ) { Text(stringResource(if (sync.remoteToken == null) Res.string.sync_connect else Res.string.sync_now)) }
            val open = sync.state.conflicts.size
            if (open > 0) {
                OutlinedButton(onClick = openConflicts, enabled = sync.remoteToken != null && !sync.running) {
                    Text(stringResource(Res.string.sync_conflicts, open))
                }
            }
        }
    }
    if (askPassword) SyncPasswordDialog(sync!!, onDismiss = { askPassword = false })
}

/**
 * Asks for the account's password on the sync server; once connected, the host starts syncing. If the server asks
 * for the second factor (F4, R-24), a code field appears below and the password stays typed.
 */
@Composable
internal fun SyncPasswordDialog(sync: SyncController, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var askCode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun connect() {
        if (busy || password.isEmpty() || (askCode && !canSubmitMfaCode(code))) return
        busy = true
        scope.launch {
            if (sync.connect(password, code.takeIf { askCode })) onDismiss()
            else if (sync.error == SyncError.MFA_CODE_NEEDED || sync.error == SyncError.WRONG_MFA_CODE) { askCode = true; code = "" }
            busy = false
        }
    }
    val codeError = sync.error.takeIf { askCode && it == SyncError.WRONG_MFA_CODE }
    var confirmDiscard by remember { mutableStateOf(false) }
    // A typed password is asked about before it's dropped, like any form; an empty dialog just closes.
    val cancel: () -> Unit = { if (!busy) { if (password.isNotEmpty() || code.isNotEmpty()) confirmDiscard = true else onDismiss() } }
    AlertDialog(
        onDismissRequest = cancel,
        title = { DialogTitle(stringResource(Res.string.sync_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.sync_password_body, sync.email))
                PasswordField(
                    password, { password = it }, stringResource(Res.string.sync_password),
                    Modifier.fillMaxWidth(),
                    supportingText = sync.error?.takeIf { !askCode }?.let { stringResource(it.message) },
                    isError = sync.error == SyncError.WRONG_PASSWORD,
                )
                if (askCode) {
                    Text(stringResource(Res.string.sync_error_mfa_code), style = MaterialTheme.typography.bodyMedium)
                    MfaCodeField(
                        code, { code = it }, onComplete = ::connect, acceptsRecovery = true,
                        supportingText = codeError?.let { stringResource(it.message) }, isError = codeError != null,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = ::connect,
                enabled = password.isNotEmpty() && (!askCode || canSubmitMfaCode(code)) && !busy,
            ) { Text(stringResource(Res.string.sync_password_connect)) }
        },
        dismissButton = { TextButton(onClick = cancel, enabled = !busy) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) {
        DiscardDialog(stringResource(Res.string.discard_typed_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
    }
}

/**
 * One open conflict at a time: for each field changed on both sides, the user picks this computer's value or the
 * server's (this computer's is preselected). Saving writes the result to both; patients keep their old version (R-12).
 */
@Composable
private fun SyncConflictDialog(sync: SyncController, onClose: () -> Unit) {
    val conflict = sync.state.conflicts.firstOrNull() ?: return onClose()
    val keepLocal = remember(conflict) { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!sync.running) onClose() },
        title = { DialogTitle(stringResource(Res.string.sync_conflict_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(Res.string.sync_conflict_body, stringResource(conflict.target.kind.label), conflict.title))
                for (field in conflict.fields) {
                    Column {
                        Text(stringResource(fieldLabel(field.field)), style = MaterialTheme.typography.titleSmall)
                        val local = keepLocal[field.field] != false
                        Column(Modifier.selectableGroup()) {
                            Choice(stringResource(Res.string.sync_side_local), displayValue(field.field, field.local), local) { keepLocal[field.field] = true }
                            Choice(stringResource(Res.string.sync_side_remote), displayValue(field.field, field.remote), !local) { keepLocal[field.field] = false }
                        }
                    }
                }
                if (conflict.target.kind == SyncKind.PATIENT) {
                    Text(
                        stringResource(Res.string.sync_conflict_versioned),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                sync.error?.let { Text(stringResource(it.message), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = { scope.launch { sync.resolve(conflict, keepLocal.toMap()) } }, enabled = !sync.running) {
                Text(stringResource(Res.string.sync_apply))
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !sync.running) { Text(stringResource(Res.string.sync_later)) } },
    )
}

@Composable
private fun Choice(side: String, value: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRing(MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small)
            .selectable(selected, onClick = onSelect, role = Role.RadioButton).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(side, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A synced field's value as text, also used by the patient's change history. */
@Composable
internal fun displayValue(field: String, value: JsonElement): String {
    val primitive = value as? JsonPrimitive
    return when {
        value is JsonNull || primitive?.content.isNullOrEmpty() -> stringResource(Res.string.sync_empty)
        field == "photo" || field == "logoHash" -> stringResource(Res.string.sync_image)
        field in setOf("sharePatients", "legallyIncapable", "catastrophic", "noKnownAllergies") ->
            stringResource(if (primitive?.booleanOrNull == true) Res.string.sync_yes else Res.string.sync_no)
        field == "documentType" -> DocumentType.entries.firstOrNull { it.name == primitive?.content }?.let { stringResource(it.label) } ?: primitive!!.content
        field == "province" -> Province.entries.firstOrNull { it.name == primitive?.content }?.label ?: primitive!!.content
        field == "typology" -> Typology.entries.firstOrNull { it.name == primitive?.content }?.let { stringResource(it.label) } ?: primitive!!.content
        field == "sex" -> stringResource(if (primitive?.content == "MALE") Res.string.new_patient_sex_male else Res.string.new_patient_sex_female)
        field == "birthDate" || field == "permitExpiresOn" -> runCatching { kotlinx.datetime.LocalDate.parse(primitive!!.content).display() }.getOrDefault(primitive!!.content)
        else -> primitive!!.content
    }
}

/** [epochMillis] as local date and hh:mm, e.g. for "last synced" and the access log. */
internal fun displayTime(epochMillis: Long): String {
    val t = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.date.display()} ${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}

internal val SyncError.message: StringResource get() = when (this) {
    SyncError.NETWORK -> Res.string.sync_error_network
    SyncError.LOCAL_SESSION -> Res.string.sync_error_local
    SyncError.REMOTE_SESSION -> Res.string.sync_error_remote
    SyncError.WRONG_PASSWORD -> Res.string.sync_error_password
    SyncError.REJECTED -> Res.string.sync_error_rejected
    SyncError.INSECURE -> Res.string.sync_error_insecure
    SyncError.CLIENT_OUTDATED -> Res.string.sync_error_outdated
    SyncError.MFA_CODE_NEEDED -> Res.string.sync_error_mfa_code
    SyncError.WRONG_MFA_CODE -> Res.string.sync_error_mfa_wrong
    SyncError.MFA_SETUP_NEEDED -> Res.string.sync_error_mfa_setup
}

private val SyncKind.label: StringResource get() = when (this) {
    SyncKind.PROFILE -> Res.string.sync_kind_profile
    SyncKind.CLINIC -> Res.string.sync_kind_clinic
    SyncKind.BRANCH -> Res.string.sync_kind_branch
    SyncKind.PATIENT -> Res.string.sync_kind_patient
}

/** A synced field's name, also used by the patient's change history. */
internal fun fieldLabel(field: String): StringResource = when (field) {
    "name" -> Res.string.sync_field_name
    "firstSurname" -> Res.string.sync_field_first_surname
    "secondSurname" -> Res.string.sync_field_second_surname
    "firstName" -> Res.string.sync_field_first_name
    "middleName" -> Res.string.sync_field_middle_name
    "phone" -> Res.string.sync_field_phone
    "title" -> Res.string.sync_field_title
    "acessRegistration" -> Res.string.sync_field_license
    "cedula" -> Res.string.sync_field_cedula
    "profession" -> Res.string.sync_field_profession
    "specialty" -> Res.string.sync_field_specialty
    "photo" -> Res.string.sync_field_photo
    "logoHash" -> Res.string.sync_field_logo
    "sharePatients" -> Res.string.sync_field_sharePatients
    "taxId" -> Res.string.sync_field_taxId
    "email" -> Res.string.sync_field_email
    "address" -> Res.string.sync_field_address
    "city" -> Res.string.sync_field_city
    "birthDate" -> Res.string.sync_field_birthDate
    "sex" -> Res.string.sync_field_sex
    "emergencyName" -> Res.string.sync_field_emergencyName
    "emergencyRelation" -> Res.string.sync_field_emergencyRelation
    "emergencyPhone" -> Res.string.sync_field_emergencyPhone
    "legallyIncapable" -> Res.string.sync_field_legallyIncapable
    "catastrophic" -> Res.string.sync_field_catastrophic
    "representativeName" -> Res.string.sync_field_representativeName
    "representativeDocument" -> Res.string.sync_field_representativeDocument
    "representativeRelation" -> Res.string.sync_field_representativeRelation
    "representativePhone" -> Res.string.sync_field_representativePhone
    "bloodType" -> Res.string.sync_field_bloodType
    "allergies" -> Res.string.sync_field_allergies
    "noKnownAllergies" -> Res.string.allergies_none_known
    "conditions" -> Res.string.sync_field_conditions
    "typology" -> Res.string.sync_field_typology
    "province" -> Res.string.sync_field_province
    "ruesCode" -> Res.string.sync_field_ruesCode
    "permitExpiresOn" -> Res.string.sync_field_permitExpiresOn
    "documentType" -> Res.string.sync_field_documentType
    else -> Res.string.sync_field_medications
}
