package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DialogStep
import com.luminesway.infinityclinic.ui.StepDialog
import com.luminesway.infinityclinic.ui.StepFlow
import com.luminesway.infinityclinic.resources.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The form is split in short steps so registering doesn't feel like a wall of fields. Only identification (and the
 * representative, when there is one) is required: the patient can be saved from there and the rest is [optional].
 */
enum class NewPatientStep(
    override val title: StringResource,
    override val hint: StringResource,
    override val optional: Boolean = false,
) : DialogStep {
    IDENTITY(Res.string.new_patient_step_identity, Res.string.new_patient_step_identity_hint),
    /** R-06: only shown for minors and the legally incapable. */
    REPRESENTATIVE(Res.string.new_patient_step_representative, Res.string.new_patient_step_representative_hint),
    CONTACT(Res.string.new_patient_step_contact, Res.string.new_patient_step_contact_hint, optional = true),
    EMERGENCY(Res.string.new_patient_step_emergency, Res.string.new_patient_step_emergency_hint, optional = true),
    HEALTH(Res.string.new_patient_step_health, Res.string.new_patient_step_health_hint, optional = true),
}

/** Where each validation problem is shown: its step and its message. */
val PatientError.step: NewPatientStep
    get() = when (this) {
        PatientError.EMAIL_INVALID -> NewPatientStep.CONTACT
        PatientError.BLOOD_TYPE_INVALID, PatientError.ALLERGIES_CONFLICT -> NewPatientStep.HEALTH
        PatientError.REPRESENTATIVE_REQUIRED, PatientError.REPRESENTATIVE_DOCUMENT_INVALID -> NewPatientStep.REPRESENTATIVE
        else -> NewPatientStep.IDENTITY
    }

val PatientError.message: StringResource
    get() = when (this) {
        PatientError.DOCUMENT_TAKEN -> Res.string.new_patient_document_taken
        PatientError.DOCUMENT_INVALID, PatientError.REPRESENTATIVE_DOCUMENT_INVALID -> Res.string.new_patient_document_invalid
        PatientError.BIRTH_DATE_FUTURE -> Res.string.new_patient_birth_future
        PatientError.EMAIL_INVALID -> Res.string.new_patient_email_invalid
        PatientError.NAME_TOO_LONG -> Res.string.new_patient_name_too_long
        else -> Res.string.new_patient_required
    }

internal val DocumentType.label: StringResource
    get() = when (this) {
        DocumentType.CEDULA -> Res.string.document_type_cedula
        DocumentType.PASAPORTE -> Res.string.document_type_pasaporte
        DocumentType.REFUGIADO -> Res.string.document_type_refugiado
        DocumentType.SIN_DOCUMENTO -> Res.string.document_type_sin_documento
    }

internal fun LocalDate.display(): String =
    "${day.toString().padStart(2, '0')}/${month.number.toString().padStart(2, '0')}/$year"

private fun String.orNull(): String? = trim().ifEmpty { null }

/**
 * The form's steps, in order. R-21: without [showClinical] (reception, administration) there is no health step.
 * R-06: the representative step only when [withRepresentative] (see [needsRepresentative]).
 */
internal fun patientSteps(showClinical: Boolean, withRepresentative: Boolean): List<NewPatientStep> =
    NewPatientStep.entries.filter {
        (showClinical || it != NewPatientStep.HEALTH) && (withRepresentative || it != NewPatientStep.REPRESENTATIVE)
    }

/**
 * New patient form in a modal, one short step at a time. UI only: the caller decides where the patient goes.
 * Only identification is required: "Guardar paciente" is on every step, enabled once it is valid; the other steps can
 * be reached with "Siguiente" or the step list and filled in now or later.
 * The caller closes it once the server confirms; while [saving], the save button is disabled.
 * Clicking outside doesn't close it, so typed data isn't lost by accident; Esc and "Cancelar" do.
 * With [branches], the user picks the one registering the patient ([initialBranchId] preselected); it is required.
 * R-01: the name is asked in four fields, as on the cédula; [initialName] (what was typed in search) goes whole into
 * the first surname, for the user to move if needed.
 * R-02: the document comes with its type, cédula by default; a cédula is checked with its check digit.
 * R-06: a minor, or a patient marked legally incapable, gets a step for the legal representative, all of it required.
 * Their document may be a cédula, passport or refugee card (F3, R-02), never "without document": who signs must be identified.
 * Without [showClinical] (R-21: reception and administration) the health step is left out; the server rejects it anyway.
 *
 * With [editing], the same steps edit that patient, prefilled: the branch stays (the server keeps it); a corrected
 * document is confirmed first, since the old one stays reserved for this patient (A16, R-02, R-03);
 * the representative is required under the same rule as on creation (R-06), and the server keeps the version it
 * replaces in the change history (R-12, R-11). Pass no [branches] and no [existingDocuments] then.
 *
 * @param editing the patient to edit, as the caller sees it (already without clinical data for staff outside the
 * health chain); null registers a new one.
 * @param error why the last save failed (offline, rejected, document taken), shown above the buttons; null for none.
 * @param initialStep the step the form opens on (the baseline section opens [NewPatientStep.HEALTH]); ignored when
 * that step isn't offered, so reception never lands on the health step (R-21).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NewPatientDialog(
    initialName: String,
    existingDocuments: Set<String>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (PatientSummary) -> Unit,
    branches: List<Branch> = emptyList(),
    initialBranchId: Long? = null,
    showClinical: Boolean = true,
    editing: PatientSummary? = null,
    error: String? = null,
    initialStep: NewPatientStep = NewPatientStep.IDENTITY,
) {
    val p = editing
    // A08/A16 (R-12): made once, so a save sent again after a lost answer is the same patient, not a second one.
    val uid = remember { p?.uid ?: newUid() }
    var confirmDocument by remember { mutableStateOf<PatientSummary?>(null) }
    val save: (PatientSummary) -> Unit = { if (p != null && it.document != p.document) confirmDocument = it else onSave(it) }
    val flow = remember {
        val offered = patientSteps(showClinical, needsRepresentative(p?.birthDate, p?.legallyIncapable ?: false, today()))
        StepFlow(initialStep.takeIf { it in offered } ?: NewPatientStep.IDENTITY)
    }
    val step = flow.step
    var firstSurname by remember { mutableStateOf(p?.firstSurname ?: initialName) }
    var secondSurname by remember { mutableStateOf(p?.secondSurname.orEmpty()) }
    var firstName by remember { mutableStateOf(p?.firstName.orEmpty()) }
    var middleName by remember { mutableStateOf(p?.middleName.orEmpty()) }
    var document by remember { mutableStateOf(p?.document.orEmpty()) }
    // R-02: a record from before document types has none; editing asks for it instead of assuming a cédula.
    var documentType by remember { mutableStateOf(if (p == null) DocumentType.CEDULA else p.documentType) }
    var birthDate by remember { mutableStateOf(p?.birthDate) }
    var sex by remember { mutableStateOf(p?.sex) }
    var phone by remember { mutableStateOf(p?.phone.orEmpty()) }
    var email by remember { mutableStateOf(p?.email.orEmpty()) }
    var address by remember { mutableStateOf(p?.address.orEmpty()) }
    var emergencyName by remember { mutableStateOf(p?.emergencyName.orEmpty()) }
    var emergencyRelation by remember { mutableStateOf(p?.emergencyRelation.orEmpty()) }
    var emergencyPhone by remember { mutableStateOf(p?.emergencyPhone.orEmpty()) }
    var bloodType by remember { mutableStateOf(p?.bloodType) }
    var allergies by remember { mutableStateOf(p?.allergies.orEmpty()) }
    // H17: asked and none known, not the same as never asked; checking it clears the allergies, typing them unchecks it.
    var noKnownAllergies by remember { mutableStateOf(p?.noKnownAllergies ?: false) }
    var conditions by remember { mutableStateOf(p?.conditions.orEmpty()) }
    var medications by remember { mutableStateOf(p?.medications.orEmpty()) }
    var branchId by remember { mutableStateOf(p?.branchId ?: initialBranchId) }
    var legallyIncapable by remember { mutableStateOf(p?.legallyIncapable ?: false) }
    var catastrophic by remember { mutableStateOf(p?.catastrophic ?: false) }
    var representativeName by remember { mutableStateOf(p?.representativeName.orEmpty()) }
    var representativeDocument by remember { mutableStateOf(p?.representativeDocument.orEmpty()) }
    // R-06, R-02 (F3): a cédula, passport or refugee card; records from before F3 have none, which means a cédula.
    var representativeDocumentType by remember { mutableStateOf(p?.representativeDocumentType ?: DocumentType.CEDULA) }
    var representativeRelation by remember { mutableStateOf(p?.representativeRelation.orEmpty()) }
    var representativePhone by remember { mutableStateOf(p?.representativePhone.orEmpty()) }
    val today = remember { today() }
    val withRepresentative = needsRepresentative(birthDate, legallyIncapable, today)
    // Typed representative data is dropped (not validated, not saved) once the step no longer applies.
    fun rep(value: String) = if (withRepresentative) value else ""
    val errors = validateNewPatient(
        firstSurname, secondSurname, firstName, middleName, document, birthDate, sex, email, existingDocuments, today,
        branchId = branchId, branchIds = branches.mapTo(HashSet()) { it.id }, documentType = documentType,
        legallyIncapable = legallyIncapable, representativeName = rep(representativeName),
        representativeDocument = rep(representativeDocument), representativeRelation = rep(representativeRelation),
        representativePhone = rep(representativePhone), representativeDocumentType = representativeDocumentType,
    )
    // A step shows its errors only after the user tried to leave it, then they update live while fixing.
    fun errorOf(vararg kinds: PatientError) = kinds.firstOrNull { it in errors && flow.showsErrors(it.step) }?.message

    val steps = patientSteps(showClinical, withRepresentative)
    // H11: a half-typed birth date keeps the first step invalid, so the previous date is never saved in silence.
    var birthDateValid by remember { mutableStateOf(true) }
    val invalid = errors.mapTo(HashSet()) { it.step } + setOfNotNull(NewPatientStep.IDENTITY.takeIf { !birthDateValid })
    val saveValid: () -> Unit = saveValid@{
        val date = birthDate ?: return@saveValid
        // Editing keeps what the form doesn't show (clinic, branch name...); a reviewed name no longer needs review (R-01).
        save(
            (p ?: PatientSummary("", "", "", date)).copy(
                uid = uid,
                nameNeedsReview = false,
                firstSurname = cleanName(firstSurname),
                secondSurname = cleanName(secondSurname).ifEmpty { null },
                firstName = cleanName(firstName),
                middleName = cleanName(middleName).ifEmpty { null },
                document = document.trim(),
                documentType = documentType,
                birthDate = date,
                phone = phone.orNull(),
                email = email.orNull(),
                sex = sex,
                address = address.orNull(),
                emergencyName = emergencyName.orNull(),
                emergencyRelation = emergencyRelation.orNull(),
                emergencyPhone = emergencyPhone.orNull(),
                bloodType = bloodType,
                allergies = allergies.orNull(),
                noKnownAllergies = noKnownAllergies && allergies.isBlank(),
                conditions = conditions.orNull(),
                medications = medications.orNull(),
                branchId = branchId,
                legallyIncapable = legallyIncapable,
                catastrophic = catastrophic,
                representativeName = cleanName(rep(representativeName)).ifEmpty { null },
                representativeDocument = rep(representativeDocument).orNull(),
                representativeRelation = rep(representativeRelation).orNull(),
                representativePhone = rep(representativePhone).orNull(),
                representativeDocumentType = representativeDocumentType.takeIf { withRepresentative },
            ),
        )
    }
    // Enter / Done in a step's last field: on to the next step, or save on the last one.
    val next: () -> Unit = {
        if (!saving) {
            if (step == steps.last()) { if (flow.finish(steps, invalid)) saveValid() } else flow.next(steps, invalid)
        }
    }

    // Cancel / Esc with something changed asks first: re-typing a patient is the costly mistake here.
    val fields = listOf(
        firstSurname, secondSurname, firstName, middleName, document, documentType, birthDate, sex, phone, email, address,
        emergencyName, emergencyRelation, emergencyPhone, bloodType, allergies, noKnownAllergies, conditions, medications, branchId,
        legallyIncapable, catastrophic, representativeName, representativeDocument, representativeRelation, representativePhone,
        representativeDocumentType,
    )
    val initialFields = remember { fields }
    val dirty = fields != initialFields
    var confirmDiscard by remember { mutableStateOf(false) }
    val cancel: () -> Unit = { if (dirty) confirmDiscard = true else onDismiss() }

    // Each step puts the cursor in its first field.
    val firstField = remember { FocusRequester() }
    LaunchedEffect(step) { runCatching { firstField.requestFocus() } }

    StepDialog(
        title = stringResource(if (p == null) Res.string.patients_create else Res.string.patient_edit_title),
        flow = flow,
        steps = steps,
        invalid = invalid,
        saveLabel = stringResource(if (p == null) Res.string.new_patient_save else Res.string.action_save_changes),
        saving = saving,
        onCancel = cancel,
        onSave = saveValid,
        error = error,
        saveFromFirstStep = true,
    ) {
        when (step) {
            NewPatientStep.IDENTITY -> {
                // Too long is flagged on every part, since the error doesn't say which one.
                FormField(
                    firstSurname, { firstSurname = it }, stringResource(Res.string.new_patient_first_surname),
                    error = errorOf(PatientError.FIRST_SURNAME_REQUIRED, PatientError.NAME_TOO_LONG),
                    modifier = if (initialName.isBlank()) Modifier.focusRequester(firstField) else Modifier,
                )
                FormField(
                    secondSurname, { secondSurname = it }, stringResource(Res.string.new_patient_second_surname),
                    error = errorOf(PatientError.NAME_TOO_LONG),
                )
                FormField(
                    firstName, { firstName = it }, stringResource(Res.string.new_patient_first_name),
                    error = errorOf(PatientError.FIRST_NAME_REQUIRED, PatientError.NAME_TOO_LONG),
                    modifier = if (initialName.isBlank()) Modifier else Modifier.focusRequester(firstField),
                )
                FormField(
                    middleName, { middleName = it }, stringResource(Res.string.new_patient_middle_name),
                    error = errorOf(PatientError.NAME_TOO_LONG),
                )
                ChipField(stringResource(Res.string.new_patient_document_type), error = null) {
                    DocumentType.entries.forEach { type ->
                        FilterChip(selected = documentType == type, onClick = { documentType = type }, label = { Text(stringResource(type.label)) })
                    }
                }
                // R-02: without a document, the number is a temporary 17-digit code; say so instead of "invalid cédula".
                val temporary = documentType == DocumentType.SIN_DOCUMENTO
                FormField(
                    document, { document = it }, stringResource(Res.string.new_patient_document),
                    error = errorOf(PatientError.DOCUMENT_REQUIRED, PatientError.DOCUMENT_INVALID, PatientError.DOCUMENT_TAKEN)
                        ?.let { if (temporary && it == Res.string.new_patient_document_invalid) Res.string.new_patient_temporary_code else it },
                    supporting = if (temporary) stringResource(Res.string.new_patient_temporary_code) else null,
                )
                val age = birthDate?.takeIf { it <= today }?.let { PatientSummary("", "", "", it).ageOn(today) }
                DateField(
                    birthDate, { birthDate = it }, stringResource(Res.string.new_patient_birth_date),
                    Modifier.fillMaxWidth(),
                    error = errorOf(PatientError.BIRTH_DATE_REQUIRED, PatientError.BIRTH_DATE_FUTURE)?.let { stringResource(it) },
                    supporting = age?.let { stringResource(Res.string.new_patient_age, it) },
                    max = today,
                    required = true,
                    showErrors = flow.showsErrors(NewPatientStep.IDENTITY),
                    onValidityChange = { birthDateValid = it },
                )
                ChipField(stringResource(Res.string.new_patient_sex), errorOf(PatientError.SEX_REQUIRED)) {
                    listOf(Sex.FEMALE to Res.string.new_patient_sex_female, Sex.MALE to Res.string.new_patient_sex_male)
                        .forEach { (value, label) ->
                            FilterChip(selected = sex == value, onClick = { sex = value }, label = { Text(stringResource(label)) })
                        }
                }
                // R-06: an adult unable to decide for themselves also needs a representative.
                CheckboxRow(legallyIncapable, { legallyIncapable = it }, stringResource(Res.string.new_patient_legally_incapable))
                if (branches.isNotEmpty()) {
                    ChipField(stringResource(Res.string.new_patient_branch), errorOf(PatientError.BRANCH_REQUIRED)) {
                        branches.forEach { branch ->
                            FilterChip(selected = branchId == branch.id, onClick = { branchId = branch.id }, label = { Text(branch.name) })
                        }
                    }
                }
            }
            NewPatientStep.REPRESENTATIVE -> {
                fun missing(value: String) = errorOf(PatientError.REPRESENTATIVE_REQUIRED)?.takeIf { value.isBlank() }
                FormField(
                    representativeName, { representativeName = it }, stringResource(Res.string.new_patient_representative_name),
                    error = missing(representativeName), modifier = Modifier.focusRequester(firstField),
                )
                ChipField(stringResource(Res.string.new_patient_document_type), error = null) {
                    DocumentType.entries.filter { it != DocumentType.SIN_DOCUMENTO }.forEach { type ->
                        FilterChip(
                            selected = representativeDocumentType == type, onClick = { representativeDocumentType = type },
                            label = { Text(stringResource(type.label)) },
                        )
                    }
                }
                val cedula = representativeDocumentType == DocumentType.CEDULA
                FormField(
                    representativeDocument, { representativeDocument = it }, stringResource(Res.string.new_patient_representative_document),
                    // Only a cédula has digits to check; a passport or refugee card can only be too long.
                    error = missing(representativeDocument) ?: errorOf(PatientError.REPRESENTATIVE_DOCUMENT_INVALID)
                        ?.let { if (cedula) it else Res.string.new_patient_document_too_long },
                    keyboardType = if (cedula) KeyboardType.Number else KeyboardType.Text,
                )
                FormField(
                    representativeRelation, { representativeRelation = it }, stringResource(Res.string.new_patient_representative_relation),
                    error = missing(representativeRelation),
                )
                FormField(
                    representativePhone, { representativePhone = it }, stringResource(Res.string.new_patient_representative_phone),
                    error = missing(representativePhone), keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done, onDone = next,
                )
            }
            NewPatientStep.CONTACT -> {
                FormField(
                    phone, { phone = it }, stringResource(Res.string.new_patient_phone),
                    keyboardType = KeyboardType.Phone,
                    modifier = Modifier.focusRequester(firstField),
                )
                FormField(
                    email, { email = it }, stringResource(Res.string.new_patient_email),
                    error = errorOf(PatientError.EMAIL_INVALID),
                    keyboardType = KeyboardType.Email,
                )
                FormField(
                    address, { address = it }, stringResource(Res.string.new_patient_address),
                    imeAction = ImeAction.Done, onDone = next,
                )
            }
            NewPatientStep.EMERGENCY -> {
                FormField(
                    emergencyName, { emergencyName = it }, stringResource(Res.string.new_patient_emergency_name),
                    modifier = Modifier.focusRequester(firstField),
                )
                FormField(emergencyRelation, { emergencyRelation = it }, stringResource(Res.string.new_patient_emergency_relation))
                FormField(
                    emergencyPhone, { emergencyPhone = it }, stringResource(Res.string.new_patient_emergency_phone),
                    keyboardType = KeyboardType.Phone,
                    imeAction = ImeAction.Done, onDone = next,
                )
            }
            NewPatientStep.HEALTH -> {
                Text(
                    stringResource(Res.string.new_patient_blood_type),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BLOOD_TYPES.forEach { type ->
                        // Tap again to clear: "unknown" is a valid answer.
                        FilterChip(
                            selected = bloodType == type,
                            onClick = { bloodType = if (bloodType == type) null else type },
                            label = { Text(type) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                FormField(
                    allergies, { allergies = it; if (it.isNotBlank()) noKnownAllergies = false },
                    stringResource(Res.string.new_patient_allergies),
                    singleLine = false, modifier = Modifier.focusRequester(firstField),
                )
                CheckboxRow(
                    noKnownAllergies, { noKnownAllergies = it; if (it) allergies = "" },
                    stringResource(Res.string.allergies_none_known),
                )
                FormField(conditions, { conditions = it }, stringResource(Res.string.new_patient_conditions), singleLine = false)
                FormField(medications, { medications = it }, stringResource(Res.string.new_patient_medications), singleLine = false)
                // R-08: lists and documents will show the document instead of the name.
                CheckboxRow(catastrophic, { catastrophic = it }, stringResource(Res.string.new_patient_catastrophic))
            }
        }
    }

    confirmDocument?.let { corrected ->
        ConfirmDialog(
            title = stringResource(Res.string.patient_document_change_title),
            body = stringResource(Res.string.patient_document_change_body),
            confirmLabel = stringResource(Res.string.action_save_changes),
            onDismiss = { confirmDocument = null },
            onConfirm = { confirmDocument = null; onSave(corrected) },
        )
    }

    if (confirmDiscard) {
        DiscardDialog(
            stringResource(if (p == null) Res.string.discard_patient_title else Res.string.discard_clinic_title),
            onKeepEditing = { confirmDiscard = false },
            onDiscard = onDismiss,
            body = stringResource(Res.string.discard_patient_body),
        )
    }
}

/** A labeled choice between chips, with its [error] below in reserved space, like [FormField] for text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipField(label: String, error: StringResource?, chips: @Composable FlowRowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(label, style = MaterialTheme.typography.labelLarge, color = if (error != null) colors.error else colors.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = chips)
    Text(error?.let { stringResource(it) }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = colors.error)
}

@Composable
private fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: StringResource? = null,
    supporting: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
    readOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val message = error?.let { stringResource(it) } ?: supporting
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        readOnly = readOnly,
        isError = error != null,
        supportingText = { Text(message.orEmpty()) }, // always reserved, so fields don't jump when errors appear
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            // Desktop: Enter in a step's last field moves on, like the keyboard "Done" key on mobile.
            if (onDone != null && event.key == Key.Enter && event.type == KeyEventType.KeyDown) { onDone(); true } else false
        },
    )
}
