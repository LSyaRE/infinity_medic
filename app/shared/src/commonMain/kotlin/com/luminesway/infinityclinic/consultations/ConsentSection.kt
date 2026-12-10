package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.newUid
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.isPngOrJpeg
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.rememberFileSaver
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.resources.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * The informed consents (R-15, form 024) taken in one consultation, below its card. Anyone who sees clinical data
 * sees them, prints them and adds the signed scan once; only [canRecord] professionals record or revoke them.
 * R-12: nothing is edited; a revoked consent stays, marked, and its revocation prints on its own.
 *
 * @param consents every consent of the patient; the section keeps those of [consultationIds].
 * @param consultationIds the versions of the consultation; new consents hang from [currentId].
 * @param missingRepresentative the patient is a minor or legally incapable without a representative on record
 *   (R-06): the form says so and nothing can be recorded until the record is completed.
 * @param onChanged runs after something is recorded or attached, to reload the list.
 */
@Composable
internal fun ConsentSection(
    token: String,
    clinicId: Long,
    document: String,
    consents: List<Consent>,
    consultationIds: Set<Long>,
    currentId: Long,
    canRecord: Boolean,
    missingRepresentative: Boolean,
    snackbar: SnackbarHostState,
    onChanged: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val api = remember { ConsentApi() }
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var revoking by remember { mutableStateOf<Consent?>(null) }
    var attaching by remember { mutableStateOf<Consent?>(null) }
    var saving by remember { mutableStateOf(false) }
    val shown = consents.filter { it.status != ConsentStatus.REVOCADO && it.consultationId in consultationIds }
    if (shown.isEmpty() && !canRecord) return

    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    val onSaved: (Boolean) -> Unit = { saved -> if (saved) scope.launch { notify(Res.string.consent_file_saved) } }
    // R-45: the form and the revocation can be signed on the desktop; the scan is already signed on paper.
    val savePdf = rememberPdfSaver(onSaved)
    val saveFile = rememberFileSaver(onSaved)
    fun download(id: Long, scan: Boolean) = scope.launch {
        val result = if (scan) api.attachment(token, clinicId, document, id) else api.pdf(token, clinicId, document, id)
        when (result) {
            // R-40: a random name, never the patient's.
            is ApiResult.Ok ->
                if (scan) saveFile(result.value, confidentialFileName("consentimiento", extensionOf(result.value)))
                else savePdf(result.value, confidentialFileName("consentimiento", "pdf"))
            ApiResult.SessionExpired -> onSessionExpired()
            else -> notify(Res.string.consent_file_failed)
        }
    }
    fun send(c: Consent, done: StringResource) {
        saving = true
        scope.launch {
            val result = api.create(token, clinicId, document, c)
            saving = false
            when (result) {
                is ApiResult.Ok -> { creating = false; revoking = null; onChanged(); notify(done) }
                ApiResult.Conflict -> { revoking = null; onChanged(); notify(Res.string.consent_already_revoked) }
                ApiResult.SessionExpired -> { creating = false; revoking = null; onSessionExpired() }
                ApiResult.Rejected, ApiResult.Failed -> notify(Res.string.consent_save_failed)
            }
        }
    }
    val picker = rememberFilePickerLauncher(type = FileKitType.File(listOf("pdf", "png", "jpg", "jpeg"))) { file ->
        val target = attaching ?: return@rememberFilePickerLauncher
        attaching = null
        if (file != null) scope.launch {
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (consentAttachmentErrors(bytes).isNotEmpty() || bytes == null) return@launch notify(Res.string.consent_attachment_invalid)
            when (api.attach(token, clinicId, document, target.id, bytes)) {
                is ApiResult.Ok, ApiResult.Conflict -> { onChanged(); notify(Res.string.consent_attached) }
                ApiResult.SessionExpired -> onSessionExpired()
                else -> notify(Res.string.consent_attach_failed)
            }
        }
    }

    Column(Modifier.padding(start = 24.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.consents_title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (canRecord) TextButton(onClick = { creating = true }) { Text(stringResource(Res.string.consent_new)) }
        }
        shown.forEach { c ->
            val revocation = consents.firstOrNull { it.id == c.replacedById }
            ConsentCard(
                c, revocation,
                actions = listOfNotNull(
                    MenuAction(Res.string.consent_pdf) { download(c.id, scan = false) },
                    revocation?.let { r -> MenuAction(Res.string.consent_revocation_pdf) { download(r.id, scan = false) } },
                    if (c.hasAttachment) MenuAction(Res.string.consent_scan_download) { download(c.id, scan = true) }
                    else MenuAction(Res.string.consent_attach) { attaching = c; picker.launch() },
                    if (canRecord && c.status == ConsentStatus.ACEPTADO && revocation == null) {
                        MenuAction(Res.string.consent_revoke, destructive = true) { revoking = c }
                    } else null,
                ),
            )
        }
    }

    if (creating) {
        ConsentDialog(currentId, missingRepresentative, saving, onDismiss = { creating = false }, onSave = { send(it, Res.string.consent_saved) })
    }
    revoking?.let { c ->
        val uid = remember(c) { newUid() } // A08: one per confirmation, so a retry doesn't revoke twice
        ConfirmDialog(
            title = stringResource(Res.string.consent_revoke_title),
            body = stringResource(if (missingRepresentative) Res.string.consent_error_representative else Res.string.consent_revoke_body),
            confirmLabel = stringResource(Res.string.consent_revoke),
            onDismiss = { revoking = null },
            onConfirm = { send(Consent(c.consultationId, ConsentStatus.REVOCADO, replacesId = c.id, uid = uid), Res.string.consent_revoked_done) },
        )
    }
}

internal fun extensionOf(bytes: ByteArray) = when {
    isPdf(bytes) -> "pdf"
    isPngOrJpeg(bytes) && bytes[0] == 0x89.toByte() -> "png"
    else -> "jpg"
}

/** One consent with the state in force; [revocation] is the record that revoked it, if any (R-12). */
@Composable
private fun ConsentCard(c: Consent, revocation: Consent?, actions: List<MenuAction>) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (revocation == null) colors.surfaceContainerLowest else colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(c.procedure?.title.orEmpty(), style = typography.titleSmall)
                Text(
                    stringResource(Res.string.consent_meta, stringResource(c.status.label), c.authorName ?: c.authorEmail, displayTime(c.createdAt)),
                    style = typography.bodySmall, color = colors.onSurfaceVariant,
                )
                revocation?.let { Text(stringResource(Res.string.consent_revoked_on, displayTime(it.createdAt)), style = typography.labelMedium, color = colors.error) }
                c.representativeName?.let {
                    Text(stringResource(Res.string.consent_signed_by_representative, it, c.representativeRelation.orEmpty()), style = typography.bodySmall)
                }
                Text(
                    stringResource(if (c.hasAttachment) Res.string.consent_has_scan else Res.string.consent_no_scan),
                    style = typography.bodySmall, color = if (c.hasAttachment) colors.onSurfaceVariant else colors.tertiary,
                )
            }
            OverflowMenu(actions)
        }
    }
}

private val ConsentStatus.label get() = when (this) {
    ConsentStatus.ACEPTADO -> Res.string.consent_status_accepted
    ConsentStatus.NEGADO -> Res.string.consent_status_refused
    ConsentStatus.REVOCADO -> Res.string.consent_status_revoked
}

private val ConsentError.message get() = when (this) {
    ConsentError.PROCEDURE_REQUIRED, ConsentError.ORIGINAL_REQUIRED -> Res.string.consent_error_procedure
    ConsentError.FIELD_TOO_LONG -> Res.string.consent_error_too_long
    ConsentError.WITNESS_REQUIRED -> Res.string.consent_error_witness
    ConsentError.REPRESENTATIVE_REQUIRED -> Res.string.consent_error_representative
    ConsentError.ATTACHMENT_INVALID, ConsentError.ATTACHMENT_TOO_BIG -> Res.string.consent_attachment_invalid
}

/**
 * Records an accepted or refused consent in consultation [consultationId]: sections a–f of form 024 and, for a
 * refusal the patient won't sign, the witness. The fixed text of the answer (AM 5316) is shown as it will print.
 * [onSave] gets it cleaned and valid; errors show after the first try.
 */
@Composable
private fun ConsentDialog(
    consultationId: Long,
    missingRepresentative: Boolean,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Consent) -> Unit,
) {
    var status by remember { mutableStateOf(ConsentStatus.ACEPTADO) }
    var kind by remember { mutableStateOf(ProcedureKind.TERAPEUTICO) }
    var setting by remember { mutableStateOf(CareSetting.AMBULATORIA) }
    var fields by remember { mutableStateOf(List(ConsentField.entries.size) { "" }) }
    var refusedToSign by remember { mutableStateOf(false) }
    var witnessName by remember { mutableStateOf("") }
    var witnessDocument by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    val uid = remember { newUid() } // A08: one per dialog, so saving twice stores one consent
    fun f(field: ConsentField) = fields[field.ordinal]
    val consent = Consent(
        consultationId, status,
        ConsentProcedure(
            f(ConsentField.TITLE), kind, setting, f(ConsentField.SERVICE), f(ConsentField.DESCRIPTION), f(ConsentField.HOW),
            f(ConsentField.DURATION), f(ConsentField.BENEFITS), f(ConsentField.FREQUENT_RISKS), f(ConsentField.RARE_RISKS),
            f(ConsentField.PATIENT_RISKS), f(ConsentField.ALTERNATIVES), f(ConsentField.AFTERCARE), f(ConsentField.CONSEQUENCES),
        ),
        refusedToSign, witnessName, witnessDocument, uid = uid,
    ).cleaned()
    val errors = consent.validate(missingRepresentative)

    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(Res.string.consent_new)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in listOf(ConsentStatus.ACEPTADO, ConsentStatus.NEGADO)) {
                        FilterChip(selected = status == s, onClick = { status = s }, label = { Text(stringResource(s.label)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(kind == ProcedureKind.DIAGNOSTICO, { kind = ProcedureKind.DIAGNOSTICO }, label = { Text(stringResource(Res.string.consent_kind_diagnostic)) })
                    FilterChip(kind == ProcedureKind.TERAPEUTICO, { kind = ProcedureKind.TERAPEUTICO }, label = { Text(stringResource(Res.string.consent_kind_therapeutic)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(setting == CareSetting.AMBULATORIA, { setting = CareSetting.AMBULATORIA }, label = { Text(stringResource(Res.string.consent_setting_outpatient)) })
                    FilterChip(setting == CareSetting.INTERNACION, { setting = CareSetting.INTERNACION }, label = { Text(stringResource(Res.string.consent_setting_inpatient)) })
                }
                ConsentField.entries.forEach { field ->
                    Field(f(field), { v -> fields = fields.toMutableList().also { it[field.ordinal] = v } }, field.label, multiline = field.multiline)
                }
                if (status == ConsentStatus.NEGADO) {
                    CheckboxRow(refusedToSign, { refusedToSign = it }, stringResource(Res.string.consent_refused_to_sign))
                    if (refusedToSign) {
                        Field(witnessName, { witnessName = it }, Res.string.consent_witness_name)
                        Field(witnessDocument, { witnessDocument = it }, Res.string.consent_witness_document)
                    }
                }
                Text(stringResource(Res.string.consent_fixed_text_hint), style = MaterialTheme.typography.labelMedium)
                Text(
                    if (status == ConsentStatus.NEGADO) CONSENT_REFUSAL_TEXT else CONSENT_DECLARATION_TEXT,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // R-06: told up front, as the record must be completed first.
                if (attempted || missingRepresentative) errors.map { it.message }.distinct().forEach {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            LoadingButton(stringResource(Res.string.consent_record), loading = saving, onClick = {
                attempted = true
                if (errors.isEmpty()) onSave(consent)
            })
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

/** The texts of sections a–f, in the form's order. */
private enum class ConsentField(val label: StringResource, val multiline: Boolean = true) {
    TITLE(Res.string.consent_field_title, multiline = false),
    SERVICE(Res.string.consent_field_service, multiline = false),
    DESCRIPTION(Res.string.consent_field_description),
    HOW(Res.string.consent_field_how),
    DURATION(Res.string.consent_field_duration, multiline = false),
    BENEFITS(Res.string.consent_field_benefits),
    FREQUENT_RISKS(Res.string.consent_field_frequent_risks),
    RARE_RISKS(Res.string.consent_field_rare_risks),
    PATIENT_RISKS(Res.string.consent_field_patient_risks),
    ALTERNATIVES(Res.string.consent_field_alternatives),
    AFTERCARE(Res.string.consent_field_aftercare),
    CONSEQUENCES(Res.string.consent_field_consequences),
}
