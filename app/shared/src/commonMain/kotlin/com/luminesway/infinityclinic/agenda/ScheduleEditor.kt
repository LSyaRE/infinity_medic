package com.luminesway.infinityclinic.agenda

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.patients.today
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.ChoiceField
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DialogTitle
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.RetryEmptyState
import com.luminesway.infinityclinic.ui.WithTooltip
import com.luminesway.infinityclinic.ui.clickableRow
import com.luminesway.infinityclinic.ui.focusRing
import com.luminesway.infinityclinic.ui.hhmm
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** The tabs of the agenda page: its appointments, and the schedule they are booked into. */
enum class AgendaTab { APPOINTMENTS, SCHEDULE }

/**
 * What the shell needs of the open «Horario» tab (H8): its «Guardar horario» lives in the page's title row like the
 * clinic editor's save, and leaving with [dirty] edits asks «¿Descartar los cambios?». The editor writes [shown],
 * [dirty], [canSave] and [saving]; the shell bumps [saveRequests] (the button, Ctrl/⌘+S).
 */
@Stable
class ScheduleEditState {
    var shown by mutableStateOf(false)
    var dirty by mutableStateOf(false)
    var canSave by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var saveRequests by mutableIntStateOf(0)
}

internal val DayOfWeek.shortLabel: StringResource get() = when (this) {
    DayOfWeek.MONDAY -> Res.string.day_short_monday
    DayOfWeek.TUESDAY -> Res.string.day_short_tuesday
    DayOfWeek.WEDNESDAY -> Res.string.day_short_wednesday
    DayOfWeek.THURSDAY -> Res.string.day_short_thursday
    DayOfWeek.FRIDAY -> Res.string.day_short_friday
    DayOfWeek.SATURDAY -> Res.string.day_short_saturday
    DayOfWeek.SUNDAY -> Res.string.day_short_sunday
}

private val WorkingHours.span: String get() = "${start.hhmm()}–${end.hhmm()}"

/** Hours and blocks in a fixed order, so a change undone by hand reads as no change. */
private fun ProfessionalSchedule.normalized() = copy(
    hours = hours.sortedWith(compareBy({ it.branchId }, { it.day }, { it.start }, { it.end }, { it.slotMinutes }, { it.specialtyId })),
    blocks = blocks.sortedWith(compareBy({ it.from }, { it.to }, { it.reason })),
)

/**
 * Agenda › Horario (F8): the week of one professional the account may edit ([mayEditSchedule], R-21; their own
 * first), picked at the top when there is more than one. [professional] is the one asked for (Equipo's ⋮, the agenda's
 * filter); an unknown or null one opens the first. Switching professional with unsaved edits asks first.
 *
 * @param schedules the clinic's schedules, null while they load; [loadFailed] shows «Reintentar» ([onRetry]).
 * @param onSaved runs after a save went through, to reload the agenda.
 */
@Composable
internal fun SchedulePage(
    token: String,
    clinic: Clinic,
    me: String,
    schedules: List<ProfessionalSchedule>?,
    loadFailed: Boolean,
    professional: String?,
    onProfessionalChange: (String) -> Unit,
    state: ScheduleEditState,
    snackbar: SnackbarHostState,
    onRetry: () -> Unit,
    onSaved: () -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val centered = modifier.fillMaxWidth().padding(top = 48.dp)
    if (schedules == null) {
        Box(centered, contentAlignment = Alignment.Center) {
            if (loadFailed) RetryEmptyState(Res.string.schedule_load_failed, Res.string.agenda_error_body, onRetry) else CircularProgressIndicator()
        }
        return
    }
    val editable = schedules.filter { clinic.mayEditSchedule(it.email, it.branchId, me) }.sortedBy { it.email != me }
    val current = editable.firstOrNull { it.email == professional } ?: editable.firstOrNull()
    if (current == null || clinic.branches.isEmpty()) {
        Box(centered, contentAlignment = Alignment.Center) { EmptyState(Res.drawable.ic_event, Res.string.schedule_nobody_title, Res.string.schedule_nobody) }
        return
    }
    var pending by remember { mutableStateOf<String?>(null) }
    key(clinic.id, current.email) {
        ScheduleEditor(
            token, clinic, current, editable,
            onProfessionalChange = { if (state.dirty) pending = it else onProfessionalChange(it) },
            state, snackbar, onSaved, onSessionExpired, modifier,
        )
    }
    pending?.let { next ->
        DiscardDialog(
            stringResource(Res.string.discard_clinic_title), onKeepEditing = { pending = null },
            onDiscard = { pending = null; state.dirty = false; onProfessionalChange(next) },
            body = stringResource(Res.string.schedule_discard_body),
        )
    }
}

/**
 * The editor of one professional's [initial] schedule: «Sucursal» (one branch's week at a time; the others' hours are
 * kept as they are and saved with it), «Citas de», the seven days and «Ausencias y vacaciones». Errors are core's
 * ([scheduleErrorsFor]), shown on the ranges that cause them ([rangeIssues]); while there is one, saving is off.
 */
@Composable
private fun ScheduleEditor(
    token: String,
    clinic: Clinic,
    initial: ProfessionalSchedule,
    editable: List<ProfessionalSchedule>,
    onProfessionalChange: (String) -> Unit,
    state: ScheduleEditState,
    snackbar: SnackbarHostState,
    onSaved: () -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier,
) {
    val api = remember { AgendaApi() }
    val scope = rememberCoroutineScope()
    val branches = clinic.branches
    var saved by remember { mutableStateOf(initial) }
    var draft by remember { mutableStateOf(initial) }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var specialties by remember { mutableStateOf(emptyList<Specialty>()) }
    LaunchedEffect(clinic.id) { (api.specialties(token, clinic.id) as? ApiResult.Ok)?.let { specialties = it.value } }
    var branchId by remember {
        mutableStateOf(
            initial.hours.firstOrNull()?.branchId ?: initial.branchId?.takeIf { id -> branches.any { it.id == id } } ?: branches.first().id,
        )
    }
    val branchHours = draft.hours.filter { it.branchId == branchId }
    var slot by remember(branchId) { mutableStateOf(commonSlot(branchHours)) }
    val errors = scheduleErrorsFor(draft, branches)
    val dirty = draft.normalized() != saved.normalized()
    SideEffect {
        state.shown = true
        state.dirty = dirty
        state.canSave = dirty && errors.isEmpty() && !state.saving
    }
    DisposableEffect(Unit) { onDispose { state.shown = false; state.dirty = false; state.canSave = false } }

    fun setHours(hours: List<WorkingHours>) { draft = draft.copy(hours = hours); problem = null }
    var handled by remember { mutableIntStateOf(state.saveRequests) }
    LaunchedEffect(state.saveRequests) {
        if (state.saveRequests <= handled) return@LaunchedEffect
        handled = state.saveRequests
        if (!dirty || errors.isNotEmpty() || state.saving) return@LaunchedEffect
        state.saving = true
        val sent = draft
        val result = api.saveSchedule(token, clinic.id, sent)
        state.saving = false
        when (result) {
            is ApiResult.Ok -> {
                saved = sent
                problem = null
                onSaved()
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar(getString(Res.string.schedule_saved), withDismissAction = true)
                }
            }
            ApiResult.SessionExpired -> onSessionExpired()
            ApiResult.Rejected, ApiResult.Conflict -> problem = Res.string.schedule_refused
            ApiResult.Failed -> problem = Res.string.save_failed_offline
        }
    }

    // Days switched off keep their ranges here for this visit, so switching back on restores them.
    val offRanges = remember { mutableMapOf<Pair<Long, DayOfWeek>, List<WorkingHours>>() }
    var editingRange by remember { mutableStateOf<Pair<Int?, WorkingHours>?>(null) } // index (null: new) and its value
    var copyingFrom by remember { mutableStateOf<DayOfWeek?>(null) }
    var addingAbsence by remember { mutableStateOf(false) }
    val issues = rangeIssues(draft.hours, branches.map { it.id }.toSet())
    val branchName = { id: Long -> branches.firstOrNull { it.id == id }?.name.orEmpty() }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 48.dp)) {
            Column(Modifier.widthIn(max = 760.dp)) {
                DialogError(problem?.let { stringResource(it) }, Modifier.padding(bottom = 16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (editable.size > 1) {
                        ChoiceField(initial, editable, { it.displayName }, { onProfessionalChange(it.email) }, Res.string.agenda_professional, Modifier.width(280.dp))
                    }
                    if (branches.size > 1) {
                        ChoiceField(branches.firstOrNull { it.id == branchId }, branches, { it.name }, { branchId = it.id }, Res.string.agenda_branch, Modifier.width(220.dp))
                    }
                    ChoiceField(
                        slot, (SLOT_LENGTHS + slot).distinct().sorted(), { stringResource(Res.string.schedule_minutes, it) },
                        { new -> setHours(draft.hours.withSlot(branchId, slot, new)); slot = new },
                        Res.string.schedule_slot, Modifier.width(160.dp),
                    )
                }

                SectionTitle(Res.string.schedule_hours, Modifier.padding(top = 8.dp, bottom = 12.dp))
                if (draft.hours.isEmpty()) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(Res.string.schedule_empty_hint), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 480.dp),
                        )
                        OutlinedButton(onClick = { setHours(typicalWeek(branchId, slot)) }) { Text(stringResource(Res.string.schedule_typical)) }
                    }
                }
                Surface(
                    shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        DayOfWeek.entries.forEachIndexed { n, day ->
                            if (n > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            val ranges = draft.hours.withIndex().filter { it.value.branchId == branchId && it.value.day == day }.sortedBy { it.value.start }
                            DayRow(
                                day, ranges, issues, slot, specialties, wide,
                                onToggle = { on ->
                                    val key = branchId to day
                                    if (on) {
                                        val restored = offRanges.remove(key)
                                            ?: typicalWeek(branchId, slot).filter { it.day == DayOfWeek.MONDAY }.map { it.copy(day = day) }
                                        setHours(draft.hours + restored)
                                    } else {
                                        offRanges[key] = ranges.map { it.value }
                                        setHours(draft.hours.filterNot { it.branchId == branchId && it.day == day })
                                    }
                                },
                                onAdd = {
                                    val from = ranges.lastOrNull()?.value?.end ?: LocalTime(8, 0)
                                    val to = LocalTime.fromSecondOfDay((from.toSecondOfDay() + 4 * 3600).coerceAtMost(23 * 3600 + 45 * 60))
                                    editingRange = null to WorkingHours(branchId, day, from, to, slot)
                                },
                                onEdit = { i -> editingRange = i to draft.hours[i] },
                                onRemove = { i -> setHours(draft.hours.filterIndexed { j, _ -> j != i }) },
                                onCopy = { targets -> if (targets == null) copyingFrom = day else setHours(draft.hours.copyDay(branchId, day, targets)) },
                                issueText = { i, issue ->
                                    val h = draft.hours[i]
                                    when (issue.error) {
                                        ScheduleError.HOURS_OVERLAP -> {
                                            val other = draft.hours[issue.other ?: i]
                                            if (other.branchId == branchId) stringResource(Res.string.schedule_issue_overlap, h.span, other.span)
                                            else stringResource(Res.string.schedule_issue_overlap_branch, h.span, other.span, branchName(other.branchId))
                                        }
                                        ScheduleError.SLOT_INVALID -> stringResource(Res.string.schedule_issue_slot, h.span, h.slotMinutes)
                                        else -> stringResource(Res.string.schedule_issue_invalid, h.span)
                                    }
                                },
                            )
                        }
                    }
                }
                WeekSummary(branchHours, Modifier.padding(top = 12.dp))
                // A problem in a branch not on screen still blocks saving: say where it is.
                val elsewhere = issues.keys.map { draft.hours[it].branchId }.filter { it != branchId }.distinct()
                if (elsewhere.isNotEmpty()) {
                    ErrorLine(stringResource(Res.string.schedule_issue_other_branch, elsewhere.joinToString(", ") { branchName(it) }), Modifier.padding(top = 8.dp))
                }

                HorizontalDivider(Modifier.padding(top = 24.dp, bottom = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SectionTitle(Res.string.schedule_blocks, Modifier.padding(bottom = 8.dp))
                Absences(
                    draft.blocks, branches,
                    onRemove = { b -> draft = draft.copy(blocks = draft.blocks - b); problem = null },
                    onAdd = { addingAbsence = true },
                )
            }
        }
    }

    editingRange?.let { (index, range) ->
        RangeDialog(
            range, isNew = index == null, commonSlot = slot, specialties = specialties,
            onDismiss = { editingRange = null },
            onConfirm = { changed ->
                editingRange = null
                setHours(if (index == null) draft.hours + changed else draft.hours.toMutableList().also { it[index] = changed })
            },
        )
    }
    copyingFrom?.let { day ->
        CopyDaysDialog(day, onDismiss = { copyingFrom = null }, onConfirm = { targets -> copyingFrom = null; setHours(draft.hours.copyDay(branchId, day, targets)) })
    }
    if (addingAbsence) {
        AbsenceDialog(
            onDismiss = { addingAbsence = false },
            onAdd = { b -> addingAbsence = false; draft = draft.copy(blocks = (draft.blocks + b).sortedBy { it.from }); problem = null },
        )
    }
}

@Composable
private fun SectionTitle(text: StringResource, modifier: Modifier = Modifier) =
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, modifier = modifier.semantics { heading() })

/** An error line: warning icon and text in the error color, never the color alone. */
@Composable
private fun ErrorLine(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        Icon(painterResource(Res.drawable.ic_warning), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

/**
 * One day of the week: «Atiende» (off: no ranges), its ranges as chips (click: edit; ✕: remove; a problem marks the
 * chip with the error color and an icon, and says what under the day), «+ Franja» and «Copiar a…». Below 600dp the
 * chips flow under the day's name and switch.
 *
 * @param onCopy runs with the days to copy to, or null when the user wants to pick them.
 * @param issueText the sentence for an issue of the range at an index of the whole schedule.
 */
@Composable
private fun DayRow(
    day: DayOfWeek,
    ranges: List<IndexedValue<WorkingHours>>,
    issues: Map<Int, List<RangeIssue>>,
    commonSlot: Int,
    specialties: List<Specialty>,
    wide: Boolean,
    onToggle: (Boolean) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onCopy: (Set<DayOfWeek>?) -> Unit,
    issueText: @Composable (Int, RangeIssue) -> String,
) {
    val dayName = stringResource(day.label)
    val attends = ranges.isNotEmpty()
    val toggle: @Composable (Modifier) -> Unit = { m ->
        val spoken = stringResource(Res.string.schedule_attends_day, dayName)
        Row(
            m.heightIn(min = 48.dp).focusRing(MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small)
                .toggleable(attends, role = Role.Switch, onValueChange = onToggle)
                .semantics(mergeDescendants = true) { contentDescription = spoken }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(Res.string.schedule_attends), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Switch(checked = attends, onCheckedChange = null)
        }
    }
    val chips: @Composable (Modifier) -> Unit = { m ->
        FlowRow(m, horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            ranges.forEach { (i, h) -> RangeChip(h, i in issues, commonSlot, specialties, onClick = { onEdit(i) }, onRemove = { onRemove(i) }) }
            val addLabel = stringResource(Res.string.schedule_add_range_day, dayName.lowercase())
            TextButton(onClick = onAdd, modifier = Modifier.semantics { contentDescription = addLabel }) {
                Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(Res.string.schedule_add_range))
            }
        }
    }
    val copy: @Composable () -> Unit = { if (attends) CopyMenu(day, onCopy) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (wide) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.width(96.dp).padding(start = 4.dp))
                toggle(Modifier)
                Spacer(Modifier.width(8.dp))
                if (attends) chips(Modifier.weight(1f).padding(vertical = 4.dp)) else Spacer(Modifier.weight(1f))
                copy()
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = 4.dp))
                copy()
                toggle(Modifier)
            }
            if (attends) chips(Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        // Each overlap once, from the range that comes first in this branch's day.
        val lines = ranges.flatMap { (i, _) ->
            issues[i].orEmpty().filter { it.other == null || ranges.none { r -> r.index == it.other } || ranges.indexOfFirst { r -> r.index == i } < ranges.indexOfFirst { r -> r.index == it.other } }
                .map { issueText(i, it) }
        }.distinct()
        lines.forEach { ErrorLine(it, Modifier.padding(start = if (wide) 100.dp else 4.dp, bottom = 8.dp)) }
    }
}

/** A range as an input chip: «08:00–12:00», plus its length when it isn't [commonSlot] and its specialty. */
@Composable
private fun RangeChip(h: WorkingHours, hasIssue: Boolean, commonSlot: Int, specialties: List<Specialty>, onClick: () -> Unit, onRemove: () -> Unit) {
    val text = listOfNotNull(
        h.span,
        stringResource(Res.string.schedule_minutes, h.slotMinutes).takeIf { h.slotMinutes != commonSlot },
        specialties.firstOrNull { it.id == h.specialtyId }?.name,
    ).joinToString(" · ")
    val removeLabel = stringResource(Res.string.schedule_remove_range, h.span)
    val error = MaterialTheme.colorScheme.error
    InputChip(
        selected = false,
        onClick = onClick,
        label = { Text(text) },
        leadingIcon = if (hasIssue) ({
            Icon(painterResource(Res.drawable.ic_warning), stringResource(Res.string.schedule_range_problem), Modifier.size(18.dp), tint = error)
        }) else null,
        trailingIcon = {
            // 24dp, the AA target minimum inside a 32dp chip; screen readers get «Quitar» as the chip's action too.
            Icon(
                painterResource(Res.drawable.ic_close), removeLabel,
                Modifier.size(24.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onRemove).padding(3.dp),
            )
        },
        colors = if (hasIssue) InputChipDefaults.inputChipColors(labelColor = error) else InputChipDefaults.inputChipColors(),
        border = InputChipDefaults.inputChipBorder(
            enabled = true, selected = false,
            borderColor = if (hasIssue) error else MaterialTheme.colorScheme.outline,
            borderWidth = if (hasIssue) 2.dp else 1.dp,
        ),
        modifier = Modifier.semantics { customActions = listOf(CustomAccessibilityAction(removeLabel) { onRemove(); true }) },
    )
}

/** «Copiar a…»: weekdays, every day, or pick the days (null to [onCopy]). */
@Composable
private fun CopyMenu(day: DayOfWeek, onCopy: (Set<DayOfWeek>?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) { Text(stringResource(Res.string.schedule_copy)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(Res.string.schedule_copy_workdays)) }, onClick = { open = false; onCopy(WORKDAYS - day) })
            DropdownMenuItem(text = { Text(stringResource(Res.string.schedule_copy_all)) }, onClick = { open = false; onCopy(DayOfWeek.entries.toSet() - day) })
            DropdownMenuItem(text = { Text(stringResource(Res.string.schedule_copy_pick)) }, onClick = { open = false; onCopy(null) })
        }
    }
}

/** Which days get [from]'s ranges: a checkbox per other day, none ticked. */
@Composable
private fun CopyDaysDialog(from: DayOfWeek, onDismiss: () -> Unit, onConfirm: (Set<DayOfWeek>) -> Unit) {
    var picked by remember { mutableStateOf(emptySet<DayOfWeek>()) }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        onDismissRequest = onDismiss,
        title = { DialogTitle(stringResource(Res.string.schedule_copy_title, stringResource(from.label).lowercase())) },
        text = {
            Column {
                Text(stringResource(Res.string.schedule_copy_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                (DayOfWeek.entries - from).forEach { d ->
                    CheckboxRow(d in picked, { picked = if (it) picked + d else picked - d }, stringResource(d.label), Modifier.fillMaxWidth().heightIn(min = 48.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(picked) }, enabled = picked.isNotEmpty()) { Text(stringResource(Res.string.schedule_copy_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}

/**
 * A range's times, typed ([TimeField]), and under «Más opciones» its own appointment length and specialty (only when
 * the clinic has specialties). End before start, or a length that doesn't fit once, is said at the field and keeps the
 * confirm off. Closing it with something changed asks to discard first.
 */
@Composable
private fun RangeDialog(
    initial: WorkingHours,
    isNew: Boolean,
    commonSlot: Int,
    specialties: List<Specialty>,
    onDismiss: () -> Unit,
    onConfirm: (WorkingHours) -> Unit,
) {
    var start by remember { mutableStateOf<LocalTime?>(initial.start) }
    var end by remember { mutableStateOf<LocalTime?>(initial.end) }
    var slot by remember { mutableStateOf(initial.slotMinutes) }
    var specialtyId by remember { mutableStateOf(initial.specialtyId) }
    var more by remember { mutableStateOf(initial.slotMinutes != commonSlot || initial.specialtyId != null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val from = start
    val to = end
    val orderError = from != null && to != null && to <= from
    val fitError = from != null && to != null && !orderError && to.toSecondOfDay() - from.toSecondOfDay() < slot * 60
    val result = if (from != null && to != null && !orderError && !fitError) initial.copy(start = from, end = to, slotMinutes = slot, specialtyId = specialtyId) else null
    val changed = isNew || result != initial
    val close = { if (changed) confirmDiscard = true else onDismiss() }
    val dayName = stringResource(initial.day.label).lowercase()
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        onDismissRequest = close,
        title = { DialogTitle(stringResource(if (isNew) Res.string.schedule_range_new_title else Res.string.schedule_range_edit_title, dayName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimeField(start, { start = it }, Res.string.schedule_from, Modifier.weight(1f))
                    TimeField(
                        end, { end = it }, Res.string.schedule_to, Modifier.weight(1f),
                        error = when {
                            orderError -> stringResource(Res.string.schedule_range_order)
                            fitError -> stringResource(Res.string.schedule_range_slot_fit, slot)
                            else -> null
                        },
                    )
                }
                val foldState = stringResource(if (more) Res.string.state_expanded else Res.string.state_collapsed)
                // A disclosure, read as «Desplegado/Plegado» with expand/collapse actions, as in the clinic form.
                Row(
                    Modifier.fillMaxWidth().clickableRow({ more = !more }, shape = MaterialTheme.shapes.small)
                        .semantics { stateDescription = foldState; if (more) collapse { more = false; true } else expand { more = true; true } }
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(if (more) Res.drawable.ic_expand_more else Res.drawable.ic_chevron_right), null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.schedule_more_options), style = MaterialTheme.typography.labelLarge)
                }
                if (more) {
                    val sameLabel = stringResource(Res.string.schedule_slot_same, commonSlot)
                    ChoiceField(
                        slot, (listOf(commonSlot) + SLOT_LENGTHS + slot).distinct(),
                        { if (it == commonSlot) sameLabel else stringResource(Res.string.schedule_minutes, it) },
                        { slot = it }, Res.string.schedule_slot_override, Modifier.fillMaxWidth(),
                    )
                    if (specialties.isNotEmpty()) {
                        ChoiceField(
                            specialties.firstOrNull { it.id == specialtyId }, listOf<Specialty?>(null) + specialties,
                            { it?.name ?: stringResource(Res.string.schedule_no_specialty) }, { specialtyId = it?.id },
                            Res.string.schedule_specialty, Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { result?.let(onConfirm) }, enabled = result != null) {
                Text(stringResource(if (isNew) Res.string.schedule_range_add else Res.string.schedule_range_update))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) DiscardDialog(stringResource(Res.string.discard_typed_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
}

/**
 * A time typed the way people say it ([parseTime]: «8», «830», «14:30»…), shown back as HH:mm once left, with the
 * quarter hours that match below it while typing ([timeSuggestions]). [onValueChange] gets null while what is typed
 * isn't a time; that error shows once the field is left, [error] (the caller's) otherwise.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeField(value: LocalTime?, onValueChange: (LocalTime?) -> Unit, label: StringResource, modifier: Modifier = Modifier, error: String? = null) {
    var text by remember { mutableStateOf(value?.hhmm().orEmpty()) }
    var focused by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    var dismissed by remember { mutableStateOf(false) }
    val parsed = parseTime(text)
    val suggestions = if (focused && !dismissed && parsed?.hhmm() != text) timeSuggestions(text) else emptyList()
    val shown = when {
        left && text.isBlank() -> stringResource(Res.string.schedule_time_required)
        left && parsed == null -> stringResource(Res.string.schedule_time_invalid)
        else -> error
    }
    ExposedDropdownMenuBox(expanded = suggestions.isNotEmpty(), onExpandedChange = { dismissed = !it }, modifier = modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = { typed -> val v = typed.take(5); text = v; dismissed = false; onValueChange(parseTime(v)) },
            label = { Text(stringResource(label)) },
            singleLine = true,
            isError = shown != null,
            supportingText = { Text(shown.orEmpty()) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable).onFocusChanged {
                if (focused && !it.isFocused) {
                    left = true
                    parseTime(text)?.let { t -> text = t.hhmm() }
                }
                focused = it.isFocused
            },
        )
        ExposedDropdownMenu(expanded = suggestions.isNotEmpty(), onDismissRequest = { dismissed = true }) {
            suggestions.forEach { t ->
                DropdownMenuItem(text = { Text(t.hhmm()) }, onClick = { text = t.hhmm(); dismissed = true; onValueChange(t) })
            }
        }
    }
}

/** «Lun–Vie 08:00–12:00 · 14:00–18:00 · 24 citas por día», a line per run of identical days ([weekSummary]). */
@Composable
private fun WeekSummary(hours: List<WorkingHours>, modifier: Modifier = Modifier) {
    val groups = weekSummary(hours)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (groups.isEmpty()) {
            Text(stringResource(Res.string.schedule_week_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        groups.forEach { g ->
            val days = if (g.first == g.last) stringResource(g.first.shortLabel) else "${stringResource(g.first.shortLabel)}–${stringResource(g.last.shortLabel)}"
            Text(
                "$days ${g.ranges.joinToString(" · ") { it.span }} · ${pluralStringResource(Res.plurals.schedule_per_day, g.slotsPerDay, g.slotsPerDay)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** «20/12/2026 – 03/01/2027 · Vacaciones»: whole days, from the first day's 00:00 to the day after the last. */
@Composable
private fun ScheduleBlock.text(): String {
    val first = from.date
    val last = to.date.minus(DatePeriod(days = 1)).let { if (it < first) first else it }
    val days = if (last == first) first.display() else "${first.display()} – ${last.display()}"
    return listOfNotNull(days, reason?.trim()?.ifEmpty { null }).joinToString(" · ")
}

/** The absences, each with ✕ (Quitar), then «Agregar ausencia». One core refuses is marked where it is. */
@Composable
private fun Absences(blocks: List<ScheduleBlock>, branches: List<Branch>, onRemove: (ScheduleBlock) -> Unit, onAdd: () -> Unit) {
    val ids = branches.map { it.id }.toSet()
    if (blocks.isEmpty()) {
        Text(stringResource(Res.string.schedule_blocks_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    blocks.forEach { b ->
        val text = b.text()
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                val label = stringResource(Res.string.schedule_remove_block, text)
                WithTooltip(label) {
                    IconButton(onClick = { onRemove(b) }) { Icon(painterResource(Res.drawable.ic_close), label) }
                }
            }
            if (ProfessionalSchedule("", blocks = listOf(b)).validate(ids).isNotEmpty()) {
                ErrorLine(stringResource(Res.string.schedule_block_problem), Modifier.padding(bottom = 8.dp))
            }
        }
    }
    TextButton(onClick = onAdd, modifier = Modifier.padding(top = 4.dp)) {
        Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(Res.string.schedule_add_block))
    }
}

/**
 * «Agregar ausencia»: whole days Desde–Hasta (both included, today by default) and an optional administrative reason
 * (at most [MAX_BLOCK_REASON], never clinical). A last day before the first is said under it and keeps «Agregar» off.
 */
@Composable
private fun AbsenceDialog(onDismiss: () -> Unit, onAdd: (ScheduleBlock) -> Unit) {
    val start = remember { today() }
    var from by remember { mutableStateOf(start) }
    var to by remember { mutableStateOf(start) }
    var reason by remember { mutableStateOf("") }
    var badDates by remember { mutableStateOf(emptySet<Int>()) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val orderError = to < from
    val changed = from != start || to != start || reason.isNotBlank()
    val close = { if (changed) confirmDiscard = true else onDismiss() }
    fun validity(id: Int): (Boolean) -> Unit = { ok -> badDates = if (ok) badDates - id else badDates + id }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        onDismissRequest = close,
        title = { DialogTitle(stringResource(Res.string.schedule_add_block)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DateField(from, { from = it; if (to < it) to = it }, stringResource(Res.string.schedule_from), Modifier.fillMaxWidth(), required = true, onValidityChange = validity(0))
                DateField(
                    to, { to = it }, stringResource(Res.string.schedule_block_until), Modifier.fillMaxWidth(), required = true,
                    error = if (orderError) stringResource(Res.string.schedule_block_order) else null, onValidityChange = validity(1),
                )
                OutlinedTextField(
                    reason, { reason = it.take(MAX_BLOCK_REASON) },
                    label = { Text(stringResource(Res.string.schedule_block_reason)) }, singleLine = true,
                    supportingText = { Text("${reason.length} / $MAX_BLOCK_REASON") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onAdd(ScheduleBlock(from = from.atTime(0, 0), to = to.plus(DatePeriod(days = 1)).atTime(0, 0), reason = reason.trim().ifEmpty { null }))
                },
                enabled = !orderError && badDates.isEmpty(),
            ) { Text(stringResource(Res.string.specialties_add)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) DiscardDialog(stringResource(Res.string.discard_typed_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
}

@Preview
@Composable
private fun WeekSummaryPreview() = MaterialTheme {
    WeekSummary(typicalWeek(1, DEFAULT_SLOT_MINUTES) + WorkingHours(1, DayOfWeek.SATURDAY, LocalTime(8, 0), LocalTime(12, 0), 30))
}
