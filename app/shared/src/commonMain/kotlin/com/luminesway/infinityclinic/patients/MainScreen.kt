package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.newUid
import com.luminesway.infinityclinic.settings.SettingsScreen
import com.luminesway.infinityclinic.isAppShortcut
import com.luminesway.infinityclinic.ui.focusRing
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.AppDrawerSheet
import com.luminesway.infinityclinic.AppNavigationRail
import com.luminesway.infinityclinic.getPlatform
import com.luminesway.infinityclinic.serverUp
import com.luminesway.infinityclinic.clientOutdated
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.KeyHint
import com.luminesway.infinityclinic.ui.ShortcutsDialog
import com.luminesway.infinityclinic.ui.WithTooltip
import com.luminesway.infinityclinic.Destination
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.confidentialFileName
import com.luminesway.infinityclinic.agenda.AgendaScreen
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
import com.luminesway.infinityclinic.consultations.ConsultationsScreen
import com.luminesway.infinityclinic.consultations.ExamOrdersScreen
import com.luminesway.infinityclinic.consultations.PatientPrescriptionsScreen
import com.luminesway.infinityclinic.consultations.IssuerGap
import com.luminesway.infinityclinic.consultations.issuerGaps
import com.luminesway.infinityclinic.consultations.prescribes
import com.luminesway.infinityclinic.destinationsFor
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.clinics.ClinicApi
import com.luminesway.infinityclinic.clinics.ClinicDangerZone
import com.luminesway.infinityclinic.clinics.ClinicEditor
import com.luminesway.infinityclinic.clinics.ClinicSwitcher
import com.luminesway.infinityclinic.clinics.ClinicsList
import com.luminesway.infinityclinic.clinics.IncidentNotice
import com.luminesway.infinityclinic.dashboard.DashboardScreen
import com.luminesway.infinityclinic.clinics.Role
import com.luminesway.infinityclinic.clinics.RoleTag
import androidx.compose.ui.text.style.TextOverflow
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.sync.LocalSync
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ContentMaxWidth = 960.dp
private val WideLayout = 600.dp
private val RailLayout = 1200.dp
private val ClinicKeys =listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

/**
 * App shell for the active [clinic]: header (its logo and name), search and side menu shared by every destination;
 * only the body changes. Patients come from the server, scoped to the clinic.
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
    // ponytail: remembered only while the app is open; persist in settings if users ask for a fixed branch per device.
    var lastBranchId by remember(clinic.id) { mutableStateOf<Long?>(null) }
    var patients by remember { mutableStateOf(emptyList<PatientSummary>()) }
    var loading by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var shortcutsOpen by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // null = closed; otherwise the modal is open, prefilled with this name (from search) or empty.
    var newPatientName by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var destination by remember { mutableStateOf(Destination.DASHBOARD) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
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
    val rootFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val createPatient: (String?) -> Unit = { name ->
        searchOpen = false
        newPatientName = name.orEmpty()
    }
    val editingClinic = destination == Destination.CLINICS && clinicDraft != null
    // Every way out of the clinic editor goes through here: with unsaved edits it asks first.
    fun guarded(leave: () -> Unit) {
        // Reads the state now, not the composition's copy: these run later, from callbacks.
        val unsaved = (destination == Destination.CLINICS && clinicDraft != null && clinicDirty) ||
            (destination == Destination.PROFILE && profileDirty)
        if (unsaved) pendingLeave = leave else leave()
    }
    val openClinicEditor: (Clinic) -> Unit = { draft ->
        guarded {
            destination = Destination.CLINICS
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
    val primaryAction: () -> Unit = when (destination) {
        Destination.CLINICS -> ({ openClinicEditor(Clinic(name = "", uid = newUid())) })
        Destination.AGENDA -> ({ bookRequests++ })
        else -> ({ createPatient(null) })
    }
    val primaryLabel = when (destination) {
        Destination.CLINICS -> Res.string.clinic_new
        Destination.AGENDA -> Res.string.agenda_new
        else -> Res.string.patients_create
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
            is ApiResult.Ok -> savePdf(result.value, confidentialFileName("historia"))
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
        destination = picked
        selectedPatient = null
        clinicDraft = null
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
    // Pages without the "new patient / new clinic" action.
    // F10: the dashboard has no primary action; creating a patient lives in Pacientes and search.
    val hasPrimaryAction = destination !in setOf(Destination.DASHBOARD, Destination.SETTINGS, Destination.TEAM, Destination.PROFILE) && !editingClinic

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
                ApiResult.Rejected -> notify(getString(Res.string.clinic_rejected))
                else -> notify(getString(Res.string.clinic_save_failed))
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

    // Desk shortcuts: "/" or Ctrl/⌘+K search, Ctrl/⌘+N new patient, Ctrl/⌘+1–9 clinic, "?" or F1 this list.
    // The palette and the dialogs handle their own keys.
    // Also when the clinic editor opens or closes: the button that opened it is gone and would take focus with it.
    LaunchedEffect(searchOpen, newPatientName, editingPatient, clinicDraft) { if (!searchOpen && newPatientName == null && editingPatient == null) rootFocus.requestFocus() }
    val shortcuts = Modifier.focusRequester(rootFocus).focusable().onPreviewKeyEvent { event ->
        if (searchOpen || newPatientName != null || editingPatient != null || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val command = event.isCtrlPressed || event.isMetaPressed
        when {
            drawer.isOpen && event.key == Key.Escape -> { scope.launch { drawer.close() }; true }
            editingClinic && event.key == Key.Escape -> { guarded { clinicDraft = null }; true }
            editingClinic && isAppShortcut(event) && event.key == Key.S -> { clinicSaveRequests++; true }
            destination == Destination.PROFILE && isAppShortcut(event) && event.key == Key.S -> { profileSaveRequests++; true }
            event.key == Key.F1 || event.utf16CodePoint == '?'.code -> { shortcutsOpen = true; true }
            isAppShortcut(event) && event.key in ClinicKeys -> { clinics.getOrNull(ClinicKeys.indexOf(event.key))?.let(::switchTo); true }
            command && event.key == Key.K || event.key == Key.Slash -> { searchOpen = true; true }
            isAppShortcut(event) && event.key == Key.N -> { createPatient(null); true }
            else -> false
        }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            AppDrawerSheet(current = destination, clinic = clinic) { picked ->
                scope.launch { drawer.close() }
                goTo(picked)
            }
        },
        modifier = shortcuts,
    ) {
    SharedTransitionLayout(Modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= WideLayout
        val rail = maxWidth >= RailLayout
        Row(Modifier.fillMaxSize()) {
        if (rail) AppNavigationRail(destination, destinationsFor(clinic), ::goTo)
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                Column {
                    ClinicTopBar(
                        wide, showMenu = !rail, searchOpen, session, profile ?: Profile(email = session.email), clinic, clinics,
                        onClinicSelected = ::switchTo,
                        onNewClinic = { openClinicEditor(Clinic(name = "", uid = newUid())) },
                        onManageClinics = { goTo(Destination.CLINICS) },
                        onMenuClick = { scope.launch { drawer.open() } },
                        onSearchClick = { searchOpen = true },
                        onShowShortcuts = { shortcutsOpen = true },
                        onLogout,
                        onOpenProfile = { goTo(Destination.PROFILE) },
                    )
                    IncidentNotice(session.token, clinic) // R-25: under the header, on every page
                }
            },
            // Narrow screens: thumb-reachable FAB. Wide screens: the action sits next to the page title.
            floatingActionButton = {
                if (!wide && hasPrimaryAction) {
                    ExtendedFloatingActionButton(
                        onClick = primaryAction,
                        icon = { Icon(painterResource(Res.drawable.ic_add), contentDescription = null) },
                        text = { Text(stringResource(primaryLabel)) },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            ContentColumn(Modifier.padding(padding)) {
                Spacer(Modifier.height(if (wide) 40.dp else 24.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val draft = clinicDraft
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
                        modifier = Modifier.weight(1f).then(if (editingClinic) Modifier.offset(x = (-8).dp) else Modifier),
                    )
                    if (wide && hasPrimaryAction) {
                        Button(onClick = primaryAction, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                            Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(ButtonDefaults.IconSize))
                            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                            Text(stringResource(primaryLabel))
                        }
                    }
                }
                val patient = selectedPatient
                if (destination == Destination.SETTINGS) {
                    SettingsScreen(session.email)
                } else if (destination == Destination.PROFILE) {
                    ProfileScreen(
                        session, clinic, profile, profileFailed,
                        onRetry = { profileReload++ },
                        onSaved = { profile = it },
                        onDirtyChange = { profileDirty = it },
                        saveRequests = profileSaveRequests,
                        notify = { scope.launch { notify(it) } },
                        onDeleteAccount = { closingAccount = true },
                        onSessionExpired = ::sessionExpired,
                    )
                } else if (destination == Destination.TEAM) {
                    TeamScreen(session, clinic, snackbar, onEditClinic = { openClinicEditor(clinic) }, onSessionExpired = ::sessionExpired)
                } else if (destination == Destination.CLINICS) {
                    val draft = clinicDraft
                    if (draft != null) {
                        key(draft) {
                            ClinicEditor(
                                draft, savingClinic,
                                onCancel = { guarded { clinicDraft = null } },
                                onSave = { saveClinic(draft, it) },
                                onDirtyChange = { clinicDirty = it },
                                saveRequests = clinicSaveRequests,
                                footer = {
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
                    )
                } else if (patient == null && destination == Destination.AGENDA) {
                    AgendaScreen(
                        session.token, clinic, session.email, patients, snackbar, bookRequests,
                        onSessionExpired = ::sessionExpired, onOpenConsultation = ::openConsultation,
                    )
                } else if (patient == null && destination == Destination.PATIENTS) {
                    when {
                        loading -> CenteredState { CircularProgressIndicator() }
                        loadFailed -> CenteredState {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                EmptyState(Res.drawable.ic_cloud_off, Res.string.patients_error_title, Res.string.patients_error_body)
                                Spacer(Modifier.height(20.dp))
                                Button(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
                            }
                        }
                        else -> PatientsTable(
                            patients, onPatientClick = { selectedPatient = it },
                            canDelete = { it.clinicId == clinic.id }, onDelete = { patientToDelete = it },
                        )
                    }
                } else if (patient == null) {
                    CenteredState { NoPatientSelected() }
                } else if (openSection == PatientSection.HISTORY && clinic.myStaffType.seesClinical) {
                    ConsultationsScreen(
                        session.token, clinic, patient.document, profile?.specialty, snackbar,
                        onBack = { openSection = null }, onSessionExpired = ::sessionExpired,
                        canPrescribe = clinic.myStaffType.prescribes,
                        myEmail = session.email,
                        missingRepresentative = patient.missingRepresentative(today()),
                        documentType = patient.documentType,
                        // R-42 (F3): until the profile loads, assume it's incomplete; the server checks anyway.
                        issuerGaps = profile?.issuerGaps() ?: IssuerGap.entries.toSet(),
                        onOpenProfile = { goTo(Destination.PROFILE) },
                    )
                } else if (openSection == PatientSection.PRESCRIPTIONS && clinic.myStaffType.seesClinical) {
                    PatientPrescriptionsScreen(session.token, clinic.id, patient.document, snackbar, onBack = { openSection = null }, onSessionExpired = ::sessionExpired)
                } else if (openSection == PatientSection.EXAMS && clinic.myStaffType.seesClinical) {
                    ExamOrdersScreen(session.token, clinic, patient.document, session.email, snackbar, onBack = { openSection = null }, onSessionExpired = ::sessionExpired)
                } else if (openSection == PatientSection.PERSONAL) {
                    PatientPersonalScreen(
                        patient, nameShown = nameShownFor == patient.document, onBack = { openSection = null },
                        onEdit = if (recordLoaded && patient.clinicId == clinic.id) ({ editPatient(patient) }) else null,
                    )
                } else if (openSection == PatientSection.ALLERGIES && clinic.myStaffType.seesClinical) {
                    PatientBaselineScreen(
                        patient, onBack = { openSection = null }, onShowHistory = { showVersions(patient) },
                        onEdit = if (recordLoaded && patient.clinicId == clinic.id) ({ editPatient(patient, NewPatientStep.HEALTH) }) else null,
                    )
                    versionsShown?.let { PatientVersionsDialog(it, patient, nameShownFor == patient.document, onDismiss = { versionsShown = null }) }
                } else if (openSection == PatientSection.APPOINTMENTS) {
                    PatientAppointments(
                        session.token, clinic, patient, session.email, snackbar,
                        onBack = { openSection = null }, onOpenConsultation = ::openConsultation, onSessionExpired = ::sessionExpired,
                    )
                } else {
                    PatientOverview(
                        patient,
                        onSectionClick = { section ->
                            // R-21: a clinical section without seesClinical falls back to this overview.
                            openSection = section
                        },
                        onClose = { selectedPatient = null },
                        onDelete = if (patient.clinicId == clinic.id) ({ patientToDelete = patient }) else null,
                        onExport = if (clinic.myStaffType.seesClinical) ({ exportPatient(patient) }) else null,
                        showClinical = clinic.myStaffType.seesClinical,
                        // R-21: the history is clinical data; the server refuses it to the rest too.
                        onDownloadPdf = if (clinic.myStaffType.seesClinical) ({ downloadPdf(patient) }) else null,
                        nameShown = nameShownFor == patient.document,
                        onShowName = { revealName(patient) },
                        onToggleCatastrophic = if (recordLoaded && clinic.myStaffType.seesClinical) ({ toggleCatastrophic(patient) }) else null,
                        onEraseContact = if (clinic.isAdmin && patient.clinicId == clinic.id) ({ patientToErase = patient }) else null,
                        onShowVersions = { showVersions(patient) },
                        // The server edits only this clinic's own patients, not a sharing clinic's.
                        onEdit = if (recordLoaded && patient.clinicId == clinic.id) ({ editPatient(patient) }) else null,
                    )
                    versionsShown?.let { PatientVersionsDialog(it, patient, nameShownFor == patient.document, onDismiss = { versionsShown = null }) }
                }
            }
        }
        }
        // Drawn over the whole window, header included, so the backdrop dims everything.
        SearchPalette(
            visible = searchOpen,
            patients = patients,
            onDismiss = { searchOpen = false },
            onPatientSelected = { selectedPatient = it; searchOpen = false },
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
            ConfirmDialog(
                title = stringResource(Res.string.discard_clinic_title),
                body = stringResource(if (destination == Destination.PROFILE) Res.string.discard_profile_body else Res.string.discard_clinic_body),
                confirmLabel = stringResource(Res.string.action_discard),
                dismissLabel = stringResource(Res.string.action_keep_editing),
                onDismiss = { pendingLeave = null },
                onConfirm = { pendingLeave = null; clinicDirty = false; profileDirty = false; leave() },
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
                onDismiss = { editingPatient = null },
                onSave = { patient ->
                    saving = true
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
                            ApiResult.Conflict -> notify(getString(Res.string.new_patient_document_taken))
                            else -> notify(getString(Res.string.new_patient_save_failed))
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
                // The branch used last in this clinic, or the only one: usually the desk the user sits at.
                initialBranchId = lastBranchId?.takeIf { id -> branches.any { it.id == id } }
                    ?: branches.singleOrNull()?.id,
                initialName = prefill,
                existingDocuments = patients.mapTo(HashSet()) { it.document },
                saving = saving,
                onDismiss = { newPatientName = null },
                onSave = save@{ patient ->
                    val token = session.token
                    saving = true
                    scope.launch {
                        val result = api.create(token, clinic.id, patient)
                        saving = false
                        // On failure the dialog stays open with everything typed, so the user can just retry.
                        when (result) {
                            is ApiResult.Ok -> {
                                patients = listOf(result.value) + patients // newest first, so it is on page 1
                                lastBranchId = result.value.branchId
                                newPatientName = null
                                selectedPatient = result.value
                                notify(getString(Res.string.new_patient_saved, result.value.displayLabel))
                            }
                            ApiResult.Conflict -> notify(getString(Res.string.new_patient_document_taken))
                            // ponytail: the typed form is lost here; keep it across re-login if expiries become common.
                            ApiResult.SessionExpired -> { newPatientName = null; sessionExpired() }
                            ApiResult.Failed, ApiResult.Rejected -> notify(getString(Res.string.new_patient_save_failed))
                        }
                    }
                },
            )
        }
    }
    }
    }
}

/** Fills the body and centers [content] a bit above the middle, clear of the FAB. */
@Composable
private fun CenteredState(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.Center) { content() }
}

/** Centered column shared by the top bar and the content, so both sit on one axis. */
@Composable
private fun ContentColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth().padding(horizontal = 24.dp), content = content)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.ClinicTopBar(
    wide: Boolean,
    showMenu: Boolean,
    searchOpen: Boolean,
    session: AuthResponse,
    profile: Profile,
    clinic: Clinic,
    clinics: List<Clinic>,
    onClinicSelected: (Clinic) -> Unit,
    onNewClinic: () -> Unit,
    onManageClinics: () -> Unit,
    onMenuClick: () -> Unit,
    onSearchClick: () -> Unit,
    onShowShortcuts: () -> Unit,
    onLogout: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        ContentColumn {
            Row(Modifier.height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                // Pulled into the gutter so the brand text stays on the content axis. Wide screens have the rail instead.
                if (showMenu) {
                    val menuLabel = stringResource(Res.string.nav_open_menu)
                    WithTooltip(menuLabel) {
                        IconButton(onClick = onMenuClick, modifier = Modifier.offset(x = (-12).dp).focusRing()) {
                            Icon(painterResource(Res.drawable.ic_menu), menuLabel)
                        }
                    }
                }
                // The active clinic replaces the product brand: it is where the user works, and the control to change it.
                // Its own 8dp padding is pulled into the gutter so the logo stays on the content axis.
                // The name and the search share the row; the name gives way first and never pushes the search out.
                ClinicSwitcher(
                    clinic, clinics, onClinicSelected, onNewClinic, onManageClinics,
                    Modifier.weight(1f, fill = false).offset(x = if (showMenu) (-16).dp else (-8).dp),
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
                // A06: an outdated app is not offline: the server is there, but refuses it until updated.
                if (clientOutdated) {
                    OfflineBadge(Res.string.client_outdated_badge, Res.string.client_outdated, showLabel = wide)
                    Spacer(Modifier.width(8.dp))
                } else if (serverUp == false) {
                    OfflineBadge(Res.string.server_offline_badge, Res.string.server_disconnected, showLabel = wide)
                    Spacer(Modifier.width(8.dp))
                } else if (LocalSync.current?.offline == true) {
                    OfflineBadge(Res.string.sync_offline_badge, Res.string.sync_offline_hint, showLabel = wide)
                    Spacer(Modifier.width(8.dp))
                }
                AccountAction(profile, clinic.role, onOpenProfile, onShowShortcuts, onLogout)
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

/**
 * Shown while a server can't be reached, to keep the state in sight: the app's own server (the snackbar has the
 * retry) or, on desktop, the central sync server while the app keeps working locally (R-26).
 */
@Composable
private fun OfflineBadge(label: StringResource, tooltip: StringResource, showLabel: Boolean) {
    val text = stringResource(label)
    WithTooltip(stringResource(tooltip)) {
        Row(
            Modifier.background(MaterialTheme.colorScheme.errorContainer, CircleShape)
                .semantics(mergeDescendants = true) { contentDescription = text }
                .padding(horizontal = if (showLabel) 12.dp else 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(Res.drawable.ic_cloud_off), contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(18.dp),
            )
            if (showLabel) {
                Spacer(Modifier.width(6.dp))
                Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
