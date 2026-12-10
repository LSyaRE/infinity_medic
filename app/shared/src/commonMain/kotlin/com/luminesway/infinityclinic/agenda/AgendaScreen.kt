package com.luminesway.infinityclinic.agenda

import com.luminesway.infinityclinic.ui.DialogTitle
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
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.ui.AppointmentRow
import com.luminesway.infinityclinic.ui.ChoiceField
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.RetryEmptyState
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.hhmm
import com.luminesway.infinityclinic.ui.timeColumnWidth
import com.luminesway.infinityclinic.ui.label
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock

/** Local time now in branch [branchId] (R-44: Galápagos is an hour behind), as the server's "already started". */
internal fun Clinic.nowIn(branchId: Long?): LocalDateTime =
    Clock.System.now().toLocalDateTime(branchTimeZone(branches.firstOrNull { it.id == (branchId ?: myBranchId) }?.province))

/** The name a professional reads by: their profile name, else their e-mail. */
internal val ProfessionalSchedule.displayName: String get() = name?.takeIf { it.isNotBlank() } ?: email

internal val DayOfWeek.label: StringResource get() = when (this) {
    DayOfWeek.MONDAY -> Res.string.day_monday
    DayOfWeek.TUESDAY -> Res.string.day_tuesday
    DayOfWeek.WEDNESDAY -> Res.string.day_wednesday
    DayOfWeek.THURSDAY -> Res.string.day_thursday
    DayOfWeek.FRIDAY -> Res.string.day_friday
    DayOfWeek.SATURDAY -> Res.string.day_saturday
    DayOfWeek.SUNDAY -> Res.string.day_sunday
}

/** "Lunes 04/01/2027": a day as the agenda reads it. */
@Composable
private fun dayTitle(date: LocalDate): String = "${stringResource(date.dayOfWeek.label)} ${date.display()}"

private val AppointmentStatus.actionLabel: StringResource get() = when (this) {
    AppointmentStatus.CONFIRMED -> Res.string.appointment_action_confirm
    AppointmentStatus.IN_PROGRESS -> Res.string.appointment_action_start
    AppointmentStatus.COMPLETED -> Res.string.appointment_action_complete
    AppointmentStatus.CANCELLED -> Res.string.appointment_action_cancel
    AppointmentStatus.NO_SHOW -> Res.string.appointment_action_no_show
    AppointmentStatus.SCHEDULED -> Res.string.appointment_action_reschedule
}

/**
 * Appointments as rows, each with what [me] may do to it now ([actionsFor], R-21) in its ⋮ menu: confirm, start,
 * complete, cancel (asks the reason), missed, reschedule and its history. Shared by the agenda and a patient's
 * appointments. Starting one calls [onOpenConsultation], as the professional sees the patient right then.
 *
 * @param onChanged runs after any change went through or was refused because it was stale, to reload the list.
 * @param onReschedule opens the booking dialog to move the appointment to another slot.
 */
@Composable
internal fun AppointmentItems(
    appointments: List<Appointment>,
    token: String,
    clinic: Clinic,
    me: String,
    snackbar: SnackbarHostState,
    onChanged: () -> Unit,
    onOpenConsultation: (Appointment) -> Unit,
    onReschedule: (Appointment) -> Unit,
    onSessionExpired: () -> Unit,
    showProfessional: Boolean = true,
    showDate: Boolean = false,
) {
    val api = remember { AgendaApi() }
    val scope = rememberCoroutineScope()
    var cancelling by remember { mutableStateOf<Appointment?>(null) }
    // While cancelling: the request in flight, and why it failed (H9, H10: shown in the dialog, not behind it).
    var moving by remember { mutableStateOf(false) }
    var cancelError by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<Pair<Appointment, List<AppointmentEvent>>?>(null) }
    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    fun move(a: Appointment, change: StatusChange) = scope.launch {
        moving = true
        cancelError = null
        val result = api.change(token, clinic.id, a.id, change)
        moving = false
        // A failed cancellation says why inside its dialog, which stays open with the reason typed.
        suspend fun fail(text: StringResource) {
            if (cancelling != null) cancelError = getString(text) else notify(text)
        }
        when (result) {
            is ApiResult.Ok -> {
                cancelling = null
                onChanged()
                if (change.status == AppointmentStatus.IN_PROGRESS) onOpenConsultation(a)
            }
            ApiResult.SessionExpired -> onSessionExpired()
            ApiResult.Rejected, ApiResult.Conflict -> { onChanged(); fail(Res.string.appointment_change_refused) }
            ApiResult.Failed -> fail(Res.string.appointment_change_failed)
        }
    }
    fun showHistory(a: Appointment) = scope.launch {
        when (val result = api.events(token, clinic.id, a.id)) {
            is ApiResult.Ok -> history = a to result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> notify(Res.string.appointment_change_failed)
        }
    }
    Column {
        appointments.forEachIndexed { i, a ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val now = clinic.nowIn(a.branchId)
            val actions = a.actionsFor(clinic, me, now).map { to ->
                MenuAction(to.actionLabel, destructive = to == AppointmentStatus.CANCELLED) {
                    if (to == AppointmentStatus.CANCELLED) cancelling = a else move(a, StatusChange(to))
                }
            } + listOfNotNull(
                // Rescheduling goes back to SCHEDULED: the same rule as any move, from the two statuses that allow it.
                MenuAction(Res.string.appointment_action_reschedule) { onReschedule(a) }
                    .takeIf { (a.status == AppointmentStatus.SCHEDULED || a.status == AppointmentStatus.CONFIRMED) && clinic.mayMove(a, AppointmentStatus.SCHEDULED, me) },
                MenuAction(Res.string.appointment_action_history) { showHistory(a) },
            )
            AppointmentRow(a, showProfessional = showProfessional, showDate = showDate, actions = actions)
        }
    }
    cancelling?.let { a ->
        CancelDialog(
            a, moving, cancelError,
            onConfirm = { move(a, StatusChange(AppointmentStatus.CANCELLED, it)) }, onDismiss = { cancelling = null; cancelError = null },
        )
    }
    history?.let { (a, events) -> HistoryDialog(a, events, onDismiss = { history = null }) }
}

/**
 * Asks why an appointment is cancelled: required, administrative (R-21), at most [MAX_CANCEL_REASON]. While [moving]
 * the buttons are disabled and the confirm shows a spinner; [error] is why the last try failed. Closing it with a
 * reason typed asks to discard it first.
 */
@Composable
private fun CancelDialog(a: Appointment, moving: Boolean, error: String?, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }
    val valid = reason.isNotBlank() && reason.trim().length <= MAX_CANCEL_REASON
    val close: () -> Unit = { if (!moving) { if (reason.isNotBlank()) confirmDiscard = true else onDismiss() } }
    AlertDialog(
        onDismissRequest = close,
        title = { DialogTitle(stringResource(Res.string.appointment_cancel_title, a.patientLabel ?: a.document, a.start.hhmm())) },
        text = {
            Column {
                OutlinedTextField(
                    reason, { reason = it.take(MAX_CANCEL_REASON) },
                    label = { Text(stringResource(Res.string.appointment_cancel_reason)) },
                    supportingText = { Text(stringResource(Res.string.appointment_cancel_hint)) },
                    enabled = !moving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    DialogError(error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(reason.trim()) }, enabled = valid && !moving,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                if (moving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                else Text(stringResource(Res.string.appointment_action_cancel))
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !moving) { Text(stringResource(Res.string.appointment_keep)) } },
    )
    if (confirmDiscard) {
        DiscardDialog(stringResource(Res.string.appointment_cancel_discard_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
    }
}

/** The appointment's trail (F8): every status or time change, with who and when. */
@Composable
private fun HistoryDialog(a: Appointment, events: List<AppointmentEvent>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitle(stringResource(Res.string.appointment_history_title, a.patientLabel ?: a.document)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                events.forEach { e ->
                    Column {
                        val what = e.oldStart?.let { stringResource(Res.string.appointment_history_moved, it.date.display(), it.hhmm()) }
                            ?: stringResource(e.to.label)
                        Text(what, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            listOfNotNull("${displayTime(e.at)} · ${e.by}", e.reason).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}

/**
 * The agenda (F8): the day's or the week's appointments of the clinic as the account may see them (R-21: health staff
 * only their own), filtered by professional. With one professional and the day view, their free slots show too, each
 * one bookable. [bookRequests] going up opens the booking dialog (the page's main action, «Nueva cita»).
 * R-46: nothing here notifies the patient.
 *
 * @param patients the clinic's patient list, to pick whom to book.
 * @param branchId the branch picked in the header: only its appointments and free slots show, and a new booking starts
 *   in it; null shows every branch. Filtered here: the server's list has no branch parameter.
 * @param onOpenConsultation runs when the signed-in professional starts an appointment.
 * @param tab the open tab: «Citas», or «Horario» ([SchedulePage]) for accounts that [editsSchedules]; [onTabChange]
 *   asks for another (the caller guards unsaved schedule edits).
 * @param scheduleOf the professional «Horario» opens on (Equipo's ⋮); null: the agenda's filter, else the account's own.
 * @param scheduleState the «Horario» editor's state for the page's title row ([ScheduleEditState]).
 * @param onAddPatient registers a patient from the booking picker (see [BookingDialog]); null leaves that option out.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgendaScreen(
    token: String,
    clinic: Clinic,
    me: String,
    patients: List<PatientSummary>,
    snackbar: SnackbarHostState,
    bookRequests: Int,
    onSessionExpired: () -> Unit,
    onOpenConsultation: (Appointment) -> Unit,
    modifier: Modifier = Modifier,
    branchId: Long? = null,
    tab: AgendaTab = AgendaTab.APPOINTMENTS,
    onTabChange: (AgendaTab) -> Unit = {},
    scheduleOf: String? = null,
    scheduleState: ScheduleEditState = remember { ScheduleEditState() },
    onAddPatient: ((name: String, onCreated: (PatientSummary) -> Unit) -> Unit)? = null,
) {
    val api = remember { AgendaApi() }
    var day by remember(clinic.id) { mutableStateOf(clinic.nowIn(null).date) }
    var week by remember { mutableStateOf(false) }
    var professional by remember(clinic.id) { mutableStateOf<String?>(null) }
    var schedules by remember(clinic.id) { mutableStateOf(emptyList<ProfessionalSchedule>()) }
    var schedulesLoaded by remember(clinic.id) { mutableStateOf(false) }
    var schedulesFailed by remember(clinic.id) { mutableStateOf(false) }
    var scheduleEmail by remember(clinic.id, scheduleOf) { mutableStateOf(scheduleOf) }
    var appointments by remember { mutableStateOf<List<Appointment>?>(null) }
    var free by remember { mutableStateOf(emptyList<Pair<Long, Slot>>()) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var booking by remember { mutableStateOf<BookingDraft?>(null) }
    var rescheduling by remember { mutableStateOf<Appointment?>(null) }
    val days = if (week) weekOf(day) else listOf(day)
    // Health staff see only their own agenda (R-21): the filter would offer nothing.
    val ownOnly = !clinic.isAdmin && clinic.role == Role.WORKER && clinic.myStaffType.seesClinical

    // H3: only presses made while this screen is shown open the dialog; coming back to the agenda doesn't replay one.
    var handledRequests by remember { mutableStateOf(bookRequests) }
    LaunchedEffect(bookRequests) {
        if (bookRequests > handledRequests) {
            handledRequests = bookRequests
            // The header's branch, unless the professional filtered on doesn't work there.
            val pro = schedules.firstOrNull { it.email == professional }
            val branch = branchId?.takeIf { id -> pro == null || pro.hours.any { it.branchId == id } }
            booking = BookingDraft(professional = professional, branchId = branch, date = day)
        }
    }
    LaunchedEffect(clinic.id, reload) {
        schedulesFailed = false
        when (val result = api.schedules(token, clinic.id)) {
            is ApiResult.Ok -> { schedules = result.value; schedulesLoaded = true }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> schedulesFailed = true // the agenda still works; only the filter, free slots and «Horario» are missing
        }
    }
    LaunchedEffect(clinic.id, day, week, professional, reload, schedules, branchId) {
        failed = false
        when (val result = api.appointments(token, clinic.id, days.first(), days.last(), professional)) {
            is ApiResult.Ok -> appointments = result.value.filter { branchId == null || it.branchId == branchId }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
        val pro = schedules.firstOrNull { it.email == professional }
        free = if (week || pro == null) emptyList() else pro.hours.filter { it.day == day.dayOfWeek }.map { it.branchId }.distinct()
            .filter { b -> clinic.mayBook(pro.email, b, me) && (branchId == null || b == branchId) }
            .flatMap { b -> (api.availability(token, clinic.id, pro.email, b, day) as? ApiResult.Ok)?.value.orEmpty().map { b to it } }
            .sortedBy { it.second.start }
    }

    val tabs = clinic.editsSchedules
    Column(modifier.fillMaxSize()) {
    if (tabs) {
        SecondaryTabRow(selectedTabIndex = if (tab == AgendaTab.SCHEDULE) 1 else 0, modifier = Modifier.widthIn(max = 400.dp)) {
            Tab(selected = tab == AgendaTab.APPOINTMENTS, onClick = { onTabChange(AgendaTab.APPOINTMENTS) }, text = { Text(stringResource(Res.string.agenda_tab_appointments)) })
            Tab(
                selected = tab == AgendaTab.SCHEDULE,
                onClick = { if (tab != AgendaTab.SCHEDULE) { professional?.let { scheduleEmail = it }; onTabChange(AgendaTab.SCHEDULE) } },
                text = { Text(stringResource(Res.string.agenda_tab_schedule)) },
            )
        }
    }
    if (tabs && tab == AgendaTab.SCHEDULE) {
        SchedulePage(
            token, clinic, me, schedules.takeIf { schedulesLoaded }, schedulesFailed, scheduleEmail, onProfessionalChange = { scheduleEmail = it },
            scheduleState, snackbar, onRetry = { reload++ }, onSaved = { reload++ }, onSessionExpired = onSessionExpired, modifier = Modifier.weight(1f),
        )
        return@Column
    }
    // Bottom room so the last appointment scrolls above the FAB, as on every other page.
    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            SingleChoiceSegmentedButtonRow {
                listOf(false to Res.string.agenda_day, true to Res.string.agenda_week).forEachIndexed { i, (isWeek, label) ->
                    SegmentedButton(selected = week == isWeek, onClick = { week = isWeek }, shape = SegmentedButtonDefaults.itemShape(i, 2)) {
                        Text(stringResource(label))
                    }
                }
            }
            val step = if (week) 7 else 1
            // One unit: on a phone the arrows never end up on different lines from the day they move.
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { day = day.minus(DatePeriod(days = step)) }) {
                    Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.agenda_previous))
                }
                Text(
                    if (week) "${days.first().display()} – ${days.last().display()}" else dayTitle(day),
                    style = MaterialTheme.typography.titleMedium,
                )
                IconButton(onClick = { day = day.plus(DatePeriod(days = step)) }) {
                    Icon(painterResource(Res.drawable.ic_chevron_right), stringResource(Res.string.agenda_next))
                }
            }
            TextButton(onClick = { day = clinic.nowIn(null).date }) { Text(stringResource(Res.string.agenda_today)) }
        }
        if (!ownOnly && schedules.isNotEmpty()) {
            ChoiceField(
                schedules.firstOrNull { it.email == professional }, listOf<ProfessionalSchedule?>(null) + schedules,
                { it?.displayName ?: stringResource(Res.string.agenda_all_professionals) },
                { professional = it?.email }, Res.string.agenda_professional, Modifier.widthIn(max = 360.dp),
            )
        }
        val list = appointments
        // Whose agenda this is, when it is one person's: without hours nobody can book them (the empty state says so).
        val subject = schedules.firstOrNull { it.email == (professional ?: me.takeIf { ownOnly }) }
        when {
            failed -> Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                RetryEmptyState(Res.string.agenda_error_title, Res.string.agenda_error_body, onRetry = { reload++ })
            }
            list == null -> Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() && subject != null && subject.hours.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                val mayEdit = tabs && clinic.mayEditSchedule(subject.email, subject.branchId, me)
                EmptyState(
                    Res.drawable.ic_event, Res.string.agenda_no_hours_title,
                    if (mayEdit) Res.string.agenda_no_hours_body else Res.string.agenda_no_hours_body_readonly,
                    action = if (mayEdit) ({
                        OutlinedButton(onClick = { scheduleEmail = subject.email; onTabChange(AgendaTab.SCHEDULE) }) { Text(stringResource(Res.string.schedule_configure)) }
                    }) else null,
                )
            }
            list.isEmpty() && free.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                EmptyState(Res.drawable.ic_event, Res.string.agenda_empty_title, Res.string.agenda_empty_body)
            }
            else -> byDay(list, days).filter { (d, items) -> !week || items.isNotEmpty() || d == day }.forEach { (d, items) ->
                if (week) Text(dayTitle(d), style = MaterialTheme.typography.titleSmall)
                OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    if (items.isEmpty() && free.isEmpty()) {
                        Text(stringResource(Res.string.agenda_day_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AppointmentItems(
                        items, token, clinic, me, snackbar, onChanged = { reload++ }, onOpenConsultation = onOpenConsultation,
                        onReschedule = { rescheduling = it }, onSessionExpired = onSessionExpired, showProfessional = professional == null,
                    )
                    free.forEach { (branchId, slot) ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${slot.start.hhmm()}–${slot.end.hhmm()}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.widthIn(min = timeColumnWidth()))
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(Res.string.agenda_free), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { booking = BookingDraft(professional = professional, branchId = branchId, date = day, slot = slot) }) {
                                Text(stringResource(Res.string.agenda_book))
                            }
                        }
                    }
                }
            }
        }
    }
    }
    booking?.let { draft ->
        BookingDialog(
            token, clinic, me, draft, patients, onDismiss = { booking = null },
            onBooked = { booking = null; reload++ }, onSessionExpired = onSessionExpired, onAddPatient = onAddPatient,
        )
    }
    rescheduling?.let { a ->
        BookingDialog(
            token, clinic, me, BookingDraft(a.document, a.professionalEmail, a.branchId, a.start.date), patients,
            onDismiss = { rescheduling = null }, onBooked = { rescheduling = null; reload++ }, onSessionExpired = onSessionExpired,
            rescheduling = a,
        )
    }
}
