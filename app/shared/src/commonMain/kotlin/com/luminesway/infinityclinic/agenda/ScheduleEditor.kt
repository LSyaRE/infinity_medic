package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.ChoiceField
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.WithTooltip
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Times offered for a range: every quarter hour of the day. */
private val TIMES = (0 until 24 * 4).map { LocalTime(it / 4, it % 4 * 15) }
private val SLOT_LENGTHS = listOf(10, 15, 20, 30, 40, 45, 60)

private val ScheduleError.message: StringResource get() = when (this) {
    ScheduleError.HOURS_INVALID -> Res.string.schedule_error_hours
    ScheduleError.SLOT_INVALID -> Res.string.schedule_error_slot
    ScheduleError.HOURS_OVERLAP -> Res.string.schedule_error_overlap
    ScheduleError.BLOCK_INVALID -> Res.string.schedule_error_block
    ScheduleError.REASON_TOO_LONG -> Res.string.schedule_error_reason
    ScheduleError.SPECIALTY_NAME_REQUIRED, ScheduleError.SPECIALTY_NAME_TOO_LONG -> Res.string.schedule_error_specialty
}

/**
 * Edits one professional's weekly ranges and time off (F8). Each range is a day, a branch, from–to and the slot length
 * ([DEFAULT_SLOT_MINUTES] for new ones, D6), optionally a specialty. Time off is whole days, from–to, with an
 * administrative reason. Errors are core's ([scheduleErrorsFor]) and keep «Guardar» disabled, as does a half-typed
 * day (H11). The state is the caller's: [value] and [onValueChange]. While [saving], Cancelar is disabled.
 *
 * @param onSave runs with [value] when it has no errors.
 */
@Composable
fun ScheduleEditor(
    value: ProfessionalSchedule,
    onValueChange: (ProfessionalSchedule) -> Unit,
    branches: List<Branch>,
    specialties: List<Specialty>,
    onSave: (ProfessionalSchedule) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    saving: Boolean = false,
) {
    val errors = scheduleErrorsFor(value, branches)
    // H11: the day fields with something half typed; each one is known by an id remembered beside it.
    var badDates by remember { mutableStateOf(emptySet<Any>()) }
    fun validity(id: Any): (Boolean) -> Unit = { ok -> badDates = if (ok) badDates - id else badDates + id }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.schedule_hours), style = MaterialTheme.typography.titleSmall)
        value.hours.forEachIndexed { i, h ->
            fun set(changed: WorkingHours) = onValueChange(value.copy(hours = value.hours.toMutableList().also { it[i] = changed }))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                ChoiceField(h.day, DayOfWeek.entries, { stringResource(it.label) }, { set(h.copy(day = it)) }, Res.string.schedule_day, Modifier.width(160.dp))
                if (branches.size > 1) {
                    ChoiceField(branches.firstOrNull { it.id == h.branchId }, branches, { it.name }, { set(h.copy(branchId = it.id)) }, Res.string.agenda_branch, Modifier.width(180.dp))
                }
                ChoiceField(h.start, TIMES, { it.toString() }, { set(h.copy(start = it)) }, Res.string.schedule_from, Modifier.width(120.dp))
                ChoiceField(h.end, TIMES, { it.toString() }, { set(h.copy(end = it)) }, Res.string.schedule_to, Modifier.width(120.dp))
                ChoiceField(h.slotMinutes, SLOT_LENGTHS, { stringResource(Res.string.schedule_minutes, it) }, { set(h.copy(slotMinutes = it)) }, Res.string.schedule_slot, Modifier.width(130.dp))
                if (specialties.isNotEmpty()) {
                    ChoiceField(
                        specialties.firstOrNull { it.id == h.specialtyId }, listOf<Specialty?>(null) + specialties,
                        { it?.name ?: stringResource(Res.string.schedule_no_specialty) }, { set(h.copy(specialtyId = it?.id)) },
                        Res.string.schedule_specialty, Modifier.width(180.dp),
                    )
                }
                RemoveButton { onValueChange(value.copy(hours = value.hours.filterIndexed { j, _ -> j != i })) }
            }
        }
        TextButton(onClick = {
            val last = value.hours.lastOrNull()
            val branch = last?.branchId ?: branches.first().id
            onValueChange(value.copy(hours = value.hours + WorkingHours(branch, last?.day ?: DayOfWeek.MONDAY, LocalTime(8, 0), LocalTime(12, 0))))
        }) { Text(stringResource(Res.string.schedule_add_hours)) }

        Text(stringResource(Res.string.schedule_blocks), style = MaterialTheme.typography.titleSmall)
        value.blocks.forEachIndexed { i, b ->
            fun set(changed: ScheduleBlock) = onValueChange(value.copy(blocks = value.blocks.toMutableList().also { it[i] = changed }))
            // Whole days: from the first day's 00:00 to the day after the last.
            val lastDay = b.to.date.minus(DatePeriod(days = 1))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                val fromId = remember { Any() }
                val toId = remember { Any() }
                DateField(
                    b.from.date, { set(b.copy(from = it.atTime(0, 0))) }, stringResource(Res.string.schedule_block_from), Modifier.width(180.dp),
                    required = true, onValidityChange = validity(fromId),
                )
                DateField(
                    lastDay, { set(b.copy(to = it.plus(DatePeriod(days = 1)).atTime(0, 0))) }, stringResource(Res.string.schedule_block_to), Modifier.width(180.dp),
                    required = true, onValidityChange = validity(toId),
                )
                OutlinedTextField(
                    b.reason.orEmpty(), { set(b.copy(reason = it.take(MAX_BLOCK_REASON))) },
                    label = { Text(stringResource(Res.string.schedule_block_reason)) }, singleLine = true, modifier = Modifier.width(240.dp),
                )
                RemoveButton { onValueChange(value.copy(blocks = value.blocks.filterIndexed { j, _ -> j != i })) }
            }
        }
        TextButton(onClick = {
            val today = com.luminesway.infinityclinic.patients.today()
            onValueChange(value.copy(blocks = value.blocks + ScheduleBlock(from = today.atTime(0, 0), to = today.plus(DatePeriod(days = 1)).atTime(0, 0))))
        }) { Text(stringResource(Res.string.schedule_add_block)) }

        errors.forEach { Text(stringResource(it.message), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onCancel, enabled = !saving) { Text(stringResource(Res.string.action_cancel)) }
            LoadingButton(stringResource(Res.string.action_save_changes), loading = saving, onClick = { onSave(value) }, enabled = errors.isEmpty() && badDates.isEmpty())
        }
    }
}

@Composable
private fun RemoveButton(onClick: () -> Unit) {
    WithTooltip(stringResource(Res.string.action_delete)) {
        IconButton(onClick = onClick) { Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.action_delete)) }
    }
}

/**
 * «Horarios» of the agenda: pick a professional the account may edit ([mayEditSchedule], R-21; their own first) and
 * edit their [ScheduleEditor]. The administrator also manages the clinic's specialties here.
 *
 * @param onSaved runs after a schedule or the specialties changed, to reload the agenda.
 */
@Composable
internal fun ScheduleDialog(
    token: String,
    clinic: Clinic,
    me: String,
    schedules: List<ProfessionalSchedule>,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val api = remember { AgendaApi() }
    val scope = rememberCoroutineScope()
    val editable = schedules.filter { clinic.mayEditSchedule(it.email, it.branchId, me) }.sortedBy { it.email != me }
    var editing by remember { mutableStateOf(editable.firstOrNull()) }
    var specialties by remember { mutableStateOf(emptyList<Specialty>()) }
    var newSpecialty by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    LaunchedEffect(Unit) { (api.specialties(token, clinic.id) as? ApiResult.Ok)?.let { specialties = it.value } }
    fun <T> handle(result: ApiResult<T>, ok: (T) -> Unit) {
        when (result) {
            is ApiResult.Ok -> { problem = null; ok(result.value) }
            ApiResult.SessionExpired -> onSessionExpired()
            ApiResult.Rejected, ApiResult.Conflict -> problem = Res.string.schedule_refused
            ApiResult.Failed -> problem = Res.string.booking_failed
        }
    }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, // the StepDialog's surface: one look for every form
        onDismissRequest = { if (!saving) onDismiss() },
        title = { DialogTitle(stringResource(Res.string.agenda_schedules)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val current = editing
                if (current == null) {
                    Text(stringResource(Res.string.schedule_none_editable), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    if (editable.size > 1) {
                        ChoiceField(editable.firstOrNull { it.email == current.email }, editable, { it.displayName }, { editing = it }, Res.string.agenda_professional)
                    }
                    key(current.email) {
                        ScheduleEditor(
                            current, { editing = it }, clinic.branches, specialties,
                            onSave = { s ->
                                saving = true
                                scope.launch {
                                    val result = api.saveSchedule(token, clinic.id, s)
                                    saving = false
                                    handle(result) { editing = it; onSaved(); onDismiss() }
                                }
                            },
                            onCancel = onDismiss, saving = saving,
                        )
                    }
                }
                if (clinic.isAdmin) {
                    HorizontalDivider()
                    Text(stringResource(Res.string.specialties_title), style = MaterialTheme.typography.titleSmall)
                    specialties.forEach { s ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, Modifier.weight(1f))
                            RemoveButton { scope.launch { handle(api.removeSpecialty(token, clinic.id, s.id)) { specialties = it } } }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(newSpecialty, { newSpecialty = it }, label = { Text(stringResource(Res.string.specialties_new)) }, singleLine = true, modifier = Modifier.weight(1f))
                        TextButton(
                            onClick = { scope.launch { handle(api.addSpecialty(token, clinic.id, Specialty(name = newSpecialty))) { specialties = specialties + it; newSpecialty = "" } } },
                            enabled = Specialty(name = newSpecialty).validate().isEmpty(),
                        ) { Text(stringResource(Res.string.specialties_add)) }
                    }
                }
                problem?.let { DialogError(stringResource(it)) }
            }
        },
        confirmButton = { if (editing == null) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}
