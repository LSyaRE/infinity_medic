package com.luminesway.infinityclinic.patients

import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.heading
import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.settings.SettingsScreen
import com.luminesway.infinityclinic.settings.SETTINGS_TAB_GENERAL
import com.luminesway.infinityclinic.settings.SETTINGS_TAB_SERVER
import com.luminesway.infinityclinic.sync.SyncStatusPill
import com.luminesway.infinityclinic.isAppShortcut
import com.luminesway.infinityclinic.appKeyIsAlt
import com.luminesway.infinityclinic.altTypes
import com.luminesway.infinityclinic.pageActionHint
import com.luminesway.infinityclinic.ui.focusRing
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.AppNavigationBar
import com.luminesway.infinityclinic.AppNavigationRail
import com.luminesway.infinityclinic.RailWidth
import com.luminesway.infinityclinic.ShellBack
import com.luminesway.infinityclinic.shellBack
import com.luminesway.infinityclinic.visiting
import com.luminesway.infinityclinic.ui.SystemBackHandler
import com.luminesway.infinityclinic.ui.WindowSize
import com.luminesway.infinityclinic.ui.rememberPagination
import com.luminesway.infinityclinic.getPlatform
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DiscardDialog
import androidx.compose.ui.focus.onFocusChanged
import com.luminesway.infinityclinic.ui.RetryEmptyState
import com.luminesway.infinityclinic.ui.KeyHint
import com.luminesway.infinityclinic.ui.ShortcutsDialog
import com.luminesway.infinityclinic.ui.WithTooltip
import com.luminesway.infinityclinic.Destination
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.agenda.AgendaScreen
import com.luminesway.infinityclinic.agenda.AgendaTab
import com.luminesway.infinityclinic.agenda.ScheduleEditState
import com.luminesway.infinityclinic.agenda.editsSchedules
import com.luminesway.infinityclinic.agenda.Appointment
import com.luminesway.infinityclinic.agenda.PatientAppointments
import com.luminesway.infinityclinic.rememberFileSaver
import com.luminesway.infinityclinic.rememberPdfSaver
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.CloseAccountDialog
import com.luminesway.infinityclinic.auth.AuthApi
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.auth.ProfileAvatar
import com.luminesway.infinityclinic.auth.ProfileScreen
import com.luminesway.infinityclinic.clinics.TeamScreen
import com.luminesway.infinityclinic.medications.MedicationsScreen
import com.luminesway.infinityclinic.medications.editsMedications
import com.luminesway.infinityclinic.consultations.ConsultationsScreen
import com.luminesway.infinityclinic.consultations.ExamOrdersScreen
import com.luminesway.infinityclinic.consultations.PatientPrescriptionsScreen
import com.luminesway.infinityclinic.consultations.IssuerGap
import com.luminesway.infinityclinic.consultations.issuerGaps
import com.luminesway.infinityclinic.consultations.prescribes
import com.luminesway.infinityclinic.destinationsFor
import com.luminesway.infinityclinic.clinics.Branch
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.activeBranch
import com.luminesway.infinityclinic.settings.LocalAppSettings
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.ClinicDangerZone
import com.luminesway.infinityclinic.clinics.ClinicEditor
import com.luminesway.infinityclinic.clinics.ClinicSpecialties
import com.luminesway.infinityclinic.clinics.ClinicSwitcher
import com.luminesway.infinityclinic.clinics.ClinicsList
import com.luminesway.infinityclinic.clinics.IncidentNotice
import com.luminesway.infinityclinic.dashboard.DashboardScreen
import com.luminesway.infinityclinic.dashboard.FirstStep
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.RoleTag
import androidx.compose.ui.text.style.TextOverflow
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.DrawableResource
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.PatientBand
import com.luminesway.infinityclinic.agenda.attendsPatients
import com.luminesway.infinityclinic.consultations.ordersExams
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ContentMaxWidth = 960.dp
/** A3: the patients list and the open record together, on Large windows. */
private val ListDetailMaxWidth = 1280.dp
private val ListPaneWidth = 340.dp
/** Where a picked patient replaces the page; anywhere else, picking one goes to Pacientes first (H2). */
private val PatientDestinations = setOf(Destination.DASHBOARD, Destination.AGENDA, Destination.PATIENTS)

/**
 * App shell for the active [clinic]: header (its logo and name), search and navigation (bottom bar on phones, rail
 * from 600dp) shared by every destination; only the body changes. Patients come from the server, scoped to the clinic.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MainScreen(
    snackbar: SnackbarHostState,
    session: AuthResponse,
    clinic: Clinic,
    clinics: List<Clinic>,
    onClinicSaved: (clinic: Clinic, activate: Boolean) -> Unit,
    onClinicSelected: (Clinic) -> Unit,
    onLogout: () -> Unit,
    onSessionExpired: () -> Unit,
    onDeleteClinic: (clinic: Clinic, onDeleted: () -> Unit) -> Unit = { _, _ -> },
    onClinicTerminated: (Clinic) -> Unit = {},
    onAccountClosed: () -> Unit = onLogout,
) {
    val api = remember { PatientApi() }
    var closingAccount by remember { mutableStateOf(false) }
    // The signed-in person's profile (header avatar, "Mi perfil"); null until loaded.
    val authApi = remember { AuthApi() }
    var profile by remember { mutableStateOf<Profile?>(null) }
    var profileFailed by remember { mutableStateOf(false) }
    var profileReload by remember { mutableStateOf(0) }
    var profileDirty by remember { mutableStateOf(false) }
    var profileSaveRequests by remember { mutableStateOf(0) }
    var profileSaving by remember { mutableStateOf(false) }
    // Waiting for their delete confirmation.
    var clinicToDelete by remember { mutableStateOf<Clinic?>(null) }
    var patientToDelete by remember { mutableStateOf<PatientSummary?>(null) }
    var patientToErase by remember { mutableStateOf<PatientSummary?>(null) }
    val clinicApi = remember { ClinicApi() }
    // null = the Clínicas list; id 0 = new clinic page, otherwise editing that clinic.
    var clinicDraft by remember { mutableStateOf<Clinic?>(null) }
    var savingClinic by remember { mutableStateOf(false) }
    // Unsaved edits in the clinic editor, a leave waiting for "Descartar", and Ctrl/⌘+S presses for the form.
    var clinicDirty by remember { mutableStateOf(false) }
    var pendingLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    var clinicSaveRequests by remember { mutableStateOf(0) }
    // With «Todas las sucursales», the branch the last new patient was registered in, while the app is open.
    var lastBranchId by remember(clinic.id) { mutableStateOf<Long?>(null) }
    // The branch the header names, remembered per clinic on this device; null = every branch (the administrator's).
    val settings = LocalAppSettings.current
    var storedBranch by remember(clinic.id) { mutableStateOf(settings.branchFor(clinic.id)) }
    val activeBranch = clinic.activeBranch(storedBranch)
    // A stored branch that no longer exists is dropped: the device goes back to «Todas».
    LaunchedEffect(clinic.id, activeBranch, storedBranch) {
        if (clinic.isAdmin && storedBranch != null && activeBranch == null) { storedBranch = null; settings.updateBranch(clinic.id, null) }
    }
    // Agenda and today's list follow the branch the administrator picked; heads and workers are already scoped by the server.
    val branchFilter = activeBranch?.id?.takeIf { clinic.isAdmin }
    var patients by remember { mutableStateOf(emptyList<PatientSummary>()) }
    var loading by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    // One page for the table and the list beside a patient (A3), so either opens where the other was.
    val patientsPage = rememberPagination(patients, PATIENTS_PAGE_SIZE)
    var shortcutsOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // H10: why the open patient form's last save failed, shown inside it.
    var patientError by remember { mutableStateOf<String?>(null) }
    // H1: the shell itself has focus, not a field (or button) inside it; only then do printable keys act as shortcuts.
    var shellFocused by remember { mutableStateOf(false) }
    // null = closed; otherwise the modal is open, prefilled with this name (from search) or empty.
    var newPatientName by remember { mutableStateOf<String?>(null) }
    // E3: set when the modal was opened from the booking dialog: the saved patient goes back there instead of opening.
    var onPatientCreated by remember { mutableStateOf<((PatientSummary) -> Unit)?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var destination by remember { mutableStateOf(Destination.DASHBOARD) }
    var settingsTab by rememberSaveable { mutableIntStateOf(SETTINGS_TAB_GENERAL) }
    // A4: the destinations system back walks through, most recent last ([visiting]).
    var history by remember { mutableStateOf(emptyList<Destination>()) }
    fun navigate(to: Destination) { history = history.visiting(destination, to); destination = to }
    var selectedPatient by remember { mutableStateOf<PatientSummary?>(null) }
    // The open section replaces the patient's overview; another patient starts on the overview.
    var openSection by remember(selectedPatient?.document) { mutableStateOf<PatientSection?>(null) }
    // F8: a consultation to open once that patient's record is selected (from the agenda).
    var pendingConsultation by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedPatient?.document) {
        if (pendingConsultation != null && pendingConsultation == selectedPatient?.document) openSection = PatientSection.HISTORY
        pendingConsultation = null
    }
    var bookRequests by remember { mutableStateOf(0) }
    var medicationRequests by remember { mutableStateOf(0) }
    // Agenda › Horario (H1): the tab, the professional it opens on (Equipo's ⋮) and its editor's title-row save (H8).
    var agendaTab by remember { mutableStateOf(AgendaTab.APPOINTMENTS) }
    var scheduleOf by remember { mutableStateOf<String?>(null) }
    val scheduleForm = remember { ScheduleEditState() }
    LaunchedEffect(destination) { if (destination != Destination.AGENDA) { agendaTab = AgendaTab.APPOINTMENTS; scheduleOf = null } }
    val rootFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val createPatient: (String?) -> Unit = { name ->
        searchOpen = false
        onPatientCreated = null
        newPatientName = name.orEmpty()
    }
    val editingClinic = destination == Destination.CLINICS && clinicDraft != null
    // Every way out of the clinic editor goes through here: with unsaved edits it asks first.
    fun guarded(leave: () -> Unit) {
        // Reads the state now, not the composition's copy: these run later, from callbacks.
        val unsaved = (destination == Destination.CLINICS && clinicDraft != null && clinicDirty) ||
            (destination == Destination.PROFILE && profileDirty) ||
            (destination == Destination.AGENDA && scheduleForm.shown && scheduleForm.dirty)
        if (unsaved) pendingLeave = leave else leave()
    }
    val openClinicEditor: (Clinic) -> Unit = { draft ->
        guarded {
            navigate(Destination.CLINICS)
            selectedPatient = null
            clinicDraft = draft
        }
    }
    LaunchedEffect(clinicDraft) { clinicDirty = false } // a new (or no) form starts clean
    LaunchedEffect(destination) { if (destination != Destination.PROFILE) profileDirty = false }
    LaunchedEffect(session, profileReload) {
        profileFailed = false
        when (val result = authApi.profile(session.token)) {
            is ApiResult.Ok -> profile = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> profileFailed = true
        }
    }
    suspend fun notify(text: String) {
        // Replace whatever is showing (e.g. the persistent "disconnected" notice) so this is seen now.
        snackbar.currentSnackbarData?.dismiss()
        snackbar.showSnackbar(text, withDismissAction = true)
    }
    fun sessionExpired() = onSessionExpired() // App shows the notice: this screen is about to leave
    // R-40: the server builds the PDF; saved under a random name, never the patient's (confidentialFileName).
    val savePdf = rememberPdfSaver { saved -> if (saved) scope.launch { notify(getString(Res.string.patient_pdf_saved)) } }
    fun downloadPdf(p: PatientSummary) = scope.launch {
        when (val result = api.historyPdf(session.token, clinic.id, p.document)) {
            is ApiResult.Ok -> savePdf(result.value, confidentialFileName("historia"), Res.string.pdf_doc_history)
            ApiResult.SessionExpired -> sessionExpired()
            else -> notify(getString(Res.string.patient_pdf_failed))
        }
    }
    // R-50: the ACESS permit warning is a persistent card on the dashboard (F10), not a snackbar.

    // One way to change clinic (header, list, Ctrl+1–9), always with a way back.
    // Mid-edit it closes the editor (asking first), so the header never names one clinic while another is edited.
    fun switchTo(picked: Clinic) {
        if (picked.id == clinic.id) return
        if (destination == Destination.CLINICS && clinicDraft != null) return guarded { clinicDraft = null; switchTo(picked) }
        if (scheduleForm.shown && scheduleForm.dirty) return guarded { switchTo(picked) }
        val previous = clinic
        onClinicSelected(picked)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                getString(Res.string.clinic_switched, picked.name),
                actionLabel = getString(Res.string.action_undo),
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) onClinicSelected(previous)
        }
    }

    // Like switching clinic, with a way back; Ctrl/⌘+1–9 stays for clinics.
    fun switchBranch(picked: Branch?) {
        val previous = storedBranch
        if (picked?.id == previous) return
        val clinicId = clinic.id
        fun set(id: Long?) { storedBranch = id; settings.updateBranch(clinicId, id) }
        set(picked?.id)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                getString(Res.string.clinic_switched, picked?.name ?: getString(Res.string.branch_all)),
                actionLabel = getString(Res.string.action_undo),
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) set(previous)
        }
    }

    // F8: the professional started an appointment: open that patient's consultations (R-21: the health chain only).
    fun openConsultation(a: Appointment) {
        if (!clinic.myStaffType.seesClinical) return
        val current = selectedPatient
        if (current?.document == a.document) {
            openSection = PatientSection.HISTORY
            return
        }
        val row = patients.firstOrNull { it.document == a.document } ?: return run { scope.launch { notify(getString(Res.string.patient_open_failed)) } }
        pendingConsultation = a.document
        selectedPatient = row
    }

    fun goTo(picked: Destination) = guarded {
        navigate(picked)
        selectedPatient = null
        clinicDraft = null
    }
    // H1: Agenda › Horario, on [email]'s schedule (null: the account's own, or the first it may edit).
    fun openSchedule(email: String?) = guarded {
        navigate(Destination.AGENDA)
        selectedPatient = null
        clinicDraft = null
        agendaTab = AgendaTab.SCHEDULE
        scheduleOf = email
    }
    // A4: back from a destination goes to the one before it, or to Inicio.
    fun goBack() = guarded {
        destination = history.lastOrNull() ?: Destination.DASHBOARD
        history = history.dropLast(1)
        selectedPatient = null
        clinicDraft = null
    }
    // H2: a patient picked in search or just registered opens on their overview, from any destination: pages that
    // can't show a patient (Configuración, Equipo, Clínicas, Mi perfil) hand over to Pacientes.
    // P1: picking the open patient again (list pane, search) only returns to the overview: the loaded record stays,
    // never the list row, which lacks the allergies (R-43) and would read «Alergias no registradas».
    fun openPatient(p: PatientSummary) = guarded {
        if (destination !in PatientDestinations) navigate(Destination.PATIENTS)
        clinicDraft = null
        selectedPatient = selectedPatient.reselect(p)
        openSection = null
    }
    // R-22: opening a record goes through the server, which logs the READ. The list row lacks clinical data and a
    // catastrophic patient's names (F1 T5, R-08, R-21), so edits wait for the record: saving the row would send them
    // empty. If it can't be opened, the row is closed with an error instead of left on screen.
    val opened = selectedPatient
    var recordLoaded by remember(opened?.clinicId, opened?.document) { mutableStateOf(false) }
    LaunchedEffect(opened?.clinicId, opened?.document) {
        if (opened == null) return@LaunchedEffect
        when (val result = api.get(session.token, clinic.id, opened.document)) {
            is ApiResult.Ok -> if (selectedPatient?.document == opened.document) {
                selectedPatient = result.value
                recordLoaded = true
            }
            ApiResult.SessionExpired -> sessionExpired()
            else -> if (selectedPatient?.document == opened.document) {
                selectedPatient = null
                notify(getString(Res.string.patient_open_failed))
            }
        }
    }
    // Switching to a clinic where the account is a worker: "Equipo" isn't there, so back to Inicio.
    LaunchedEffect(clinic.managesTeam) { if (destination == Destination.TEAM && !clinic.managesTeam) destination = Destination.DASHBOARD }
    // R-08: a catastrophic patient's name shows only for the record it was asked on, and the server logs it (R-22).
    var nameShownFor by remember(selectedPatient?.document) { mutableStateOf<String?>(null) }
    fun revealName(p: PatientSummary) = scope.launch {
        when (api.revealName(session.token, p.clinicId, p.document)) {
            is ApiResult.Ok -> nameShownFor = p.document
            ApiResult.SessionExpired -> sessionExpired()
            else -> notify(getString(Res.string.patient_show_name_failed))
        }
    }
    // R-12: the selected patient's change history, once loaded; the server logs the READ (R-22) and hides what R-21 hides.
    var versionsShown by remember(selectedPatient?.document) { mutableStateOf<List<PatientVersion>?>(null) }
    fun showVersions(p: PatientSummary) = scope.launch {
        when (val result = api.versions(session.token, clinic.id, p.document)) {
            is ApiResult.Ok -> versionsShown = result.value
            ApiResult.SessionExpired -> sessionExpired()
            else -> notify(getString(Res.string.patient_versions_failed))
        }
    }
    // The patient open in the edit form, if any. R-08: the form shows the name, so a hidden one is revealed (and
    // logged, R-22) first.
    var editingPatient by remember { mutableStateOf<PatientSummary?>(null) }
    var editingStep by remember { mutableStateOf(NewPatientStep.IDENTITY) }
    fun editPatient(p: PatientSummary, step: NewPatientStep = NewPatientStep.IDENTITY) = scope.launch {
        editingStep = step
        if (!p.catastrophic || nameShownFor == p.document) { editingPatient = p; return@launch }
        when (api.revealName(session.token, p.clinicId, p.document)) {
            is ApiResult.Ok -> { nameShownFor = p.document; editingPatient = p }
            ApiResult.SessionExpired -> sessionExpired()
            else -> notify(getString(Res.string.patient_show_name_failed))
        }
    }
    // R-08: only the health chain marks it (R-21); the server keeps the replaced value (R-12).
    fun toggleCatastrophic(p: PatientSummary) = scope.launch {
        when (val result = api.update(session.token, p.clinicId, p.copy(catastrophic = !p.catastrophic))) {
            is ApiResult.Ok -> {
                patients = patients.map { if (it.clinicId == p.clinicId && it.document == p.document) result.value else it }
                if (selectedPatient?.document == p.document) selectedPatient = result.value
            }
            ApiResult.SessionExpired -> sessionExpired()
            else -> notify(getString(Res.string.patient_catastrophic_failed))
        }
    }

    // R-32: a data erasure request; the server erases the contact everywhere and logs it (R-22).
    fun eraseContact(p: PatientSummary) = scope.launch {
        when (val result = api.eraseContact(session.token, p.clinicId, p.document)) {
            is ApiResult.Ok -> {
                patients = patients.map { if (it.clinicId == p.clinicId && it.document == p.document) result.value else it }
                if (selectedPatient?.document == p.document) selectedPatient = result.value
                notify(getString(Res.string.patient_contact_erased, p.displayLabel))
            }
            ApiResult.SessionExpired -> sessionExpired()
            else -> notify(getString(Res.string.patient_erase_contact_failed))
        }
    }

    // Soft delete with undo; the list updates at once and comes back from the server on undo.
    fun deletePatient(target: PatientSummary) {
        scope.launch {
            when (api.delete(session.token, target.clinicId, target.document)) {
                is ApiResult.Ok -> {
                    patients = patients.filter { it.clinicId != target.clinicId || it.document != target.document }
                    if (selectedPatient?.document == target.document) selectedPatient = null
                    snackbar.currentSnackbarData?.dismiss()
                    val undo = snackbar.showSnackbar(
                        getString(Res.string.patient_deleted, target.displayLabel),
                        actionLabel = getString(Res.string.action_undo),
                        withDismissAction = true,
                    )
                    if (undo != SnackbarResult.ActionPerformed) return@launch
                    when (api.restore(session.token, target.clinicId, target.document)) {
                        is ApiResult.Ok -> reload++
                        ApiResult.SessionExpired -> sessionExpired()
                        else -> notify(getString(Res.string.patient_restore_failed))
                    }
                }
                ApiResult.SessionExpired -> sessionExpired()
                else -> notify(getString(Res.string.patient_delete_failed))
            }
        }
    }

    // R-41: the patient's data as JSON, under a name that doesn't identify them; the server logs the EXPORT.
    val saveFile = rememberFileSaver { saved -> if (saved) scope.launch { notify(getString(Res.string.clinic_exported)) } }
    fun exportPatient(target: PatientSummary) {
        scope.launch {
            when (val result = api.export(session.token, clinic.id, target.document)) {
                is ApiResult.Ok -> saveFile(result.value, confidentialFileName("paciente", "json"))
                ApiResult.SessionExpired -> sessionExpired()
                else -> notify(getString(Res.string.clinic_export_failed))
            }
        }
    }

    fun saveClinic(draft: Clinic, edited: Clinic) {
        savingClinic = true
        scope.launch {
            val result = clinicApi.save(session.token, edited, before = draft)
            savingClinic = false
            when (result) {
                is ApiResult.Ok -> {
                    val isNew = draft.id == 0L
                    clinicDraft = null
                    // A new clinic becomes the active one: it was created to work in it.
                    onClinicSaved(result.value, isNew)
                    notify(getString(if (isNew) Res.string.clinic_created else Res.string.clinic_saved, result.value.name))
                }
                ApiResult.SessionExpired -> sessionExpired()
                ApiResult.Rejected -> notify(getString(Res.string.save_rejected))
                else -> notify(getString(Res.string.save_failed_offline))
            }
        }
    }

    // Patients of the active clinic; switching clinics (or its sharing) reloads them.
    LaunchedEffect(session, clinic.id, clinic.sharePatients, reload) {
        selectedPatient = null
        patients = emptyList()
        loading = true
        loadFailed = false
        val result = api.list(session.token, clinic.id)
        loading = false
        when (result) {
            is ApiResult.Ok -> patients = result.value
            ApiResult.SessionExpired -> sessionExpired()
            else -> {
                loadFailed = true
                snackbar.currentSnackbarData?.dismiss()
                val action = snackbar.showSnackbar(
                    getString(Res.string.patients_load_failed),
                    actionLabel = getString(Res.string.server_retry),
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
                if (action == SnackbarResult.ActionPerformed) reload++
            }
        }
    }

    // A patient open (from Inicio, Agenda or Pacientes) replaces that page; the band names them instead of a title.
    val patientOpen = selectedPatient != null && destination in PatientDestinations
    val staff = clinic.myStaffType
    // R-21: a clinical section without seesClinical falls back to the overview.
    val section = openSection?.takeIf { !it.clinical || staff.seesClinical }
    // The section whose form the page action (or the overview, a consultation's «Exámenes») asked to open; the section
    // opens it and clears this. [examConsultation]: the consultation a new exam order is written on, null = the newest.
    var newRequestedIn by remember(selectedPatient?.document) { mutableStateOf<PatientSection?>(null) }
    var examConsultation by remember(selectedPatient?.document) { mutableStateOf<Long?>(null) }
    fun requestNew(target: PatientSection) {
        openSection = target
        newRequestedIn = target
    }
    // The Fixed Primary Action Rule: one filled button per page, at the end of the title row (≥600dp) or as a FAB.
    // Inside a patient it is the open section's (R-21: «Nueva consulta» only for whoever attends patients).
    val canConsult = staff.seesClinical && staff.attendsPatients
    val editable = recordLoaded && selectedPatient?.clinicId == clinic.id // the server edits only this clinic's own patients
    val scheduleTabOpen = destination == Destination.AGENDA && agendaTab == AgendaTab.SCHEDULE && clinic.editsSchedules && !patientOpen
    val pageAction: PageAction? = when {
        patientOpen -> when (section) {
            null -> if (canConsult) PageAction(Res.string.consultation_new) { requestNew(PatientSection.HISTORY) }
                else PageAction(Res.string.agenda_new) { requestNew(PatientSection.APPOINTMENTS) }
            PatientSection.HISTORY -> if (canConsult) PageAction(Res.string.consultation_new) { newRequestedIn = PatientSection.HISTORY } else null
            PatientSection.EXAMS -> if (staff.ordersExams) PageAction(Res.string.exam_new) { examConsultation = null; newRequestedIn = PatientSection.EXAMS } else null
            PatientSection.APPOINTMENTS -> PageAction(Res.string.agenda_new) { newRequestedIn = PatientSection.APPOINTMENTS }
            PatientSection.PERSONAL -> if (editable) PageAction(Res.string.action_edit, icon = null) { selectedPatient?.let { editPatient(it) } } else null
            // Without a baseline the empty state's «Registrar» is the page's action.
            PatientSection.ALLERGIES -> if (editable && selectedPatient?.hasBaseline() == true) {
                PageAction(Res.string.action_edit, icon = null) { selectedPatient?.let { editPatient(it, NewPatientStep.HEALTH) } }
            } else null
            PatientSection.PRESCRIPTIONS -> null // issued from a consultation
        }
        // F10: the dashboard has no primary action; creating a patient lives in Pacientes and search.
        editingClinic || destination in setOf(Destination.DASHBOARD, Destination.SETTINGS, Destination.TEAM, Destination.PROFILE) -> null
        destination == Destination.CLINICS -> PageAction(Res.string.clinic_new) { openClinicEditor(Clinic(name = "", uid = newUid())) }
        // H8: on «Horario» the filled button is «Guardar horario», drawn in the title row below.
        destination == Destination.AGENDA && scheduleTabOpen -> null
        destination == Destination.AGENDA -> PageAction(Res.string.agenda_new) { bookRequests++ }
        destination == Destination.MEDICATIONS -> if (clinic.editsMedications) PageAction(Res.string.medication_new) { medicationRequests++ } else null
        else -> PageAction(Res.string.patients_create) { createPatient(null) }
    }

    // Desk shortcuts ([deskShortcut]): search, new patient, the page's action, clinics, destinations, this list.
    // The palette and the dialogs handle their own keys; "/" and "?" only when no field has focus (H1).
    // Also when the clinic editor opens or closes: the button that opened it is gone and would take focus with it.
    // P10: the shell takes focus only when parked there on purpose; once focus leaves it, Tab never lands on it again
    // (an invisible stop). Its key handler still sees every key, as an ancestor of whatever has focus.
    // If focus drops out of the shell entirely (the focused button was disposed, focus was cleared), nothing would
    // see the keys any more: it parks again, which adds no Tab stop since it is only focusable while parked.
    var parked by remember { mutableStateOf(false) }
    var focusLost by remember { mutableIntStateOf(0) }
    LaunchedEffect(searchOpen, newPatientName, editingPatient, clinicDraft, focusLost) {
        if (!searchOpen && newPatientName == null && editingPatient == null) { parked = true; rootFocus.requestFocus() }
    }
    val shortcuts = Modifier.focusRequester(rootFocus)
        .onFocusChanged {
            shellFocused = it.isFocused
            if (!it.isFocused) parked = false
            if (!it.hasFocus) focusLost++
        }
        .focusProperties { canFocus = parked }
        .focusTarget()
        .onPreviewKeyEvent { event ->
        if (searchOpen || newPatientName != null || editingPatient != null || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val command = event.isCtrlPressed || event.isMetaPressed
        when {
            editingClinic && event.key == Key.Escape -> { guarded { clinicDraft = null }; true }
            // Esc on «Horario» goes back to «Citas», asking first with unsaved edits, as the clinic editor does.
            scheduleTabOpen && event.key == Key.Escape -> { guarded { agendaTab = AgendaTab.APPOINTMENTS }; true }
            scheduleTabOpen && isAppShortcut(event) && event.key == Key.S -> { scheduleForm.saveRequests++; true }
            // A7: Esc on a patient (overview or section, no dialog open: dialogs take their own keys) = ✕.
            patientOpen && event.key == Key.Escape -> { selectedPatient = null; true }
            editingClinic && isAppShortcut(event) && event.key == Key.S -> { clinicSaveRequests++; true }
            destination == Destination.PROFILE && isAppShortcut(event) && event.key == Key.S -> { profileSaveRequests++; true }
            else -> when (val shortcut = deskShortcut(
                event.key, event.utf16CodePoint, command, childFocused = !shellFocused,
                alt = event.isAltPressed, shift = event.isShiftPressed, web = appKeyIsAlt, altTypes = altTypes,
            )) {
                DeskShortcut.Search -> { searchOpen = true; true }
                DeskShortcut.Shortcuts -> { shortcutsOpen = true; true }
                DeskShortcut.NewPatient -> { createPatient(null); true }
                DeskShortcut.PageAction -> { pageAction?.onClick?.invoke(); true }
                is DeskShortcut.SwitchClinic -> { clinics.getOrNull(shortcut.index)?.let(::switchTo); true }
                is DeskShortcut.GoTo -> { destinationsFor(clinic).getOrNull(shortcut.index)?.let(::goTo); true }
                null -> false
            }
        }
    }

    // A4: system back (Android, iOS) closes the innermost page first; at Inicio it leaves the app.
    val back = shellBack(searchOpen, patientOpen, patientOpen && section != null, editingClinic, destination, scheduleTab = scheduleTabOpen)
    SystemBackHandler(enabled = back != null) {
        when (back) {
            ShellBack.CLOSE_SEARCH -> searchOpen = false
            ShellBack.CLOSE_SECTION -> openSection = null
            ShellBack.CLOSE_PATIENT -> selectedPatient = null
            ShellBack.CLOSE_CLINIC_EDITOR -> guarded { clinicDraft = null }
            ShellBack.CLOSE_SCHEDULE -> guarded { agendaTab = AgendaTab.APPOINTMENTS }
            ShellBack.PREVIOUS_DESTINATION -> goBack()
            null -> Unit
        }
    }

    SharedTransitionLayout(shortcuts.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A1/A2: a bottom bar on phones, a rail from 600dp; the page and header lay out by the width left beside it.
        val rail = WindowSize.of(maxWidth) != WindowSize.COMPACT
        val wide = WindowSize.of(if (rail) maxWidth - RailWidth else maxWidth) != WindowSize.COMPACT
        // A3: Pacientes on a Large window gets up to 1280dp (the header too, so both keep one axis); with a patient
        // open, the list stays beside the record.
        val large = WindowSize.of(maxWidth) == WindowSize.LARGE && destination == Destination.PATIENTS
        val listDetail = large && patientOpen && !loading && !loadFailed
        val contentMax = if (large) ListDetailMaxWidth else ContentMaxWidth
        // The page: its title row (or the patient's band) and body; beside the patients list when listDetail (A3).
        val page: @Composable ColumnScope.() -> Unit = {
            val current = selectedPatient
            if (patientOpen && current != null) {
                // The band is the patient's title row: «Pacientes ›» replaces the page title.
                // R-43: the row opened first lacks the allergies, so the strip waits for the record (never a false
                // «Alergias no registradas»).
                PatientBand(
                    current, nameShown = nameShownFor == current.document, showClinical = staff.seesClinical && recordLoaded,
                    onOpenList = { goTo(Destination.PATIENTS) },
                ) {
                    if (wide) pageAction?.let { PageActionButton(it, Modifier.padding(start = 8.dp)) }
                    if (section == null) {
                        PatientMenu(
                            current,
                            onEdit = if (editable) ({ editPatient(current) }) else null,
                            // R-21: the history is clinical data; the server refuses it to the rest too.
                            onDownloadPdf = if (staff.seesClinical) ({ downloadPdf(current) }) else null,
                            onExport = if (staff.seesClinical) ({ exportPatient(current) }) else null,
                            onShowVersions = { showVersions(current) },
                            onToggleCatastrophic = if (recordLoaded && staff.seesClinical) ({ toggleCatastrophic(current) }) else null,
                            onEraseContact = if (clinic.isAdmin && current.clinicId == clinic.id) ({ patientToErase = current }) else null,
                            onDelete = if (current.clinicId == clinic.id) ({ patientToDelete = current }) else null,
                        )
                        IconButton(onClick = { selectedPatient = null }) {
                            Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.patient_close))
                        }
                    }
                }
            } else {
                // A form page's save sits in its title row, with «Cambios sin guardar» beside it (below on phones).
                val draft = clinicDraft
                val unsaved = when {
                    editingClinic -> clinicDirty && draft?.id != 0L
                    destination == Destination.PROFILE -> profileDirty
                    scheduleTabOpen -> scheduleForm.shown && scheduleForm.dirty
                    else -> false
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (editingClinic) {
                        // Back to the list: the page replaces it, so the way out sits where the eye starts.
                        WithTooltip(stringResource(Res.string.action_back)) {
                            IconButton(onClick = { guarded { clinicDraft = null } }, modifier = Modifier.offset(x = (-12).dp)) {
                                Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.action_back))
                            }
                        }
                    }
                    Text(
                        when {
                            draft == null || !editingClinic -> stringResource(destination.label)
                            draft.id == 0L -> stringResource(Res.string.clinic_new)
                            else -> stringResource(Res.string.clinic_edit)
                        },
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f).semantics { heading() }.then(if (editingClinic) Modifier.offset(x = (-8).dp) else Modifier),
                    )
                    if (unsaved && wide) UnsavedHint(Modifier.padding(end = 16.dp))
                    when {
                        editingClinic && draft != null -> LoadingButton(
                            stringResource(if (draft.id == 0L) Res.string.clinic_save else Res.string.action_save_changes), loading = savingClinic, onClick = { clinicSaveRequests++ },
                            enabled = draft.id == 0L || clinicDirty,
                        )
                        destination == Destination.PROFILE && profile != null -> LoadingButton(
                            stringResource(Res.string.profile_save), loading = profileSaving, onClick = { profileSaveRequests++ },
                            enabled = profileDirty,
                        )
                        scheduleTabOpen && scheduleForm.shown -> LoadingButton(
                            stringResource(Res.string.schedule_save), loading = scheduleForm.saving, onClick = { scheduleForm.saveRequests++ },
                            enabled = scheduleForm.canSave,
                        )
                        wide -> pageAction?.let { PageActionButton(it) }
                    }
                }
                if (unsaved && !wide) UnsavedHint()
            }
            val patient = current
            if (destination == Destination.SETTINGS) {
                SettingsScreen(session.email, settingsTab, onTabChange = { settingsTab = it })
            } else if (destination == Destination.PROFILE) {
                ProfileScreen(
                    session, clinic, profile, profileFailed,
                    onRetry = { profileReload++ },
                    onSaved = { profile = it },
                    onDirtyChange = { profileDirty = it },
                    onSavingChange = { profileSaving = it },
                    saveRequests = profileSaveRequests,
                    notify = { scope.launch { notify(it) } },
                    onDeleteAccount = { closingAccount = true },
                    onSessionExpired = ::sessionExpired,
                )
            } else if (destination == Destination.TEAM) {
                TeamScreen(session, clinic, snackbar, onEditClinic = { openClinicEditor(clinic) }, onOpenSchedule = ::openSchedule, onSessionExpired = ::sessionExpired)
            } else if (destination == Destination.MEDICATIONS) {
                MedicationsScreen(session, clinic, snackbar, medicationRequests, onSessionExpired = ::sessionExpired)
            } else if (destination == Destination.CLINICS) {
                val draft = clinicDraft
                if (draft != null) {
                    key(draft) {
                        ClinicEditor(
                            draft, savingClinic,
                            onSave = { saveClinic(draft, it) },
                            onDirtyChange = { clinicDirty = it },
                            saveRequests = clinicSaveRequests,
                            footer = {
                                // H7: the specialty catalog of a saved clinic, administrator only (it goes to the server at once).
                                if (draft.id != 0L && draft.isAdmin) ClinicSpecialties(session, draft, onSessionExpired = ::sessionExpired)
                                // R-33: only the administrator exports or ends a saved clinic.
                                if (draft.id != 0L && draft.isAdmin) ClinicDangerZone(
                                    session, draft, notify = { scope.launch { notify(it) } },
                                    onTerminated = { clinicDraft = null; onClinicTerminated(draft) },
                                    onSessionExpired = ::sessionExpired,
                                )
                            },
                        )
                    }
                } else {
                    ClinicsList(clinics, activeId = clinic.id, onUse = ::switchTo, onEdit = openClinicEditor, onDelete = { clinicToDelete = it })
                }
            } else if (patient == null && destination == Destination.DASHBOARD) {
                DashboardScreen(
                    session.token, clinic, session.email, snackbar, onSessionExpired = ::sessionExpired,
                    onOpenAppointment = { goTo(Destination.AGENDA) }, // the agenda opens on today, the day shown
                    profile = profile,
                    hasPatient = if (loading || loadFailed) null else patients.any { it.clinicId == clinic.id },
                    onOpenStep = { step ->
                        when (step) {
                            FirstStep.PROFILE -> goTo(Destination.PROFILE)
                            FirstStep.BRANCHES -> openClinicEditor(clinic)
                            FirstStep.TEAM -> goTo(Destination.TEAM)
                            FirstStep.SCHEDULE -> openSchedule(null)
                            FirstStep.PATIENT -> createPatient(null)
                        }
                    },
                    branchId = branchFilter,
                )
            } else if (patient == null && destination == Destination.AGENDA) {
                AgendaScreen(
                    session.token, clinic, session.email, patients, snackbar, bookRequests,
                    onSessionExpired = ::sessionExpired, onOpenConsultation = ::openConsultation,
                    branchId = branchFilter,
                    tab = agendaTab, onTabChange = { picked -> guarded { agendaTab = picked } },
                    scheduleOf = scheduleOf, scheduleState = scheduleForm,
                    onAddPatient = { name, onCreated -> newPatientName = name; onPatientCreated = onCreated },
                )
            } else if (patient == null && destination == Destination.PATIENTS) {
                when {
                    loading -> CenteredState { CircularProgressIndicator() }
                    loadFailed -> CenteredState {
                        RetryEmptyState(Res.string.patients_error_title, Res.string.patients_error_body, onRetry = { reload++ })
                    }
                    else -> PatientsTable(
                        patients, onPatientClick = ::openPatient,
                        canDelete = { it.clinicId == clinic.id }, onDelete = { patientToDelete = it },
                        pagination = patientsPage,
                    )
                }
            } else if (patient == null) {
                CenteredState { NoPatientSelected() }
            } else if (section == PatientSection.HISTORY) {
                ConsultationsScreen(
                    session.token, clinic, patient.document, profile?.specialty, snackbar,
                    onBack = { openSection = null }, onSessionExpired = ::sessionExpired,
                    canPrescribe = staff.prescribes,
                    myEmail = session.email,
                    missingRepresentative = patient.missingRepresentative(today()),
                    documentType = patient.documentType,
                    allergies = patient.allergies,
                    noKnownAllergies = patient.noKnownAllergies,
                    onAddRepresentative = if (editable) ({ editPatient(patient, NewPatientStep.REPRESENTATIVE) }) else null,
                    // R-42 (F3): until the profile loads, assume it's incomplete; the server checks anyway.
                    issuerGaps = profile?.issuerGaps() ?: IssuerGap.entries.toSet(),
                    onOpenProfile = { goTo(Destination.PROFILE) },
                    newRequested = newRequestedIn == PatientSection.HISTORY && canConsult,
                    onNewHandled = { newRequestedIn = null },
                    onOrderExams = { id -> examConsultation = id; requestNew(PatientSection.EXAMS) },
                )
            } else if (section == PatientSection.PRESCRIPTIONS) {
                PatientPrescriptionsScreen(session.token, clinic.id, patient.document, snackbar, onBack = { openSection = null }, onSessionExpired = ::sessionExpired)
            } else if (section == PatientSection.EXAMS) {
                ExamOrdersScreen(
                    session.token, clinic, patient.document, session.email, snackbar, onBack = { openSection = null }, onSessionExpired = ::sessionExpired,
                    newRequested = newRequestedIn == PatientSection.EXAMS, newOn = examConsultation,
                    onNewHandled = { newRequestedIn = null; examConsultation = null },
                )
            } else if (section == PatientSection.PERSONAL) {
                PatientPersonalScreen(patient, nameShown = nameShownFor == patient.document, onBack = { openSection = null })
            } else if (section == PatientSection.ALLERGIES && !recordLoaded) {
                CenteredState { CircularProgressIndicator() } // R-43: the row has no allergies to show yet
            } else if (section == PatientSection.ALLERGIES) {
                PatientBaselineScreen(
                    patient, onBack = { openSection = null }, onShowHistory = { showVersions(patient) },
                    onRecord = if (editable) ({ editPatient(patient, NewPatientStep.HEALTH) }) else null,
                )
                versionsShown?.let { PatientVersionsDialog(it, patient, nameShownFor == patient.document, onDismiss = { versionsShown = null }) }
            } else if (section == PatientSection.APPOINTMENTS) {
                PatientAppointments(
                    session.token, clinic, patient, session.email, snackbar,
                    onBack = { openSection = null }, onOpenConsultation = ::openConsultation, onSessionExpired = ::sessionExpired,
                    newRequested = newRequestedIn == PatientSection.APPOINTMENTS, onNewHandled = { newRequestedIn = null },
                )
            } else {
                PatientOverview(
                    patient,
                    onSectionClick = { openSection = it },
                    showClinical = staff.seesClinical,
                    nameShown = nameShownFor == patient.document,
                    onShowName = { revealName(patient) },
                )
                versionsShown?.let { PatientVersionsDialog(it, patient, nameShownFor == patient.document, onDismiss = { versionsShown = null }) }
            }
        }

        Row(Modifier.fillMaxSize().searchModalBackground(searchOpen)) { // H14: hidden from screen readers under the palette
        if (rail) AppNavigationRail(destination, destinationsFor(clinic), ::goTo)
        Scaffold(
            // The rail already keeps clear of the start cutout; the header and content take the rest (A5).
            modifier = Modifier.weight(1f).then(if (rail) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start)) else Modifier),
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + if (rail) WindowInsetsSides.End else WindowInsetsSides.Horizontal),
            bottomBar = { if (!rail) AppNavigationBar(destination, destinationsFor(clinic), ::goTo) },
            topBar = {
                Column {
                    ClinicTopBar(
                        wide, contentMax, searchOpen, session, profile ?: Profile(email = session.email), clinic, clinics,
                        branch = activeBranch,
                        branchLabel = activeBranch?.name ?: if (clinic.isAdmin && clinic.branches.size > 1) stringResource(Res.string.branch_all) else null,
                        // Only the administrator works across branches; with one branch there is nothing to pick.
                        onBranchSelected = if (clinic.isAdmin && clinic.branches.size > 1) ::switchBranch else null,
                        onClinicSelected = ::switchTo,
                        onNewClinic = { openClinicEditor(Clinic(name = "", uid = newUid())) },
                        onManageClinics = { goTo(Destination.CLINICS) },
                        onSearchClick = { searchOpen = true },
                        onShowShortcuts = { shortcutsOpen = true },
                        // H4: unsaved edits in the clinic editor or the profile ask before signing out drops them.
                        onLogout = { guarded(onLogout) },
                        onOpenProfile = { goTo(Destination.PROFILE) },
                        onOpenServerSettings = { goTo(Destination.SETTINGS); settingsTab = SETTINGS_TAB_SERVER },
                    )
                    IncidentNotice(session.token, clinic) // R-25: under the header, on every page
                }
            },
            // Narrow screens: thumb-reachable FAB. Wide screens: the action sits at the end of the title row (or band).
            floatingActionButton = {
                if (!wide) pageAction?.let { action ->
                    val icon = action.icon
                    PageActionTooltip {
                        if (icon == null) ExtendedFloatingActionButton(onClick = action.onClick) { Text(stringResource(action.label)) }
                        else ExtendedFloatingActionButton(
                            onClick = action.onClick,
                            icon = { Icon(painterResource(icon), contentDescription = null) },
                            text = { Text(stringResource(action.label)) },
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            // A5: the keyboard pushes the page up (beyond the bottom bar it covers) so the focused field stays in sight.
            ContentColumn(Modifier.padding(padding).consumeWindowInsets(padding).imePadding(), contentMax) {
                Spacer(Modifier.height(if (wide) 40.dp else 24.dp))
                // A3: from Large, an open patient in Pacientes sits beside the list instead of replacing it.
                if (listDetail) Row(Modifier.fillMaxSize()) {
                    PatientsListPane(patientsPage, selectedPatient, onPatientClick = ::openPatient, Modifier.width(ListPaneWidth))
                    VerticalDivider(Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.weight(1f).fillMaxHeight()) { page() }
                } else page()
            }
        }
        }
        // Drawn over the whole window, header included, so the backdrop dims everything.
        SearchPalette(
            visible = searchOpen,
            patients = patients,
            onDismiss = { searchOpen = false },
            onPatientSelected = { searchOpen = false; openPatient(it) },
            onAddPatient = { createPatient(it) },
        )
        if (shortcutsOpen) ShortcutsDialog(onDismiss = { shortcutsOpen = false })
        clinicToDelete?.let { target ->
            ConfirmDialog(
                title = stringResource(Res.string.clinic_delete_title, target.name),
                body = stringResource(Res.string.clinic_delete_body),
                confirmLabel = stringResource(Res.string.action_delete),
                onDismiss = { clinicToDelete = null },
                onConfirm = { clinicToDelete = null; onDeleteClinic(target) {} },
            )
        }
        patientToDelete?.let { target ->
            ConfirmDialog(
                title = stringResource(Res.string.patient_delete_title, target.displayLabel),
                body = stringResource(Res.string.patient_delete_body),
                confirmLabel = stringResource(Res.string.action_delete),
                onDismiss = { patientToDelete = null },
                onConfirm = { patientToDelete = null; deletePatient(target) },
            )
        }
        patientToErase?.let { target ->
            ConfirmDialog(
                title = stringResource(Res.string.patient_erase_contact_title, target.displayLabel),
                body = stringResource(Res.string.patient_erase_contact_body),
                confirmLabel = stringResource(Res.string.patient_erase_contact_confirm),
                onDismiss = { patientToErase = null },
                onConfirm = { patientToErase = null; eraseContact(target) },
            )
        }
        if (closingAccount) {
            CloseAccountDialog(session, onDismiss = { closingAccount = false }, onClosed = onAccountClosed, onSessionExpired = ::sessionExpired)
        }
        pendingLeave?.let { leave ->
            DiscardDialog(
                stringResource(Res.string.discard_clinic_title),
                onKeepEditing = { pendingLeave = null },
                onDiscard = { pendingLeave = null; clinicDirty = false; profileDirty = false; scheduleForm.dirty = false; leave() },
                body = stringResource(
                    when (destination) {
                        Destination.PROFILE -> Res.string.discard_profile_body
                        Destination.AGENDA -> Res.string.schedule_discard_body
                        else -> Res.string.discard_clinic_body
                    },
                ),
            )
        }
        editingPatient?.let { target ->
            NewPatientDialog(
                editing = target,
                initialStep = editingStep,
                showClinical = clinic.myStaffType.seesClinical,
                initialName = "",
                existingDocuments = emptySet(),
                saving = saving,
                error = patientError,
                onDismiss = { editingPatient = null; patientError = null },
                onSave = { patient ->
                    saving = true
                    patientError = null
                    scope.launch {
                        val result = api.update(session.token, clinic.id, patient, target.document)
                        saving = false
                        // On failure the dialog stays open with everything typed, so the user can just retry.
                        when (result) {
                            is ApiResult.Ok -> {
                                patients = patients.map { if (it.clinicId == target.clinicId && it.document == target.document) result.value else it }
                                if (selectedPatient?.document == target.document) selectedPatient = result.value
                                editingPatient = null
                                notify(getString(Res.string.patient_updated, result.value.displayLabel))
                            }
                            ApiResult.SessionExpired -> { editingPatient = null; sessionExpired() }
                            // A16 (R-03): another patient has, or once had, the corrected document.
                            ApiResult.Conflict -> patientError = getString(Res.string.new_patient_document_taken)
                            ApiResult.Rejected -> patientError = getString(Res.string.save_rejected)
                            else -> patientError = getString(Res.string.save_failed_offline)
                        }
                    }
                },
            )
        }
        newPatientName?.let { prefill ->
            // Heads and workers register in their own branch (the server enforces it too); the administrator picks.
            val branches = if (clinic.isAdmin) clinic.branches else clinic.branches.filter { it.id == clinic.myBranchId }
            NewPatientDialog(
                branches = branches,
                showClinical = clinic.myStaffType.seesClinical,
                // The header's branch; with «Todas», the one used last in this clinic, or the only one.
                initialBranchId = (activeBranch?.id ?: lastBranchId)?.takeIf { id -> branches.any { it.id == id } }
                    ?: branches.singleOrNull()?.id,
                initialName = prefill,
                existingDocuments = patients.mapTo(HashSet()) { it.document },
                saving = saving,
                error = patientError,
                onDismiss = { newPatientName = null; onPatientCreated = null; patientError = null },
                onSave = save@{ patient ->
                    val token = session.token
                    saving = true
                    patientError = null
                    scope.launch {
                        val result = api.create(token, clinic.id, patient)
                        saving = false
                        // On failure the dialog stays open with everything typed, so the user can just retry.
                        when (result) {
                            is ApiResult.Ok -> {
                                patients = listOf(result.value) + patients // newest first, so it is on page 1
                                lastBranchId = result.value.branchId
                                newPatientName = null
                                val back = onPatientCreated
                                onPatientCreated = null
                                if (back != null) back(result.value) else openPatient(result.value)
                                notify(getString(Res.string.new_patient_saved, result.value.displayLabel))
                            }
                            ApiResult.Conflict -> patientError = getString(Res.string.new_patient_document_taken)
                            // ponytail: the typed form is lost here; keep it across re-login if expiries become common.
                            ApiResult.SessionExpired -> { newPatientName = null; onPatientCreated = null; sessionExpired() }
                            ApiResult.Rejected -> patientError = getString(Res.string.save_rejected)
                            ApiResult.Failed -> patientError = getString(Res.string.save_failed_offline)
                        }
                    }
                },
            )
        }
    }
    }
}

/** What a key pressed in the shell does: [deskShortcut]. */
internal sealed interface DeskShortcut {
    data object Search : DeskShortcut
    data object Shortcuts : DeskShortcut
    data object NewPatient : DeskShortcut
    /** A7: the page's main action, whatever it is (the filled title-row button or the FAB). */
    data object PageAction : DeskShortcut
    /** The [index]th clinic of the switcher (0-based). */
    data class SwitchClinic(val index: Int) : DeskShortcut
    /** A7: the [index]th navigation destination, in rail order (0-based). */
    data class GoTo(val index: Int) : DeskShortcut
}

/** The digit keys 1–9, for clinics (all nine) and destinations (the first seven). */
private val DigitKeys = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/**
 * H1/A7: what a key pressed in the shell does, or null to let it through.
 *
 * The app's own modifier ([web]: Alt, browsers keep Ctrl+N and Ctrl+1–9; elsewhere Ctrl/⌘) with N is a new patient,
 * with Shift+N the page's main action, with 1–9 a clinic. F1 and Ctrl/⌘+K ([command]) work anywhere. Alt+1–6 opens a
 * destination, on the desktop only (on the web Alt+digits are the clinics); where Alt types a character ([altTypes],
 * Apple's ⌥) it does so only while no field has focus. Ctrl+Alt is AltGr on Windows, which types («@», «#»): never a
 * shortcut. "?" (the shortcut list) and "/" (search) are printable, so they act only while nothing inside the shell
 * has focus ([childFocused] false): in a field they are typed. Compose doesn't say what the focused child is, so a
 * focused button also lets them through; Ctrl/⌘+K still searches from there.
 *
 * @param char the key's character ([KeyEvent.utf16CodePoint]), so "?" and "/" follow the keyboard's layout.
 */
/**
 * P1: who to show when [picked] is opened while this patient is open. The same record (clinic and document) keeps
 * what is shown, the loaded record with its allergies (R-43), instead of the list row or search hit, which lack them.
 */
internal fun PatientSummary?.reselect(picked: PatientSummary): PatientSummary =
    if (this != null && clinicId == picked.clinicId && document == picked.document) this else picked

internal fun deskShortcut(
    key: Key,
    char: Int,
    command: Boolean,
    childFocused: Boolean,
    alt: Boolean = false,
    shift: Boolean = false,
    web: Boolean = false,
    altTypes: Boolean = false,
): DeskShortcut? {
    val app = if (web) alt && !command else command && !alt
    val digit = DigitKeys.indexOf(key)
    return when {
        key == Key.F1 -> DeskShortcut.Shortcuts
        command && alt -> null // AltGr
        command && key == Key.K -> DeskShortcut.Search
        app && key == Key.N -> if (shift) DeskShortcut.PageAction else DeskShortcut.NewPatient
        app && digit >= 0 -> DeskShortcut.SwitchClinic(digit)
        !web && alt && digit in 0..6 && !(childFocused && altTypes) -> DeskShortcut.GoTo(digit)
        command || alt || childFocused -> null
        char == '?'.code -> DeskShortcut.Shortcuts
        char == '/'.code -> DeskShortcut.Search
        else -> null
    }
}

/** Fills the body and centers [content] a bit above the middle, clear of the FAB. */
@Composable
private fun CenteredState(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.Center) { content() }
}

/** Centered column shared by the top bar and the content, so both sit on one axis. */
@Composable
private fun ContentColumn(modifier: Modifier = Modifier, maxWidth: Dp = ContentMaxWidth, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = maxWidth).fillMaxWidth().padding(horizontal = 24.dp), content = content)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.ClinicTopBar(
    wide: Boolean,
    contentMax: Dp,
    searchOpen: Boolean,
    session: AuthResponse,
    profile: Profile,
    clinic: Clinic,
    clinics: List<Clinic>,
    branch: Branch?,
    branchLabel: String?,
    onBranchSelected: ((Branch?) -> Unit)?,
    onClinicSelected: (Clinic) -> Unit,
    onNewClinic: () -> Unit,
    onManageClinics: () -> Unit,
    onSearchClick: () -> Unit,
    onShowShortcuts: () -> Unit,
    onLogout: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenServerSettings: () -> Unit,
) {
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        ContentColumn(maxWidth = contentMax) {
            BoxWithConstraints {
            // P5: below 840dp of header the pill keeps only its icon (the word in its tooltip and for screen readers),
            // so the clinic name isn't the one to give way.
            val pillWord = wide && maxWidth >= 840.dp
            // P6: grows with large text instead of clipping it.
            Row(Modifier.heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                // The active clinic replaces the product brand: it is where the user works, and the control to change it.
                // Its own 8dp padding is pulled into the gutter so the logo stays on the content axis.
                // The name and the search share the row, the name with the larger share (P5); past it the name gives
                // way and never pushes the search out.
                ClinicSwitcher(
                    clinic, clinics, onClinicSelected, onNewClinic, onManageClinics,
                    Modifier.weight(2f, fill = false).offset(x = (-8).dp),
                    branch = branch, branchLabel = branchLabel, onSelectBranch = onBranchSelected,
                    logoMaxWidth = if (wide) 112.dp else 96.dp,
                    compact = !wide,
                )
                if (wide) {
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.weight(1f).widthIn(min = 220.dp), contentAlignment = Alignment.CenterEnd) {
                        SearchTrigger(searchOpen, onSearchClick, Modifier.widthIn(max = 420.dp).fillMaxWidth())
                    }
                    Spacer(Modifier.width(16.dp))
                } else {
                    Spacer(Modifier.weight(0.01f))
                    SearchIconTrigger(searchOpen, onSearchClick)
                }
                // H6: one control for the connection and the sync (outdated app, no server, sync state).
                SyncStatusPill(pillWord, onOpenServerSettings)
                Spacer(Modifier.width(4.dp))
                AccountAction(profile, clinic.role, onOpenProfile, onShowShortcuts, onLogout)
            }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun AccountAction(profile: Profile, role: Role, onOpenProfile: () -> Unit, onShowShortcuts: () -> Unit, onLogout: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.account_menu_of, profile.displayName)
    Box {
        WithTooltip(stringResource(Res.string.account_menu)) {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.focusRing().semantics { contentDescription = label }) {
            ProfileAvatar(profile, 32.dp)
        }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            // Who is signed in: photo, name and e-mail, like the account menus people know (Google, Slack).
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(profile, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    if (profile.name.isNotBlank()) Text(profile.name, style = MaterialTheme.typography.titleSmall)
                    Text(profile.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    RoleTag(role) // the role in the active clinic, as in Mi perfil
                }
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.profile_title)) },
                onClick = { menuOpen = false; onOpenProfile() },
            )
            if (getPlatform().commandKey != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(Res.string.shortcuts_title)) },
                    trailingIcon = { KeyHint("?") },
                    onClick = { menuOpen = false; onShowShortcuts() },
                )
            }
            // Closing the account lives in "Mi perfil" → Cuenta: rare, and kept away from Cerrar sesión.
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.auth_logout)) },
                onClick = { menuOpen = false; onLogout() },
            )
        }
    }
}

/** A page's main action: the one filled button (Fixed Primary Action Rule). [icon] null for verbs that aren't «add». */
private class PageAction(val label: StringResource, val icon: DrawableResource? = Res.drawable.ic_add, val onClick: () -> Unit)

/** [action] as the filled button at the end of a title row (≥600dp); below that it is the extended FAB. */
@Composable
private fun PageActionButton(action: PageAction, modifier: Modifier = Modifier) {
    val icon = action.icon
    Box(modifier) {
        PageActionTooltip {
            Button(onClick = action.onClick, contentPadding = if (icon != null) ButtonDefaults.ButtonWithIconContentPadding else ButtonDefaults.ContentPadding) {
                if (icon != null) {
                    Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                }
                Text(stringResource(action.label))
            }
        }
    }
}

/** A7: the page action's shortcut (Ctrl/⌘+Shift+N) as its tooltip; nothing without a keyboard. */
@Composable
private fun PageActionTooltip(content: @Composable () -> Unit) {
    val hint = pageActionHint()
    if (hint == null) content() else WithTooltip(hint, content)
}

/** «Cambios sin guardar», next to a form page's save. */
@Composable
private fun UnsavedHint(modifier: Modifier = Modifier) {
    Text(
        stringResource(Res.string.clinic_unsaved),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}
