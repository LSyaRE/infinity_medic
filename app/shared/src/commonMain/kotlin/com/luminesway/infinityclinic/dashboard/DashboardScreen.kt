package com.luminesway.infinityclinic.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.agenda.AgendaApi
import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.attendsPatients
import com.luminesway.infinityclinic.agenda.nowIn
import com.luminesway.infinityclinic.agenda.ProfessionalSchedule
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.Member
import com.luminesway.infinityclinic.consultations.issuerGaps
import com.luminesway.infinityclinic.consultations.maxRestDays
import com.luminesway.infinityclinic.consultations.prescribes
import com.luminesway.infinityclinic.settings.LocalAppSettings
import com.luminesway.infinityclinic.ui.ActionNotice
import com.luminesway.infinityclinic.ui.ProfileIncompleteNotice
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.rememberFileSaver
import com.luminesway.infinityclinic.reports.ClinicReport
import com.luminesway.infinityclinic.reports.DayCount
import com.luminesway.infinityclinic.reports.reportRangeErrors
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.AppointmentRow
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.RetryEmptyState
import com.luminesway.infinityclinic.ui.StatTile
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** What the home dashboard shows, in this order. */
enum class DashboardSection { MY_DAY, PERMITS, METRICS }

/**
 * F10: the sections [clinic]'s signed-in account gets on [today]. MY_DAY for whoever sees patients (their own
 * appointments) and for reception and administration workers (their branch's); PERMITS for the administrator when
 * an ACESS permit is due (R-50); METRICS for the administrator and branch heads, the only ones the server reports to
 * (R-21).
 */
internal fun dashboardSections(clinic: Clinic, today: LocalDate): List<DashboardSection> = buildList {
    if (clinic.myStaffType.attendsPatients || (clinic.role == Role.WORKER && !clinic.myStaffType.seesClinical)) add(DashboardSection.MY_DAY)
    if (clinic.isAdmin && clinic.branches.any { it.permitNeedsRenewal(today) }) add(DashboardSection.PERMITS)
    if (clinic.role != Role.WORKER) add(DashboardSection.METRICS)
}

/**
 * The home page (F10): today's appointments, ACESS permits about to expire and the clinic's activity over a range
 * (last 30 days by default), with a CSV download. Incidents are not repeated here: `IncidentNotice` already sits
 * under the header on every page. A 403 for the report (an old role) hides the metrics and keeps the rest.
 *
 * @param me the signed-in account's e-mail: their own appointments make up «Mi día».
 * @param onOpenAppointment runs when an appointment of today is pressed; the caller opens the agenda.
 * @param branchId the branch picked in the header: today's list shows only its appointments; null shows all. The
 *   activity report stays clinic-wide (its server route has no branch filter) and the permits stay all (R-50).
 * @param profile the signed-in account's profile, null until loaded: «Primeros pasos» for the administrator (O3), and
 *   for other health staff who issue documents, a [ProfileIncompleteNotice] while it lacks what R-42 asks (O4).
 *   Other staff who see patients and have no working hours get «Configura tu horario…» ([ActionNotice]).
 * @param hasPatient whether the clinic has a patient of its own; null while the list loads.
 * @param onOpenStep runs when a step of «Primeros pasos» is pressed, or with [FirstStep.PROFILE] on «Completar perfil»
 *   and [FirstStep.SCHEDULE] on «Configurar horario»;
 *   the caller opens the place where it is done.
 */
@Composable
fun DashboardScreen(
    token: String,
    clinic: Clinic,
    me: String,
    snackbar: SnackbarHostState,
    onSessionExpired: () -> Unit,
    onOpenAppointment: (Appointment) -> Unit,
    profile: Profile?,
    hasPatient: Boolean?,
    onOpenStep: (FirstStep) -> Unit,
    modifier: Modifier = Modifier,
    branchId: Long? = null,
) {
    val today = clinic.nowIn(null).date
    var metricsRefused by remember(clinic.id) { mutableStateOf(false) }
    val sections = dashboardSections(clinic, today).filter { it != DashboardSection.METRICS || !metricsRefused }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (sections.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                EmptyState(Res.drawable.ic_dashboard, Res.string.dashboard_nothing_title, Res.string.dashboard_nothing_body)
            }
        }
        if (clinic.isAdmin) FirstSteps(token, clinic, me, profile, hasPatient, onSessionExpired, onOpenStep)
        else if (profile != null && issuesDocuments(clinic, profile)) {
            profile.issuerGaps().takeIf { it.isNotEmpty() }?.let { ProfileIncompleteNotice(it, onOpenProfile = { onOpenStep(FirstStep.PROFILE) }) }
        }
        if (!clinic.isAdmin && clinic.myStaffType.attendsPatients) ScheduleNotice(token, clinic, me, onSessionExpired, onOpen = { onOpenStep(FirstStep.SCHEDULE) })
        if (DashboardSection.MY_DAY in sections) MyDay(token, clinic, me, today, branchId, onSessionExpired, onOpenAppointment)
        if (DashboardSection.PERMITS in sections) Permits(clinic, today)
        if (DashboardSection.METRICS in sections) Metrics(token, clinic, today, snackbar, onSessionExpired, onRefused = { metricsRefused = true })
    }
}

/** O4, R-42: whether the signed-in account prescribes or certifies here, so an incomplete profile stops it. */
internal fun issuesDocuments(clinic: Clinic, profile: Profile): Boolean =
    clinic.myStaffType.prescribes || maxRestDays(clinic.myStaffType, profile.specialty, null, false) != null

/**
 * O3: «Primeros pasos» for the administrator, until every step is done or it is hidden on this device. Loads the team
 * and the schedules (routes the app already calls) and waits for them and the profile, so no step flashes undone.
 */
@Composable
private fun FirstSteps(
    token: String, clinic: Clinic, me: String, profile: Profile?, hasPatient: Boolean?,
    onSessionExpired: () -> Unit, onOpenStep: (FirstStep) -> Unit,
) {
    val settings = LocalAppSettings.current
    var hidden by remember(clinic.id) { mutableStateOf(settings.firstStepsHidden(clinic.id)) }
    if (hidden) return
    var members by remember(clinic.id) { mutableStateOf<List<Member>?>(null) }
    var schedules by remember(clinic.id) { mutableStateOf<List<ProfessionalSchedule>?>(null) }
    LaunchedEffect(clinic.id) {
        when (val result = ClinicApi().members(token, clinic.id)) {
            is ApiResult.Ok -> members = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> Unit // unknown: the card stays away rather than show a step undone that may be done
        }
    }
    LaunchedEffect(clinic.id) {
        when (val result = AgendaApi().schedules(token, clinic.id)) {
            is ApiResult.Ok -> schedules = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> Unit
        }
    }
    if (profile == null || members == null || schedules == null || hasPatient == null) return
    val done = firstStepsDone(profile, clinic, me, members, schedules, hasPatient)
    if (done.size == FirstStep.entries.size) return
    FirstStepsCard(done, onOpenStep, onHide = { hidden = true; settings.hideFirstSteps(clinic.id) })
}

/** «Configura tu horario para recibir citas» while [me] has no working hours here; nothing while loading or on failure. */
@Composable
private fun ScheduleNotice(token: String, clinic: Clinic, me: String, onSessionExpired: () -> Unit, onOpen: () -> Unit) {
    var hasHours by remember(clinic.id) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(clinic.id) {
        when (val result = AgendaApi().schedules(token, clinic.id)) {
            is ApiResult.Ok -> hasHours = result.value.firstOrNull { it.email == me }?.hours?.isNotEmpty() ?: true
            ApiResult.SessionExpired -> onSessionExpired()
            else -> Unit
        }
    }
    if (hasHours == false) ActionNotice(stringResource(Res.string.schedule_notice), stringResource(Res.string.schedule_configure), onOpen)
}

@Composable
private fun SectionTitle(text: StringResource) = Text(stringResource(text), style = MaterialTheme.typography.titleMedium)

@Composable
private fun SectionCard(content: @Composable ColumnScope.() -> Unit) =
    OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { Column(content = content) }

@Composable
private fun MyDay(token: String, clinic: Clinic, me: String, today: LocalDate, branchId: Long?, onSessionExpired: () -> Unit, onOpen: (Appointment) -> Unit) {
    val api = remember { AgendaApi() }
    var list by remember(clinic.id) { mutableStateOf<List<Appointment>?>(null) }
    var failed by remember(clinic.id) { mutableStateOf(false) }
    // Health staff: their own appointments. Reception and administration: their branch's, as the server filters (R-21).
    val own = clinic.myStaffType.attendsPatients
    LaunchedEffect(clinic.id, today) {
        when (val result = api.appointments(token, clinic.id, today, today, professional = if (own) me else null)) {
            is ApiResult.Ok -> { list = result.value; failed = false }
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(if (own) Res.string.dashboard_my_day else Res.string.dashboard_branch_day)
        SectionCard {
            val items = list?.filter { branchId == null || it.branchId == branchId }
            when {
                failed -> Text(stringResource(Res.string.dashboard_today_error), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                items == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                items.isEmpty() -> Text(stringResource(Res.string.dashboard_today_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> items.forEachIndexed { i, a ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AppointmentRow(a, showProfessional = !own, onClick = { onOpen(a) })
                }
            }
        }
    }
}

/** R-50: a persistent card per branch whose ACESS permit expires within 30 days or already did. */
@Composable
private fun Permits(clinic: Clinic, today: LocalDate) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(Res.string.dashboard_permits)
        clinic.branches.filter { it.permitNeedsRenewal(today) }.forEach { branch ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(Res.drawable.ic_warning), contentDescription = null)
                    Text(stringResource(Res.string.clinic_permit_notice, branch.name, branch.permitExpiresOn!!.display()), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Metrics(token: String, clinic: Clinic, today: LocalDate, snackbar: SnackbarHostState, onSessionExpired: () -> Unit, onRefused: () -> Unit) {
    val api = remember { ReportApi() }
    val scope = rememberCoroutineScope()
    var from by remember(clinic.id) { mutableStateOf(today.minus(DatePeriod(days = 29))) }
    var to by remember(clinic.id) { mutableStateOf(today) }
    var report by remember(clinic.id) { mutableStateOf<ClinicReport?>(null) }
    var failed by remember(clinic.id) { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var downloading by remember { mutableStateOf(false) }
    val rangeOk = reportRangeErrors(from, to).isEmpty()
    LaunchedEffect(clinic.id, from, to, reload) {
        if (!rangeOk) return@LaunchedEffect
        failed = false
        report = null
        when (val result = api.report(token, clinic.id, from, to)) {
            is ApiResult.Ok -> report = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            ApiResult.Rejected -> onRefused()
            else -> failed = true
        }
    }
    suspend fun notify(text: StringResource) {
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(getString(text), withDismissAction = true)
    }
    val saveFile = rememberFileSaver { saved -> if (saved) scope.launch { notify(Res.string.dashboard_csv_saved) } }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionTitle(if (clinic.role == Role.BRANCH_HEAD) Res.string.dashboard_branch_activity else Res.string.dashboard_clinic_activity)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            val shortcuts = listOf(
                Res.string.dashboard_range_7 to today.minus(DatePeriod(days = 6)),
                Res.string.dashboard_range_30 to today.minus(DatePeriod(days = 29)),
                Res.string.dashboard_range_month to LocalDate(today.year, today.month, 1),
            )
            shortcuts.forEach { (label, start) ->
                FilterChip(selected = from == start && to == today, onClick = { from = start; to = today }, label = { Text(stringResource(label)) })
            }
            OutlinedButton(
                enabled = rangeOk && !downloading,
                onClick = {
                    downloading = true
                    scope.launch {
                        when (val result = api.csv(token, clinic.id, from, to)) {
                            is ApiResult.Ok -> saveFile(result.value, reportFileName(from, to))
                            ApiResult.SessionExpired -> onSessionExpired()
                            else -> notify(Res.string.dashboard_csv_failed)
                        }
                        downloading = false
                    }
                },
            ) { Text(stringResource(Res.string.dashboard_csv)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DateField(from, { from = it }, stringResource(Res.string.dashboard_from), Modifier.widthIn(min = 160.dp, max = 220.dp), max = today)
            DateField(
                to, { to = it }, stringResource(Res.string.dashboard_to), Modifier.widthIn(min = 160.dp, max = 220.dp),
                error = if (rangeOk) null else stringResource(Res.string.dashboard_range_invalid), min = from, max = today,
            )
        }
        val r = report
        when {
            !rangeOk -> Unit
            failed -> Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                RetryEmptyState(Res.string.dashboard_report_error_title, Res.string.dashboard_report_error_body, onRetry = { reload++ })
            }
            r == null -> Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> ReportBody(r)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportBody(r: ClinicReport) {
    val tile = Modifier.widthIn(min = 150.dp)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatTile(stringResource(Res.string.stat_patients), "${r.patientsRegistered}", tile.weight(1f))
        // R-21: null for staff outside the health chain, so the tile isn't there at all.
        r.consultations?.let { StatTile(stringResource(Res.string.stat_consultations), "$it", tile.weight(1f)) }
        StatTile(stringResource(Res.string.stat_appointments), "${r.totalAppointments}", tile.weight(1f))
        StatTile(stringResource(Res.string.stat_no_show), formatRate(r.noShowRate), tile.weight(1f), supporting = stringResource(Res.string.stat_no_show_hint))
    }
    SectionTitle(Res.string.chart_title)
    SectionCard {
        DailyBars(r.days, Modifier.padding(16.dp))
        val busy = r.days.filter { it.total > 0 }
        if (busy.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // The chart's numbers as a table, always visible (dataviz): only days with appointments.
            Table(
                listOf(Res.string.chart_day, Res.string.chart_completed, Res.string.chart_open, Res.string.chart_no_show, Res.string.chart_cancelled),
                busy.map { d: DayCount -> listOf(d.date.display(), "${d.completed}", "${d.scheduled}", "${d.noShow}", "${d.cancelled}") },
            )
        }
    }
    if (r.professionals.isNotEmpty()) {
        SectionTitle(Res.string.professionals_title)
        SectionCard {
            Table(
                listOf(Res.string.professional_column, Res.string.stat_appointments, Res.string.chart_completed, Res.string.chart_no_show, Res.string.stat_no_show),
                r.professionals.map { listOf(it.name ?: it.email, "${it.total}", "${it.completed}", "${it.noShow}", formatRate(it.noShowRate)) },
            )
        }
    }
}

/**
 * A plain table: the first column wider and left-aligned, the numbers right-aligned so they line up. Narrower than
 * 600dp five columns don't fit (D5), so each row becomes two lines: its first cell, then «header value · …» muted.
 */
@Composable
private fun Table(headers: List<StringResource>, rows: List<List<String>>) {
    val labels = headers.map { stringResource(it) }
    BoxWithConstraints {
        if (maxWidth >= 600.dp) {
            Column(Modifier.padding(vertical = 8.dp)) {
                TableLine(labels, header = true)
                rows.forEach { TableLine(it, header = false) }
            }
        } else {
            Column {
                rows.forEachIndexed { i, cells ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(cells.first(), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            labels.drop(1).zip(cells.drop(1)) { label, value -> "$label $value" }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableLine(cells: List<String>, header: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        cells.forEachIndexed { i, cell ->
            Text(
                cell,
                Modifier.weight(if (i == 0) 2f else 1f),
                style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
                color = if (header) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End,
                maxLines = if (header) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
