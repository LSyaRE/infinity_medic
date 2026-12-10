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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.patients.DocumentType
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.ui.AllergyStrip
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DiagnosisPicker
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.ProfileIncompleteNotice
import com.luminesway.infinityclinic.ui.issuerGapsText
import com.luminesway.infinityclinic.agenda.attendsPatients
import com.luminesway.infinityclinic.ui.RetryEmptyState
import com.luminesway.infinityclinic.ui.LabeledValue
import com.luminesway.infinityclinic.ui.SectionHeader
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.DocumentAction
import com.luminesway.infinityclinic.ui.DocumentActions
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.luminesway.infinityclinic.ui.DialogStep
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.WireJson
import kotlinx.coroutines.delay
import com.luminesway.infinityclinic.ui.ReviewStep
import com.luminesway.infinityclinic.ui.StepDialog
import com.luminesway.infinityclinic.ui.StepFlow
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/**
 * «Historia clínica»: a patient's consultations (R-10), newest first, opened from the overview. Only for staff who see
 * clinical data (R-21): the caller doesn't show it to anyone else, and the server answers 403 anyway.
 * R-12: nothing is edited or deleted; «Corregir» (the card's ⋮) saves a new version and the replaced ones stay
 * visible below it.
 *
 * Each card has a row of verbs for what the viewer may do from it: «Recetar» ([canPrescribe], R-43), «Certificado»
 * (a consultation with diagnoses, if [clinic]'s staff type may, R-44: the limit uses [specialty] and the typology of
 * the branch where it took place), «Consentimiento» (R-15) and «Exámenes» ([onOrderExams], F9). What was issued from
 * it (prescriptions, certificates, consents) sits collapsed under one summary line, each with its own ⋮; their author
 * ([myEmail]) or the clinic's administrator void or reissue prescriptions; a controlled one is refused for a
 * [documentType] of [DocumentType.SIN_DOCUMENTO] (R-02, R-43); [missingRepresentative] blocks consents for a minor or
 * incapable patient without a representative on record (R-06). The forms show the patient's [allergies] on top.
 * R-42 (F3): while [issuerGaps] isn't empty, nothing is issued (prescriptions, reissues, certificates) and, for staff
 * who could issue, a notice above the list says what the profile lacks, with [onOpenProfile] to fill it in.
 *
 * @param newRequested «Nueva consulta», the page's main action, was asked: the form opens, then [onNewHandled] runs.
 * @param onOrderExams opens a new exam order on that consultation; null for staff who don't order exams.
 * @param onAddRepresentative opens the patient's form on the representative step (R-06, H13); null if it can't be edited.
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
    allergies: String? = null,
    noKnownAllergies: Boolean = false,
    issuerGaps: Set<IssuerGap> = emptySet(),
    onOpenProfile: () -> Unit = {},
    newRequested: Boolean = false,
    onNewHandled: () -> Unit = {},
    onOrderExams: ((consultationId: Long) -> Unit)? = null,
    onAddRepresentative: (() -> Unit)? = null,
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
    // H8: prescriptions, certificates or consents that didn't load; said above the list so nobody issues a duplicate.
    var documentsFailed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    // null = closed; otherwise the form, empty or on the version being corrected.
    var draft by remember { mutableStateOf<ConsultationDraft?>(null) }
    var saving by remember { mutableStateOf(false) }
    // H10: why the open form's last save failed, shown inside it.
    var saveError by remember { mutableStateOf<String?>(null) }
    // E4: the consultation just saved here; its card offers what's next until dismissed.
    var justSaved by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(newRequested) {
        if (newRequested) {
            draft = ConsultationDraft()
            onNewHandled()
        }
    }

    LaunchedEffect(clinicId, document, reload) {
        failed = false
        documentsFailed = false
        // A list that fails keeps what it had and raises [documentsFailed]: an empty list would read as "none issued".
        fun <T> ApiResult<List<T>>.orKeep(set: (List<T>) -> Unit) {
            when (this) {
                is ApiResult.Ok -> set(value)
                ApiResult.SessionExpired -> onSessionExpired()
                else -> documentsFailed = true
            }
        }
        when (val result = api.list(token, clinicId, document)) {
            is ApiResult.Ok -> {
                consultations = result.value
                prescriptionApi.list(token, clinicId, document).orKeep { prescriptions = it }
                consentApi.list(token, clinicId, document).orKeep { consents = it }
                certificateApi.list(token, clinicId, document).orKeep { certificates = it }
            }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    // R-40: saved under a random name, never the patient's.
    val savePdf = rememberPdfSaver { saved -> if (saved) scope.launch { notify(Res.string.rest_certificate_pdf_saved) } }
    fun downloadPdf(cert: RestCertificate) = scope.launch {
        when (val result = certificateApi.pdf(token, clinicId, document, cert.id)) {
            is ApiResult.Ok -> savePdf(result.value, confidentialFileName("certificado"), Res.string.pdf_doc_certificate)
            ApiResult.SessionExpired -> onSessionExpired()
            else -> notify(Res.string.rest_certificate_pdf_failed)
        }
    }

    val gapsText = issuerGapsText(issuerGaps)
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        SectionHeader(stringResource(Res.string.option_history_title), onBack)
        Spacer(Modifier.height(16.dp))
        if (!canIssue && (canPrescribe || maxRestDays(clinic.myStaffType, specialty, null, false) != null)) {
            ProfileIncompleteNotice(issuerGaps, onOpenProfile, Modifier.padding(bottom = 16.dp))
        }
        val list = consultations
        if (documentsFailed && !failed && !list.isNullOrEmpty()) {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                DialogError(stringResource(Res.string.documents_load_failed), Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                OutlinedButton(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
            }
        }
        when {
            failed -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                RetryEmptyState(Res.string.consultations_error_title, Res.string.consultations_error_body, onRetry = { reload++ })
            }
            list == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                // The page's «Nueva consulta» is only there for whoever attends patients; for the rest the body says why it's empty.
                EmptyState(
                    Res.drawable.ic_description, Res.string.consultations_empty_title,
                    if (clinic.myStaffType.attendsPatients) Res.string.consultations_empty_body else Res.string.consultations_empty_body_readonly,
                )
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                versionChains(list).sortedByDescending { it.first().attendedAt ?: it.first().createdAt }.forEach { chain ->
                    // By the original's id, so each consultation keeps its own state when one is added above it.
                    key(chain.last().id) {
                        val current = chain.first()
                        val ids = chain.map { it.id }.toSet()
                        var prescribeRequests by remember { mutableStateOf(0) }
                        var consentRequests by remember { mutableStateOf(0) }
                        var documentsOpen by remember { mutableStateOf(false) }
                        val certs = certificates.filter { it.consultationId in ids }
                        // R-42: a verb the profile can't use yet stays in place, disabled, and says why (R-21 roles never
                        // see it: Recetar and Certificado only exist for the professions that prescribe).
                        val verbs = listOfNotNull(
                            if (canPrescribe) {
                                DocumentAction(
                                    Res.string.consultation_verb_prescribe, Res.drawable.ic_pharmacy,
                                    disabledReason = gapsText.takeIf { !canIssue }?.let { stringResource(Res.string.prescribe_needs_profile, it) },
                                ) { prescribeRequests++ }
                            } else null,
                            if (limitFor(current) != null) {
                                DocumentAction(
                                    Res.string.consultation_verb_certificate, Res.drawable.ic_description,
                                    disabledReason = when {
                                        !canIssue -> stringResource(Res.string.profile_incomplete_notice, gapsText)
                                        current.diagnoses.isEmpty() -> stringResource(Res.string.certificate_needs_diagnosis)
                                        else -> null
                                    },
                                ) { certifying = current to null }
                            } else null,
                            if (clinic.myStaffType.recordsConsents) DocumentAction(Res.string.consultation_verb_consent, Res.drawable.ic_check) { consentRequests++ } else null,
                            onOrderExams?.let { DocumentAction(Res.string.consultation_verb_exams, Res.drawable.ic_science) { it(current.id) } },
                        )
                        Column {
                            ConsultationChain(
                                chain, onCorrect = { draft = current.toDraft() }, verbs = verbs,
                                justSaved = justSaved == current.id, onDismissSaved = { justSaved = null },
                            )
                            DocumentsToggle(
                                prescriptions = prescriptions.count { it.status == PrescriptionStatus.EMITIDA && it.consultationId in ids },
                                certificates = certs.size,
                                consents = consents.count { it.status != ConsentStatus.REVOCADO && it.consultationId in ids },
                                open = documentsOpen, onToggle = { documentsOpen = !documentsOpen },
                            )
                            Column(Modifier.padding(start = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (documentsOpen) certs.forEach { cert ->
                                    RestCertificateRow(
                                        cert, onPdf = { downloadPdf(cert) },
                                        onReplace = if (canIssue && cert.replacedById == null) ({ certifying = chain.first { it.id == cert.consultationId } to cert }) else null,
                                    )
                                }
                                PrescriptionSection(
                                    token, clinicId, document, documentType, prescriptions, ids, current.id,
                                    current.diagnoses.isNotEmpty(), canPrescribe, myEmail, clinic.isAdmin, snackbar, onChanged = { reload++ }, onSessionExpired,
                                    expanded = documentsOpen, newRequests = prescribeRequests, allergies = allergies, noKnownAllergies = noKnownAllergies, canIssue = canIssue,
                                )
                                ConsentSection(
                                    token, clinicId, document, consents, ids, current.id,
                                    clinic.myStaffType.recordsConsents, missingRepresentative, snackbar, onChanged = { reload++ }, onSessionExpired,
                                    expanded = documentsOpen, newRequests = consentRequests, onAddRepresentative = onAddRepresentative,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    draft?.let { initial ->
        // H16: a new consultation keeps a local draft; a correction doesn't (it starts from the stored version).
        val key = draftKey("consultation", myEmail, clinicId, document).takeIf { initial.replaces == null }
        ConsultationDialog(
            initial = initial,
            allergies = allergies,
            noKnownAllergies = noKnownAllergies,
            saving = saving,
            error = saveError,
            draftKey = key,
            onDismiss = { draft = null; saveError = null },
            onSave = { consultation ->
                saving = true
                saveError = null
                scope.launch {
                    val result = api.create(token, clinicId, document, consultation)
                    saving = false
                    when (result) {
                        is ApiResult.Ok -> { key?.let(localDrafts::clear); draft = null; reload++; justSaved = result.value.id }
                        // Someone corrected it first: show theirs; correcting again starts from the newest.
                        ApiResult.Conflict -> { draft = null; reload++; notify(Res.string.consultation_already_corrected) }
                        ApiResult.SessionExpired -> { draft = null; onSessionExpired() }
                        ApiResult.Rejected -> saveError = getString(Res.string.save_rejected)
                        ApiResult.Failed -> saveError = getString(Res.string.save_failed_offline)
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
            error = saveError,
            onDismiss = { certifying = null; saveError = null },
            onIssue = { cert ->
                saving = true
                saveError = null
                scope.launch {
                    val result = certificateApi.issue(token, clinicId, document, cert)
                    saving = false
                    when (result) {
                        is ApiResult.Ok -> { certifying = null; reload++; notify(Res.string.rest_certificate_issued) }
                        ApiResult.Conflict -> { certifying = null; reload++; notify(Res.string.rest_certificate_already_annulled) }
                        ApiResult.SessionExpired -> { certifying = null; onSessionExpired() }
                        ApiResult.Rejected -> saveError = getString(Res.string.save_rejected)
                        ApiResult.Failed -> saveError = getString(Res.string.save_failed_offline)
                    }
                }
            },
        )
    }
}

/** The current version of a consultation, with its [verbs], and, on demand, the ones it replaced. */
@Composable
private fun ConsultationChain(
    chain: List<Consultation>,
    onCorrect: () -> Unit,
    verbs: List<DocumentAction>,
    justSaved: Boolean,
    onDismissSaved: () -> Unit,
) {
    var showOlder by remember { mutableStateOf(false) }
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(justSaved) { if (justSaved) bring.bringIntoView() }
    Column(Modifier.bringIntoViewRequester(bring)) {
        ConsultationCard(chain.first(), replacedAt = null, onCorrect = onCorrect, verbs = verbs, justSaved = justSaved, onDismissSaved = onDismissSaved)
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

/**
 * One version. [replacedAt] marks it as replaced (R-12) and mutes it; only the current one can be corrected and has
 * [verbs], a [DocumentActions] row under its content. [justSaved]: it was just written, so «Consulta guardada · ¿Qué
 * sigue?» sits above the verbs until [onDismissSaved] (✕).
 */
@Composable
private fun ConsultationCard(
    c: Consultation,
    replacedAt: Long?,
    onCorrect: (() -> Unit)?,
    verbs: List<DocumentAction> = emptyList(),
    justSaved: Boolean = false,
    onDismissSaved: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (replacedAt == null) colors.surfaceContainerLowest else colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row {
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
                    c.diagnoses.forEach { d ->
                        Text(
                            stringResource(Res.string.consultation_diagnosis_line, d.code, d.description, stringResource(d.kind.label)),
                            style = typography.bodyMedium,
                        )
                    }
                }
                OverflowMenu(listOfNotNull(onCorrect?.let { MenuAction(Res.string.consultation_correct, onClick = it) }))
            }
            // D1: the card reads as reason · who/when · diagnoses; the rest of the note folds behind «Ver detalle».
            val details = listOf(
                Res.string.consultation_history to c.history,
                Res.string.consultation_current_illness to c.currentIllness,
                Res.string.consultation_vitals to vitalsText(c.vitals),
                Res.string.consultation_exam to c.exam,
                Res.string.consultation_plan to c.plan,
            ).filter { !it.second.isNullOrBlank() }
            if (details.isNotEmpty()) {
                var open by rememberSaveable { mutableStateOf(false) }
                val state = stringResource(if (open) Res.string.state_expanded else Res.string.state_collapsed)
                TextButton(
                    onClick = { open = !open },
                    contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
                    modifier = Modifier.offset(x = (-12).dp).semantics { stateDescription = state },
                ) {
                    Icon(painterResource(if (open) Res.drawable.ic_expand_more else Res.drawable.ic_chevron_right), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(if (open) Res.string.consultation_hide_detail else Res.string.consultation_show_detail))
                }
                if (open) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        details.forEach { (label, value) -> LabeledValue(label, value) }
                    }
                }
            }
            if (justSaved) {
                // E4: right after «Guardar consulta», the next step is one click away on the card itself.
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(Res.drawable.ic_check), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(if (verbs.isEmpty()) Res.string.consultation_saved else Res.string.consultation_saved_next),
                        style = typography.labelLarge, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    IconButton(onClick = onDismissSaved) { Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.action_close)) }
                }
            }
            DocumentActions(verbs, Modifier.padding(top = if (justSaved) 0.dp else 8.dp))
        }
    }
}

/**
 * «▸ 1 receta · 1 certificado · 1 consentimiento» under a consultation: what was issued from it, collapsed until
 * clicked. Nothing is drawn when nothing was issued.
 */
@Composable
private fun DocumentsToggle(prescriptions: Int, certificates: Int, consents: Int, open: Boolean, onToggle: () -> Unit) {
    val parts = listOfNotNull(
        prescriptions.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.consultation_documents_prescriptions, it, it) },
        certificates.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.consultation_documents_certificates, it, it) },
        consents.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.consultation_documents_consents, it, it) },
    )
    if (parts.isEmpty()) return
    TextButton(onClick = onToggle, contentPadding = ButtonDefaults.TextButtonWithIconContentPadding) {
        Icon(painterResource(if (open) Res.drawable.ic_expand_more else Res.drawable.ic_chevron_right), null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(parts.joinToString(" · "))
    }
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
private enum class ConsultationStep(override val title: StringResource, override val hint: StringResource) : DialogStep {
    REASON(Res.string.consultation_step_reason, Res.string.consultation_step_reason_hint),
    VITALS(Res.string.consultation_step_vitals, Res.string.consultation_step_vitals_hint),
    EXAM(Res.string.consultation_step_exam, Res.string.consultation_step_exam_hint),
    DIAGNOSES(Res.string.consultation_step_diagnoses, Res.string.consultation_step_diagnoses_hint),
    PLAN(Res.string.consultation_step_plan, Res.string.consultation_step_plan_hint),
    /** R-12: what will be stored, before saving it for good. */
    REVIEW(Res.string.review_step, Res.string.review_step_hint),
}

/** A [StepDialog]'s content width when the window is 600dp or wider: fields go in two columns from here. */
internal val TwoColumnDialog = 480.dp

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

/**
 * New consultation or correction ([ConsultationDraft.replaces]), [allergies] on top; [onSave] gets it cleaned and
 * valid. It ends on a [ReviewStep] of what will be stored (R-12). [error] is why the last save failed.
 *
 * With a [draftKey] (new consultations only, H16) what is typed is kept in [localDrafts] a second after the last
 * change, and a draft found on opening is offered at the top of the first step; discarding the form drops it.
 */
@Composable
private fun ConsultationDialog(
    initial: ConsultationDraft,
    allergies: String?,
    noKnownAllergies: Boolean,
    saving: Boolean,
    error: String?,
    draftKey: String?,
    onDismiss: () -> Unit,
    onSave: (Consultation) -> Unit,
) {
    var d by remember { mutableStateOf(initial) }
    val flow = remember { StepFlow(ConsultationStep.REASON) }
    val step = flow.step
    var query by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }
    var attendedValid by remember { mutableStateOf(true) }
    var offered by remember { mutableStateOf(draftKey?.let { localDrafts[it] }) }
    LaunchedEffect(d) {
        if (draftKey == null || d == initial) return@LaunchedEffect
        delay(1_000)
        localDrafts.put(draftKey, WireJson.encodeToString(ConsultationDraft.serializer(), d), Clock.System.now().toEpochMilliseconds())
    }
    val errors = d.errors(Clock.System.now().toEpochMilliseconds())
    fun errorOf(s: ConsultationStep) = errors.firstOrNull { it.step == s && flow.showsErrors(s) }?.message
    fun errorOf(e: ConsultationError) = e.message.takeIf { e in errors && flow.showsErrors(e.step) }
    val cancel: () -> Unit = { if (d != initial) confirmDiscard = true else onDismiss() }

    StepDialog(
        title = stringResource(if (initial.replaces == null) Res.string.consultation_new else Res.string.consultation_correct_title),
        flow = flow,
        steps = ConsultationStep.entries,
        // H11: a half-typed visit day blocks saving instead of storing the previous one.
        invalid = errors.mapTo(HashSet()) { it.step } + setOfNotNull(ConsultationStep.REASON.takeIf { !attendedValid }),
        error = error,
        saveLabel = stringResource(if (initial.replaces == null) Res.string.consultation_save else Res.string.consultation_save_correction),
        saving = saving,
        onCancel = cancel,
        onSave = { onSave(d.toConsultation()) },
        review = true,
        header = { AllergyStrip(allergies, noKnownAllergies, Modifier.padding(bottom = 8.dp)) }, // R-43: in sight on every step
    ) {
        // R-12: say up front that the original is kept.
        if (initial.replaces != null && step != ConsultationStep.REVIEW) {
            Text(stringResource(Res.string.consultation_correct_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
        }
        when (step) {
            ConsultationStep.REASON -> {
                offered?.let { found ->
                    DraftNotice(
                        found.savedAt,
                        onRecover = {
                            runCatching { WireJson.decodeFromString(ConsultationDraft.serializer(), found.json) }.onSuccess { d = it }
                            offered = null
                        },
                        onDiscard = {
                            offered = null
                            draftKey?.let { localDrafts.clear(it) }
                        },
                        Modifier.padding(bottom = 12.dp),
                    )
                }
                Field(d.reason, { d = d.copy(reason = it) }, Res.string.consultation_reason, errorOf(ConsultationError.REASON_REQUIRED))
                // R-11: to record a past visit; never ahead of today. When it was recorded is kept apart (createdAt).
                val now = Clock.System.now().toEpochMilliseconds()
                DateField(
                    localDay(d.attendedAt ?: now), { d = d.withAttendedOn(it, now) }, stringResource(Res.string.consultation_attended_on),
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    error = errorOf(ConsultationError.ATTENDED_IN_FUTURE)?.let { stringResource(it) },
                    supporting = stringResource(Res.string.consultation_attended_hint),
                    max = localDay(now),
                    required = true,
                    showErrors = flow.showsErrors(ConsultationStep.REASON),
                    onValidityChange = { attendedValid = it },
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
                BoxWithConstraints {
                    // Two columns once the dialog is at its full width (window 600dp or more).
                    val perRow = if (maxWidth >= TwoColumnDialog) 2 else 1
                    Column {
                        Vital.entries.chunked(perRow).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { v ->
                                    Box(Modifier.weight(1f)) {
                                        Field(
                                            d.vitals[v].orEmpty(), { d = d.copy(vitals = d.vitals + (v to it)) }, v.label,
                                            keyboardType = if (v.decimal) KeyboardType.Decimal else KeyboardType.Number,
                                        )
                                    }
                                }
                            }
                        }
                    }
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
            ConsultationStep.REVIEW -> {
                val c = d.toConsultation()
                val attended = c.attendedAt
                val kinds = DiagnosisKind.entries.associateWith { stringResource(it.label) }
                // R-12: a correction says what happens to the original; a new one, how it is corrected later.
                ReviewStep(
                    stringResource(if (initial.replaces == null) Res.string.review_note_consultation else Res.string.consultation_correct_hint),
                    listOf(
                        Res.string.consultation_reason to c.reason,
                        Res.string.consultation_attended_on to when {
                            attended == null -> localDay(Clock.System.now().toEpochMilliseconds()).display()
                            c.attendedDayOnly -> localDay(attended).display()
                            else -> displayTime(attended)
                        },
                        Res.string.consultation_transcribed to stringResource(Res.string.review_yes).takeIf { c.transcribedFromPaper },
                        Res.string.consultation_current_illness to c.currentIllness,
                        Res.string.consultation_history to c.history,
                    ) + Vital.entries.map { it.label to d.vitals[it]?.trim() } + listOf(
                        Res.string.consultation_exam to c.exam,
                        Res.string.consultation_step_diagnoses to c.diagnoses.joinToString("\n") { "${it.code} ${it.description} (${kinds[it.kind]})" },
                        Res.string.consultation_plan to c.plan,
                    ),
                )
            }
        }
    }

    if (confirmDiscard) {
        DiscardDialog(
            stringResource(Res.string.consultation_discard_title),
            onKeepEditing = { confirmDiscard = false },
            onDiscard = { draftKey?.let { localDrafts.clear(it) }; onDismiss() },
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
    modifier: Modifier = Modifier,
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
        modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
    )
}
