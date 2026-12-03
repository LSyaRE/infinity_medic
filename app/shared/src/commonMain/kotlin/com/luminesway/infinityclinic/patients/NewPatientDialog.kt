package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.ui.ConfirmDialog
import demo1.app.shared.generated.resources.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/** The form is split in short steps so registering doesn't feel like a wall of fields. */
enum class NewPatientStep(val title: StringResource, val hint: StringResource) {
    IDENTITY(Res.string.new_patient_step_identity, Res.string.new_patient_step_identity_hint),
    CONTACT(Res.string.new_patient_step_contact, Res.string.new_patient_step_contact_hint),
    EMERGENCY(Res.string.new_patient_step_emergency, Res.string.new_patient_step_emergency_hint),
    HEALTH(Res.string.new_patient_step_health, Res.string.new_patient_step_health_hint),
}

/** Where each validation problem is shown: its step and its message. */
val PatientError.step: NewPatientStep
    get() = when (this) {
        PatientError.EMAIL_INVALID -> NewPatientStep.CONTACT
        PatientError.BLOOD_TYPE_INVALID -> NewPatientStep.HEALTH
        else -> NewPatientStep.IDENTITY
    }

val PatientError.message: StringResource
    get() = when (this) {
        PatientError.DOCUMENT_TAKEN -> Res.string.new_patient_document_taken
        PatientError.DOCUMENT_INVALID -> Res.string.new_patient_document_invalid
        PatientError.BIRTH_DATE_FUTURE -> Res.string.new_patient_birth_future
        PatientError.EMAIL_INVALID -> Res.string.new_patient_email_invalid
        PatientError.NAME_TOO_LONG -> Res.string.new_patient_name_too_long
        else -> Res.string.new_patient_required
    }

private val DocumentType.label: StringResource
    get() = when (this) {
        DocumentType.CEDULA -> Res.string.document_type_cedula
        DocumentType.PASAPORTE -> Res.string.document_type_pasaporte
        DocumentType.REFUGIADO -> Res.string.document_type_refugiado
    }

internal fun LocalDate.display(): String =
    "${day.toString().padStart(2, '0')}/${month.number.toString().padStart(2, '0')}/$year"

private fun String.orNull(): String? = trim().ifEmpty { null }

/**
 * New patient form in a modal, one short step at a time. UI only: the caller decides where the patient goes.
 * Only identification is required; the other steps can be passed with "Siguiente" and filled in later.
 * The caller closes it once the server confirms; while [saving], the save button is disabled.
 * Clicking outside doesn't close it, so typed data isn't lost by accident; Esc and "Cancelar" do.
 * With [branches], the user picks the one registering the patient ([initialBranchId] preselected); it is required.
 * R-01: the name is asked in four fields, as on the cédula; [initialName] (what was typed in search) goes whole into
 * the first surname, for the user to move if needed.
 * R-02: the document comes with its type, cédula by default; a cédula is checked with its check digit.
 * Without [showClinical] (R-21: reception and administration) the health step is left out; the server rejects it anyway.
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
) {
    var step by remember { mutableStateOf(NewPatientStep.IDENTITY) }
    var firstSurname by remember { mutableStateOf(initialName) }
    var secondSurname by remember { mutableStateOf("") }
    var firstName by remember { mutableStateOf("") }
    var middleName by remember { mutableStateOf("") }
    var document by remember { mutableStateOf("") }
    var documentType by remember { mutableStateOf(DocumentType.CEDULA) }
    var birthDate by remember { mutableStateOf<LocalDate?>(null) }
    var sex by remember { mutableStateOf<Sex?>(null) }
    var phone by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var emergencyName by remember { mutableStateOf("") }
    var emergencyRelation by remember { mutableStateOf("") }
    var emergencyPhone by remember { mutableStateOf("") }
    var bloodType by remember { mutableStateOf<String?>(null) }
    var allergies by remember { mutableStateOf("") }
    var conditions by remember { mutableStateOf("") }
    var medications by remember { mutableStateOf("") }
    var branchId by remember { mutableStateOf(initialBranchId) }
    // A step shows its errors only after the user tried to leave it, then they update live while fixing.
    var attempted by remember { mutableStateOf(emptySet<NewPatientStep>()) }
    var pickingDate by remember { mutableStateOf(false) }
    val today = remember { today() }
    val errors = validateNewPatient(
        firstSurname, secondSurname, firstName, middleName, document, birthDate, sex, email, existingDocuments, today,
        branchId = branchId, branchIds = branches.mapTo(HashSet()) { it.id }, documentType = documentType,
    )
    fun errorOf(vararg kinds: PatientError) = kinds.firstOrNull { it in errors && it.step in attempted }?.message

    // HEALTH is the last step, so dropping it keeps ordinals as indexes.
    val steps = if (showClinical) NewPatientStep.entries else NewPatientStep.entries - NewPatientStep.HEALTH
    val isLast = step == steps.last()
    val next: () -> Unit = next@{
        if (saving) return@next
        attempted = attempted + step
        val date = birthDate
        when {
            errors.any { it.step == step } -> Unit // stay and show this step's errors
            !isLast -> step = steps[step.ordinal + 1]
            errors.isEmpty() && date != null -> onSave(
                PatientSummary(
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
                    conditions = conditions.orNull(),
                    medications = medications.orNull(),
                    branchId = branchId,
                ),
            )
            // An earlier step went invalid after leaving it (e.g. edited back): send the user there.
            else -> step = errors.minOf { it.step }
        }
    }

    // Cancel / Esc with something typed asks first: re-typing a patient is the costly mistake here.
    val dirty = firstSurname != initialName || document.isNotEmpty() || birthDate != null || sex != null ||
        listOf(secondSurname, firstName, middleName, phone, email, address, emergencyName, emergencyRelation, emergencyPhone, allergies, conditions, medications)
            .any { it.isNotEmpty() } || bloodType != null
    var confirmDiscard by remember { mutableStateOf(false) }
    val cancel: () -> Unit = { if (dirty) confirmDiscard = true else onDismiss() }

    // Each step puts the cursor in its first field.
    val firstField = remember { FocusRequester() }
    LaunchedEffect(step) { runCatching { firstField.requestFocus() } }

    Dialog(
        onDismissRequest = cancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.padding(16.dp).widthIn(max = 520.dp).fillMaxWidth(),
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                Text(stringResource(Res.string.patients_create), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { (step.ordinal + 1f) / steps.size },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(Res.string.new_patient_step, step.ordinal + 1, steps.size, stringResource(step.title)),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(step.hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))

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
                        FormField(
                            document, { document = it }, stringResource(Res.string.new_patient_document),
                            error = errorOf(PatientError.DOCUMENT_REQUIRED, PatientError.DOCUMENT_INVALID, PatientError.DOCUMENT_TAKEN),
                        )
                        // Read-only: the date comes from the picker, so it is always a real date.
                        val dateClicks = remember { MutableInteractionSource() }
                        LaunchedEffect(dateClicks) {
                            dateClicks.interactions.collect { if (it is PressInteraction.Release) pickingDate = true }
                        }
                        val age = birthDate?.takeIf { it <= today }?.let { PatientSummary("", "", "", it).ageOn(today) }
                        FormField(
                            birthDate?.display().orEmpty(), {}, stringResource(Res.string.new_patient_birth_date),
                            error = errorOf(PatientError.BIRTH_DATE_REQUIRED, PatientError.BIRTH_DATE_FUTURE),
                            supporting = age?.let { stringResource(Res.string.new_patient_age, it) },
                            readOnly = true,
                            interactionSource = dateClicks,
                            trailingIcon = {
                                IconButton(onClick = { pickingDate = true }) {
                                    Icon(painterResource(Res.drawable.ic_event), stringResource(Res.string.new_patient_pick_date))
                                }
                            },
                        )
                        ChipField(stringResource(Res.string.new_patient_sex), errorOf(PatientError.SEX_REQUIRED)) {
                            listOf(Sex.FEMALE to Res.string.new_patient_sex_female, Sex.MALE to Res.string.new_patient_sex_male)
                                .forEach { (value, label) ->
                                    FilterChip(selected = sex == value, onClick = { sex = value }, label = { Text(stringResource(label)) })
                                }
                        }
                        if (branches.isNotEmpty()) {
                            ChipField(stringResource(Res.string.new_patient_branch), errorOf(PatientError.BRANCH_REQUIRED)) {
                                branches.forEach { branch ->
                                    FilterChip(selected = branchId == branch.id, onClick = { branchId = branch.id }, label = { Text(branch.name) })
                                }
                            }
                        }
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
                            allergies, { allergies = it }, stringResource(Res.string.new_patient_allergies),
                            singleLine = false, modifier = Modifier.focusRequester(firstField),
                        )
                        FormField(conditions, { conditions = it }, stringResource(Res.string.new_patient_conditions), singleLine = false)
                        FormField(medications, { medications = it }, stringResource(Res.string.new_patient_medications), singleLine = false)
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    TextButton(onClick = cancel) { Text(stringResource(Res.string.action_cancel)) }
                    Spacer(Modifier.weight(1f))
                    if (step != steps.first()) {
                        OutlinedButton(onClick = { step = steps[step.ordinal - 1] }) { Text(stringResource(Res.string.action_back)) }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(onClick = next, enabled = !saving) {
                        Text(stringResource(if (isLast) Res.string.new_patient_save else Res.string.action_next))
                    }
                }
            }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = stringResource(Res.string.discard_patient_title),
            body = stringResource(Res.string.discard_patient_body),
            confirmLabel = stringResource(Res.string.action_discard),
            dismissLabel = stringResource(Res.string.action_keep_editing),
            onDismiss = { confirmDiscard = false },
            onConfirm = onDismiss,
        )
    }
    if (pickingDate) {
        val todayMillis = remember(today) { today.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds() }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = birthDate?.atStartOfDayIn(TimeZone.UTC)?.toEpochMilliseconds(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMillis
                override fun isSelectableYear(year: Int) = year <= today.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        birthDate = Instant.fromEpochMilliseconds(it).toLocalDateTime(TimeZone.UTC).date
                    }
                    pickingDate = false
                }) { Text(stringResource(Res.string.new_patient_date_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { pickingDate = false }) { Text(stringResource(Res.string.action_cancel)) }
            },
        ) { DatePicker(state) }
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
    interactionSource: MutableInteractionSource? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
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
        trailingIcon = trailingIcon,
        interactionSource = interactionSource,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            // Desktop: Enter in a step's last field moves on, like the keyboard "Done" key on mobile.
            if (onDone != null && event.key == Key.Enter && event.type == KeyEventType.KeyDown) { onDone(); true } else false
        },
    )
}
