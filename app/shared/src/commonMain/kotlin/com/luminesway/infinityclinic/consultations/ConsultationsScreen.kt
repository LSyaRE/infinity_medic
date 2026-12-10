package com.luminesway.infinityclinic.consultations

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DiagnosisPicker
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.StepDialog
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/**
 * A patient's consultations (R-10), opened from the overview's clinical history. Only for staff who see clinical
 * data (R-21): the caller doesn't show it to anyone else, and the server answers 403 anyway.
 * R-12: nothing is edited or deleted; «Corregir» saves a new version and the replaced ones stay visible below it.
 * R-44: the ⋮ of a consultation with diagnoses issues a rest certificate, if [clinic]'s staff type may; the limit uses
 * [specialty] (the signed-in profile's) and the typology of the branch where it took place. Certificates are listed
 * under their consultation.
 * Each consultation lists its prescriptions ([PrescriptionSection], R-43); [canPrescribe] staff may issue them, and
 * their author ([myEmail]) or the clinic's administrator void or reissue them; a controlled one is refused for a
 * [documentType] of [DocumentType.SIN_DOCUMENTO] (R-02, R-43).
 * And its informed consents ([ConsentSection], R-15), which the same professionals record and revoke;
 * [missingRepresentative] blocks them for a minor or incapable patient without a representative on record (R-06).
 * R-42 (F3): while [issuerGaps] isn't empty, nothing is issued (prescriptions, reissues, certificates) and, for staff
 * who could issue, a notice above the list says what the profile lacks, with [onOpenProfile] to fill it in.
 */
@Composable
fun ConsultationsScreen(
    token: String,
    clinic: Clinic,
    document: String,
    specialty: String?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
    canPrescribe: Boolean,
    myEmail: String,
    modifier: Modifier = Modifier,
    missingRepresentative: Boolean = false,
    documentType: DocumentType? = null,
    issuerGaps: Set<IssuerGap> = emptySet(),
    onOpenProfile: () -> Unit = {},
) {
    val clinicId = clinic.id
    val canIssue = issuerGaps.isEmpty()
    val api = remember { ConsultationApi() }
    val certificateApi = remember { RestCertificateApi() }
    var certificates by remember { mutableStateOf(emptyList<RestCertificate>()) }
    // The consultation a certificate is being issued from, and the certificate it annuls if any; null = closed.
    var certifying by remember { mutableStateOf<Pair<Consultation, RestCertificate?>?>(null) }
    fun typologyOf(c: Consultation) = clinic.branches.firstOrNull { it.id == c.branchId }?.typology
    fun limitFor(c: Consultation, hospitalized: Boolean = false) = maxRestDays(clinic.myStaffType, specialty, typologyOf(c), hospitalized)
    val prescriptionApi = remember { PrescriptionApi() }
    var prescriptions by remember { mutableStateOf(emptyList<Prescription>()) }
    val consentApi = remember { ConsentApi() }
    var consents by remember { mutableStateOf(emptyList<Consent>()) }
    val scope = rememberCoroutineScope()
    var consultations by remember { mutableStateOf<List<Consultation>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    // null = closed; otherwise the form, empty or on the version being corrected.
    var draft by remember { mutableStateOf<ConsultationDraft?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(clinicId, document, reload) {
        failed = false
        when (val result = api.list(token, clinicId, document)) {
            is ApiResult.Ok -> {
                consultations = result.value
                (prescriptionApi.list(token, clinicId, document) as? ApiResult.Ok)?.let { prescriptions = it.value }
                (consentApi.list(token, clinicId, document) as? ApiResult.Ok)?.let { consents = it.value }
            }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
        (certificateApi.list(token, clinicId, document) as? ApiResult.Ok)?.let { certificates = it.value }
    }
    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    // R-40: saved under a random name, never the patient's.
    val savePdf = rememberPdfSaver { saved -> if (saved) scope.launch { notify(Res.string.rest_certificate_pdf_saved) } }
    fun downloadPdf(cert: RestCertificate) = scope.launch {
        when (val result = certificateApi.pdf(token, clinicId, document, cert.id)) {
            is ApiResult.Ok -> savePdf(result.value, confidentialFileName("certificado"))
            ApiResult.SessionExpired -> onSessionExpired()
            else -> notify(Res.string.rest_certificate_pdf_failed)
        }
    }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.action_back))
            }
            Text(stringResource(Res.string.consultations_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Button(onClick = { draft = ConsultationDraft() }) { Text(stringResource(Res.string.consultation_new)) }
        }
        Spacer(Modifier.height(16.dp))
        if (!canIssue && (canPrescribe || maxRestDays(clinic.myStaffType, specialty, null, false) != null)) {
            ProfileIncompleteNotice(issuerGaps, onOpenProfile, Modifier.padding(bottom = 16.dp))
        }
        val list = consultations
        when {
            failed -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(Res.drawable.ic_cloud_off, Res.string.consultations_error_title, Res.string.consultations_error_body)
                Spacer(Modifier.height(20.dp))
                Button(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
            }
            list == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(Res.drawable.ic_description, Res.string.consultations_empty_title, Res.string.consultations_empty_body)
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                versionChains(list).forEach { chain ->
                    val current = chain.first()
                    Column {
                        ConsultationChain(
                            chain, onCorrect = { draft = current.toDraft() },
                            onCertificate = if (canIssue && current.diagnoses.isNotEmpty() && limitFor(current) != null) ({ certifying = current to null }) else null,
                        )
                        certificates.filter { cert -> chain.any { it.id == cert.consultationId } }.forEach { cert ->
                            RestCertificateRow(
                                cert, onPdf = { downloadPdf(cert) },
                                onReplace = if (canIssue && cert.replacedById == null) ({ certifying = chain.first { it.id == cert.consultationId } to cert }) else null,
                            )
                        }
                        PrescriptionSection(
                            token, clinicId, document, documentType, prescriptions, chain.map { it.id }.toSet(), current.id,
                            current.diagnoses.isNotEmpty(), canPrescribe, myEmail, clinic.isAdmin, snackbar, onChanged = { reload++ }, onSessionExpired,
                            canIssue = canIssue,
                        )
                        ConsentSection(
                            token, clinicId, document, consents, chain.map { it.id }.toSet(), current.id,
                            clinic.myStaffType.recordsConsents, missingRepresentative, snackbar, onChanged = { reload++ }, onSessionExpired,
                        )
                    }
                }
            }
        }
    }

    draft?.let { initial ->
        ConsultationDialog(
            initial = initial,
            saving = saving,
            onDismiss = { draft = null },
            onSave = { consultation ->
                saving = true
                scope.launch {
                    val result = api.create(token, clinicId, document, consultation)
                    saving = false
                    when (result) {
                        is ApiResult.Ok -> { draft = null; reload++; notify(Res.string.consultation_saved) }
                        // Someone corrected it first: show theirs; correcting again starts from the newest.
                        ApiResult.Conflict -> { draft = null; reload++; notify(Res.string.consultation_already_corrected) }
                        ApiResult.SessionExpired -> { draft = null; onSessionExpired() }
                        ApiResult.Rejected, ApiResult.Failed -> notify(Res.string.consultation_save_failed)
                    }
                }
            },
        )
    }

    certifying?.let { (consultation, replacing) ->
        RestCertificateDialog(
            consultation, replacing,
            maxDays = { hospitalized -> limitFor(consultation, hospitalized) ?: 0 },
            errorsOf = { cert, today ->
                cert.validate(
                    clinic.myStaffType, specialty, typologyOf(consultation), consultation.diagnoses,
                    attendedOn = localDay(consultation.attendedAt ?: consultation.createdAt), issuedOn = today,
                )
            },
            saving = saving,
            onDismiss = { certifying = null },
            onIssue = { cert ->
                saving = true
                scope.launch {
                    val result = certificateApi.issue(token, clinicId, document, cert)
                    saving = false
                    when (result) {
                        is ApiResult.Ok -> { certifying = null; reload++; notify(Res.string.rest_certificate_issued) }
                        ApiResult.Conflict -> { certifying = null; reload++; notify(Res.string.rest_certificate_already_annulled) }
                        ApiResult.SessionExpired -> { certifying = null; onSessionExpired() }
                        ApiResult.Rejected, ApiResult.Failed -> notify(Res.string.rest_certificate_issue_failed)
                    }
                }
            },
        )
    }
}

/** The current version of a consultation and, on demand, the ones it replaced. */
@Composable
private fun ConsultationChain(chain: List<Consultation>, onCorrect: () -> Unit, onCertificate: (() -> Unit)?) {
    var showOlder by remember { mutableStateOf(false) }
    Column {
        ConsultationCard(chain.first(), replacedAt = null, onCorrect = onCorrect, onCertificate = onCertificate)
        if (chain.size > 1) {
            TextButton(onClick = { showOlder = !showOlder }) {
                Text(stringResource(if (showOlder) Res.string.consultation_hide_versions else Res.string.consultation_show_versions, chain.size - 1))
            }
        }
        if (showOlder) {
            Column(Modifier.padding(start = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Each one was replaced when the version before it in the chain was written.
                chain.zipWithNext { newer, older -> ConsultationCard(older, replacedAt = newer.createdAt, onCorrect = null) }
            }
        }
    }
}

/** One version. [replacedAt] marks it as replaced (R-12) and mutes it; only the current one can be corrected. */
@Composable
private fun ConsultationCard(c: Consultation, replacedAt: Long?, onCorrect: (() -> Unit)?, onCertificate: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (replacedAt == null) colors.surfaceContainerLowest else colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(c.reason, style = typography.titleMedium)
                // R-11: who wrote it and when the patient was seen (its day only if no time was given, C26); a past
                // visit also says when it was recorded, the time audit goes by.
                val attended = c.attendedAt ?: c.createdAt
                val late = localDay(attended) != localDay(c.createdAt)
                Text(
                    stringResource(Res.string.consultation_meta, c.authorName ?: c.authorEmail, if (c.attendedDayOnly) localDay(attended).display() else displayTime(attended)),
                    style = typography.bodySmall, color = colors.onSurfaceVariant,
                )
                if (c.transcribedFromPaper || late) {
                    Text(
                        stringResource(if (c.transcribedFromPaper) Res.string.consultation_from_paper else Res.string.consultation_recorded, displayTime(c.createdAt)),
                        style = typography.bodySmall, color = colors.onSurfaceVariant,
                    )
                }
                replacedAt?.let {
                    Text(stringResource(Res.string.consultation_replaced, displayTime(it)), style = typography.labelMedium, color = colors.error)
                }
                Detail(Res.string.consultation_history, c.history)
                Detail(Res.string.consultation_current_illness, c.currentIllness)
                Detail(Res.string.consultation_vitals, vitalsText(c.vitals))
                Detail(Res.string.consultation_exam, c.exam)
                c.diagnoses.forEach { d ->
                    Text(
                        stringResource(Res.string.consultation_diagnosis_line, d.code, d.description, stringResource(d.kind.label)),
                        style = typography.bodyMedium,
                    )
                }
                Detail(Res.string.consultation_plan, c.plan)
            }
            OverflowMenu(
                listOfNotNull(
                    onCorrect?.let { MenuAction(Res.string.consultation_correct, onClick = it) },
                    onCertificate?.let { MenuAction(Res.string.rest_certificate_new, onClick = it) },
                ),
            )
        }
    }
}

@Composable
private fun Detail(label: StringResource, value: String?) {
    if (value.isNullOrBlank()) return
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun vitalsText(v: Vitals): String? {
    val parts = listOfNotNull(
        if (v.systolic != null || v.diastolic != null) {
            stringResource(Res.string.vital_pressure_short, v.systolic?.toString() ?: "–", v.diastolic?.toString() ?: "–")
        } else null,
        v.heartRate?.let { stringResource(Res.string.vital_heart_rate_short, it) },
        v.respiratoryRate?.let { stringResource(Res.string.vital_respiratory_rate_short, it) },
        v.temperature?.let { "$it °C" },
        v.oxygenSaturation?.let { "SpO₂ $it %" },
        v.weightKg?.let { "$it kg" },
        v.heightCm?.let { "$it cm" },
    )
    return parts.joinToString(" · ").ifEmpty { null }
}

private val DiagnosisKind.label get() = when (this) {
    DiagnosisKind.PRESUNTIVO -> Res.string.diagnosis_kind_presumptive
    DiagnosisKind.DEFINITIVO -> Res.string.diagnosis_kind_definitive
}

/** The form is split in steps ([StepDialog]), like the new patient one, so it never shows a wall of fields. */
private enum class ConsultationStep(val title: StringResource, val hint: StringResource) {
    REASON(Res.string.consultation_step_reason, Res.string.consultation_step_reason_hint),
    VITALS(Res.string.consultation_step_vitals, Res.string.consultation_step_vitals_hint),
    EXAM(Res.string.consultation_step_exam, Res.string.consultation_step_exam_hint),
    DIAGNOSES(Res.string.consultation_step_diagnoses, Res.string.consultation_step_diagnoses_hint),
    PLAN(Res.string.consultation_step_plan, Res.string.consultation_step_plan_hint),
}

private val ConsultationError.step get() = when (this) {
    ConsultationError.REASON_REQUIRED, ConsultationError.ATTENDED_IN_FUTURE, ConsultationError.ATTENDED_TIME_INVALID -> ConsultationStep.REASON
    ConsultationError.VITALS_INVALID -> ConsultationStep.VITALS
    ConsultationError.DIAGNOSIS_UNKNOWN -> ConsultationStep.DIAGNOSES
}

private val ConsultationError.message get() = when (this) {
    ConsultationError.REASON_REQUIRED -> Res.string.consultation_reason_required
    ConsultationError.VITALS_INVALID -> Res.string.consultation_vitals_invalid
    ConsultationError.DIAGNOSIS_UNKNOWN -> Res.string.consultation_diagnosis_unknown
    ConsultationError.ATTENDED_IN_FUTURE -> Res.string.consultation_attended_future
    ConsultationError.ATTENDED_TIME_INVALID -> Res.string.consultation_attended_time_invalid
}

/** New consultation or correction ([ConsultationDraft.replaces]); [onSave] gets it cleaned and valid. */
@Composable
private fun ConsultationDialog(
    initial: ConsultationDraft,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Consultation) -> Unit,
) {
    var d by remember { mutableStateOf(initial) }
    var step by remember { mutableStateOf(ConsultationStep.REASON) }
    var attempted by remember { mutableStateOf(emptySet<ConsultationStep>()) }
    var query by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }
    val steps = ConsultationStep.entries
    val isLast = step == steps.last()
    val errors = d.errors(Clock.System.now().toEpochMilliseconds())
    fun errorOf(s: ConsultationStep) = errors.firstOrNull { it.step == s && s in attempted }?.message
    fun errorOf(e: ConsultationError) = e.message.takeIf { e in errors && e.step in attempted }
    val next: () -> Unit = {
        attempted = attempted + step
        when {
            errors.any { it.step == step } -> Unit
            !isLast -> step = steps[step.ordinal + 1]
            errors.isEmpty() -> onSave(d.toConsultation())
            else -> step = errors.minOf { it.step }.also { attempted = attempted + it }
        }
    }
    val cancel: () -> Unit = { if (d != initial) confirmDiscard = true else onDismiss() }

    StepDialog(
        title = stringResource(if (initial.replaces == null) Res.string.consultation_new else Res.string.consultation_correct_title),
        step = step.ordinal,
        stepCount = steps.size,
        stepTitle = stringResource(step.title),
        stepHint = stringResource(step.hint),
        saveLabel = stringResource(Res.string.consultation_save),
        saving = saving,
        onCancel = cancel,
        onBack = { step = steps[step.ordinal - 1] },
        onNext = next,
    ) {
        // R-12: say up front that the original is kept.
        if (initial.replaces != null) {
            Text(stringResource(Res.string.consultation_correct_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
        }
        when (step) {
            ConsultationStep.REASON -> {
                Field(d.reason, { d = d.copy(reason = it) }, Res.string.consultation_reason, errorOf(ConsultationError.REASON_REQUIRED))
                // R-11: to record a past visit; never ahead of today. When it was recorded is kept apart (createdAt).
                val now = Clock.System.now().toEpochMilliseconds()
                DateField(
                    localDay(d.attendedAt ?: now), { d = d.withAttendedOn(it, now) }, stringResource(Res.string.consultation_attended_on),
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    error = errorOf(ConsultationError.ATTENDED_IN_FUTURE)?.let { stringResource(it) },
                    supporting = stringResource(Res.string.consultation_attended_hint),
                    max = localDay(now),
                )
                // R-11 (C26): a past visit's time is optional; without it the day alone is kept and shown.
                if (d.attendedDayOnly) {
                    Field(
                        d.attendedTime, { d = d.copy(attendedTime = it) }, Res.string.consultation_attended_time,
                        errorOf(ConsultationError.ATTENDED_TIME_INVALID),
                    )
                }
                // R-26: a visit written on paper while the system was down; the card then says when it was typed in.
                CheckboxRow(d.transcribedFromPaper, { d = d.copy(transcribedFromPaper = it) }, stringResource(Res.string.consultation_transcribed))
                Field(d.currentIllness, { d = d.copy(currentIllness = it) }, Res.string.consultation_current_illness, multiline = true)
                Field(d.history, { d = d.copy(history = it) }, Res.string.consultation_history, multiline = true)
            }
            ConsultationStep.VITALS -> {
                Vital.entries.forEach { v ->
                    Field(
                        d.vitals[v].orEmpty(), { d = d.copy(vitals = d.vitals + (v to it)) }, v.label,
                        keyboardType = if (v.decimal) KeyboardType.Decimal else KeyboardType.Number,
                    )
                }
                errorOf(step)?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            ConsultationStep.EXAM -> Field(d.exam, { d = d.copy(exam = it) }, Res.string.consultation_exam, multiline = true)
            ConsultationStep.DIAGNOSES -> {
                d.diagnoses.forEach { dx ->
                    DiagnosisRow(
                        dx,
                        onKindChange = { kind -> d = d.copy(diagnoses = d.diagnoses.map { if (it == dx) it.copy(kind = kind) else it }) },
                        onRemove = { d = d.copy(diagnoses = d.diagnoses - dx) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                DiagnosisPicker(query, { query = it }, onSelect = { d = d.withDiagnosis(it); query = "" })
                errorOf(step)?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
            ConsultationStep.PLAN -> Field(d.plan, { d = d.copy(plan = it) }, Res.string.consultation_plan, multiline = true)
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(Res.string.consultation_discard_title),
            body = stringResource(Res.string.consultation_discard_body),
            confirmLabel = stringResource(Res.string.action_discard),
            dismissLabel = stringResource(Res.string.action_keep_editing),
            onDismiss = { confirmDiscard = false },
            onConfirm = onDismiss,
        )
    }
}

/** A chosen diagnosis: code and title, presumptive/definitive chips (R-10) and a button to take it out. */
@Composable
private fun DiagnosisRow(dx: Diagnosis, onKindChange: (DiagnosisKind) -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(dx.code, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(56.dp))
            Text(dx.description, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onRemove) {
                Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.consultation_diagnosis_remove))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 56.dp)) {
            DiagnosisKind.entries.forEach { kind ->
                FilterChip(selected = dx.kind == kind, onClick = { onKindChange(kind) }, label = { Text(stringResource(kind.label)) })
            }
        }
    }
}

@Composable
internal fun Field(
    value: String,
    onValueChange: (String) -> Unit,
    label: StringResource,
    error: StringResource? = null,
    multiline: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(label)) },
        singleLine = !multiline,
        minLines = if (multiline) 3 else 1,
        isError = error != null,
        supportingText = error?.let { { Text(stringResource(it)) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    )
}

/** R-42 (F3): what the signed-in profile lacks to issue ([gaps], never empty here), with a way to fill it in. */
@Composable
private fun ProfileIncompleteNotice(gaps: Set<IssuerGap>, onOpenProfile: () -> Unit, modifier: Modifier = Modifier) {
    val missing = IssuerGap.entries.filter { it in gaps }.map {
        stringResource(
            when (it) {
                IssuerGap.NAME -> Res.string.issuer_gap_name
                IssuerGap.CEDULA -> Res.string.issuer_gap_cedula
                IssuerGap.ACESS_REGISTRATION -> Res.string.issuer_gap_acess
                IssuerGap.PROFESSION -> Res.string.issuer_gap_profession
            },
        )
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.profile_incomplete_notice, missing.joinToString(", ")),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenProfile) { Text(stringResource(Res.string.profile_incomplete_action)) }
        }
    }
}
