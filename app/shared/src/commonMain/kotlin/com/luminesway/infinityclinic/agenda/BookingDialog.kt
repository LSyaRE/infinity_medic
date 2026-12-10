package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.matches
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.ChoiceField
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.hhmm
import com.luminesway.infinityclinic.ui.PatientRow
import com.luminesway.infinityclinic.ui.AddPatientOption
import com.luminesway.infinityclinic.ui.optionKeys
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Books an appointment (F8), or with [rescheduling] moves that one to another slot of the same professional and
 * branch. Fields in order: patient → professional → branch → day → free slot → note for reception (R-21: never
 * clinical). Opened from the patient's file, the patient comes filled in; from a free slot of the agenda, everything
 * but the patient; a branch in [initial] is kept for any professional who works there. Only professionals and branches the account may book are offered ([seesAppointment], R-21). If the
 * slot was just taken (409), the slots reload and it says so above the buttons, like any failure. Closing it with
 * something picked or typed asks to discard first; while it saves nothing else can be pressed.
 *
 * @param patients whom to pick from; unused when [initial] already names the patient.
 * @param onBooked runs with the appointment as stored, after the server accepted it.
 * @param onAddPatient opens the new-patient form prefilled with the typed name, from the picker's last option
 *   «Agregar nuevo paciente «…»»; the caller runs the callback with the patient once saved, and they get picked here.
 *   Null leaves the option out.
 */
@Composable
fun BookingDialog(
    token: String,
    clinic: Clinic,
    me: String,
    initial: BookingDraft,
    patients: List<PatientSummary>,
    onDismiss: () -> Unit,
    onBooked: (Appointment) -> Unit,
    onSessionExpired: () -> Unit,
    rescheduling: Appointment? = null,
    onAddPatient: ((name: String, onCreated: (PatientSummary) -> Unit) -> Unit)? = null,
) {
    val api = remember { AgendaApi() }
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(initial) }
    var professionals by remember { mutableStateOf(emptyList<ProfessionalSchedule>()) }
    var slots by remember { mutableStateOf<List<Slot>?>(null) }
    var slotsReload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var highlighted by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var dayValid by remember { mutableStateOf(true) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val cancel: () -> Unit = { if (!saving) { if (draft != initial || query.isNotBlank()) confirmDiscard = true else onDismiss() } }
    val patientFixed = initial.document != null

    fun branchesOf(pro: ProfessionalSchedule) = clinic.branches.filter { b -> pro.hours.any { it.branchId == b.id } && clinic.mayBook(pro.email, b.id, me) }

    LaunchedEffect(Unit) {
        when (val result = api.schedules(token, clinic.id)) {
            is ApiResult.Ok -> professionals = result.value.filter { branchesOf(it).isNotEmpty() }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> problem = Res.string.booking_failed
        }
    }
    LaunchedEffect(draft.professional, draft.branchId, draft.date, slotsReload) {
        slots = null
        val pro = draft.professional ?: return@LaunchedEffect
        val branch = draft.branchId ?: return@LaunchedEffect
        val date = draft.date ?: return@LaunchedEffect
        when (val result = api.availability(token, clinic.id, pro, branch, date)) {
            is ApiResult.Ok -> slots = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> problem = Res.string.booking_failed
        }
    }
    fun save() {
        val a = draft.toAppointment() ?: return
        saving = true
        problem = null
        scope.launch {
            val result = if (rescheduling == null) api.book(token, clinic.id, a) else api.reschedule(token, clinic.id, rescheduling.id, Reschedule(a.start, a.end))
            saving = false
            when (result) {
                is ApiResult.Ok -> onBooked(result.value)
                ApiResult.Conflict -> { problem = Res.string.booking_taken; draft = draft.copy(slot = null); slotsReload++ }
                ApiResult.Rejected -> problem = Res.string.booking_refused
                ApiResult.SessionExpired -> onSessionExpired()
                ApiResult.Failed -> problem = Res.string.booking_failed
            }
        }
    }

    val noteError = AppointmentError.NOTE_TOO_LONG in draft.errors()
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, // the StepDialog's surface: one look for every form
        onDismissRequest = cancel,
        title = { DialogTitle(stringResource(if (rescheduling == null) Res.string.booking_title else Res.string.booking_reschedule_title)) },
        text = { Column {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // 1. Patient
                val chosen = rescheduling?.patientLabel ?: patients.firstOrNull { it.document == draft.document }?.displayLabel ?: draft.document
                if (chosen != null) {
                    Row {
                        Text(stringResource(Res.string.booking_patient, chosen), Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        if (!patientFixed) TextButton(onClick = { draft = draft.copy(document = null) }) { Text(stringResource(Res.string.booking_change)) }
                    }
                } else {
                    // E3: the search palette's picker: ↑/↓ and Enter, and «Agregar nuevo paciente «…»» last when it can.
                    val trimmed = query.trim()
                    val found = patients.filter { trimmed.isNotEmpty() && it.matches(trimmed) }.take(5)
                    val canAdd = onAddPatient != null && trimmed.isNotEmpty()
                    val count = found.size + if (canAdd) 1 else 0
                    val current = highlighted.coerceIn(0, (count - 1).coerceAtLeast(0))
                    fun pick(index: Int) {
                        val p = found.getOrNull(index)
                        if (p != null) { draft = draft.copy(document = p.document); query = "" }
                        else onAddPatient?.invoke(trimmed) { created -> draft = draft.copy(document = created.document); query = "" }
                    }
                    // P5: a short one-line label; what to type goes in the placeholder, so the label never wraps and clips.
                    OutlinedTextField(
                        query, { query = it; highlighted = 0 },
                        label = { Text(stringResource(Res.string.booking_find_patient), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        placeholder = { Text(stringResource(Res.string.booking_find_patient_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().optionKeys(count, current, onHighlight = { highlighted = it }, onPick = ::pick),
                    )
                    // R-08: patients by their displayLabel, as everywhere else.
                    found.forEachIndexed { i, p -> PatientRow(p, onClick = { pick(i) }, selected = i == current) }
                    if (canAdd) AddPatientOption(trimmed, onClick = { pick(found.size) }, selected = current == found.size)
                }
                // 2–3. Professional and branch
                if (rescheduling == null) {
                    ChoiceField(
                        professionals.firstOrNull { it.email == draft.professional }, professionals, { it.displayName },
                        { pro ->
                            // Their only branch, else the one the agenda was opened on (the header's), else asked.
                            val options = branchesOf(pro)
                            val branch = options.singleOrNull()?.id ?: initial.branchId?.takeIf { id -> options.any { it.id == id } }
                            draft = draft.copy(professional = pro.email, branchId = branch, slot = null)
                        },
                        Res.string.agenda_professional,
                    )
                    val pro = professionals.firstOrNull { it.email == draft.professional }
                    val branches = pro?.let(::branchesOf).orEmpty()
                    if (branches.size > 1) {
                        ChoiceField(
                            branches.firstOrNull { it.id == draft.branchId }, branches, { it.name },
                            { draft = draft.copy(branchId = it.id, slot = null) }, Res.string.agenda_branch,
                        )
                    }
                }
                // 4. Day
                val today = clinic.nowIn(draft.branchId).date
                DateField(
                    draft.date, { draft = draft.copy(date = it, slot = null) }, stringResource(Res.string.booking_day), min = today,
                    required = true, onValidityChange = { dayValid = it },
                )
                // 5. Slot
                val free = slots
                when {
                    draft.professional == null || draft.branchId == null || draft.date == null -> Unit
                    free == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    free.isEmpty() -> Text(stringResource(Res.string.booking_no_slots), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        free.forEach { slot ->
                            FilterChip(
                                selected = draft.slot == slot, onClick = { draft = draft.copy(slot = slot) },
                                label = { Text(slot.start.hhmm()) },
                            )
                        }
                    }
                }
                // 6. Note (R-21, D7: never clinical)
                if (rescheduling == null) {
                    OutlinedTextField(
                        draft.note, { draft = draft.copy(note = it) },
                        label = { Text(stringResource(Res.string.booking_note)) },
                        isError = noteError,
                        supportingText = { Text("${draft.note.trim().length}/$MAX_APPOINTMENT_NOTE") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            problem?.let {
                Spacer(Modifier.height(16.dp))
                DialogError(stringResource(it))
            }
        } },
        confirmButton = {
            LoadingButton(
                stringResource(if (rescheduling == null) Res.string.agenda_book else Res.string.appointment_action_reschedule),
                loading = saving, onClick = ::save, enabled = draft.toAppointment() != null && !noteError && dayValid,
            )
        },
        dismissButton = { TextButton(onClick = cancel, enabled = !saving) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) {
        DiscardDialog(stringResource(Res.string.booking_discard_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
    }
}
