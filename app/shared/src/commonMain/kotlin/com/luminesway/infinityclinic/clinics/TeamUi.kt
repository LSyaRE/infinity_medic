package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.agenda.attendsPatients
import com.luminesway.infinityclinic.agenda.mayEditSchedule
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.normalizeEmail
import com.luminesway.infinityclinic.ui.ConfirmDialog
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.auth.Profile
import com.luminesway.infinityclinic.auth.ProfileAvatar
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.SystemBackHandler
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

val Role.label: StringResource
    get() = when (this) {
        Role.ADMIN -> Res.string.role_admin
        Role.BRANCH_HEAD -> Res.string.role_branch_head
        Role.WORKER -> Res.string.role_worker
    }

val StaffType.label: StringResource
    get() = when (this) {
        StaffType.MEDICINA -> Res.string.staff_MEDICINA
        StaffType.ODONTOLOGIA -> Res.string.staff_ODONTOLOGIA
        StaffType.PSICOLOGIA -> Res.string.staff_PSICOLOGIA
        StaffType.OBSTETRICIA -> Res.string.staff_OBSTETRICIA
        StaffType.ENFERMERIA -> Res.string.staff_ENFERMERIA
        StaffType.ESTADISTICA -> Res.string.staff_ESTADISTICA
        StaffType.TRABAJO_SOCIAL -> Res.string.staff_TRABAJO_SOCIAL
        StaffType.RECEPCION -> Res.string.staff_RECEPCION
        StaffType.ADMINISTRACION -> Res.string.staff_ADMINISTRACION
    }

/**
 * R-21: the [StaffType] picker, one chip per type under [label], with a hint on who sees clinical data.
 * Used when adding someone to the team and when creating a clinic (the administrator's own type).
 *
 * @param value the picked type, or null while none is (nothing is selected).
 * @param onValueChange called with the chip the user taps.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StaffTypeChips(value: StaffType?, onValueChange: (StaffType) -> Unit, label: StringResource, modifier: Modifier = Modifier) {
    Column(modifier) {
        ChoiceRow(label) {
            StaffType.entries.forEach { type ->
                FilterChip(selected = value == type, onClick = { onValueChange(type) }, label = { Text(stringResource(type.label)) })
            }
        }
        Text(
            stringResource(Res.string.team_staff_type_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A small pill with the [role]'s name ("Administrador", "Jefe de sucursal", "Trabajador").
 *
 * Use it next to a person's name to show what they can do in the clinic. The administrator gets the
 * primary tone so it stands out; heads and workers share the neutral secondary tone.
 */
@Composable
fun RoleTag(role: Role, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (role == Role.ADMIN) colors.primaryContainer else colors.secondaryContainer,
        contentColor = if (role == Role.ADMIN) colors.onPrimaryContainer else colors.onSecondaryContainer,
        modifier = modifier,
    ) {
        Text(
            stringResource(role.label),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * "Equipo": who works in each branch. The administrator adds heads and workers to any branch; a branch head adds
 * and removes the workers of theirs. People are added by e-mail and sign in with their own account.
 * Only shown to accounts that manage a team ([Clinic.managesTeam]).
 *
 * @param onOpenSchedule opens Agenda › Horario on that person's schedule, from the ⋮ of those who see patients and
 *   whose schedule the account may edit ([mayEditSchedule], R-21).
 */
@Composable
fun TeamScreen(
    session: AuthResponse,
    clinic: Clinic,
    snackbar: SnackbarHostState,
    onEditClinic: () -> Unit,
    onOpenSchedule: (String) -> Unit,
    onSessionExpired: () -> Unit,
) {
    val api = remember { ClinicApi() }
    val scope = rememberCoroutineScope()
    var members by remember(clinic.id) { mutableStateOf<List<Member>?>(null) }
    var loadFailed by remember(clinic.id) { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var removing by remember { mutableStateOf<Member?>(null) }
    var editing by remember { mutableStateOf<Member?>(null) }
    var savingMember by remember { mutableStateOf(false) }
    var memberError by remember { mutableStateOf<String?>(null) }
    var addOpen by remember(clinic.id) { mutableStateOf(false) }
    suspend fun notify(text: String, action: String? = null): SnackbarResult {
        snackbar.currentSnackbarData?.dismiss()
        return snackbar.showSnackbar(text, actionLabel = action, withDismissAction = true)
    }

    // The list stays up while it reloads, so adding someone doesn't flash a spinner.
    LaunchedEffect(clinic.id, reload) {
        loadFailed = false
        when (val result = api.members(session.token, clinic.id)) {
            is ApiResult.Ok -> members = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> loadFailed = true
        }
    }

    // R-22: the access log is a page of its own inside Equipo, with ‹ back to the team.
    var logOpen by remember(clinic.id) { mutableStateOf(false) }
    SystemBackHandler(enabled = logOpen && clinic.isAdmin) { logOpen = false } // A4: back leaves the log first
    if (logOpen && clinic.isAdmin) return AccessLogPage(session, clinic, onBack = { logOpen = false }, onSessionExpired)

    // The branches this account manages: all for the administrator, their own for a head.
    val branches = if (clinic.isAdmin) clinic.branches else clinic.branches.filter { it.id == clinic.myBranchId }
    if (branches.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // Equipo has no page action: the way out is the empty state's own button, for the administrator.
                EmptyState(
                    Res.drawable.ic_location, Res.string.team_no_branches_title,
                    if (clinic.isAdmin) Res.string.team_no_branches_body else Res.string.team_no_branches_body_head,
                    action = if (clinic.isAdmin) ({ OutlinedButton(onClick = onEditClinic) { Text(stringResource(Res.string.clinic_edit)) } }) else null,
                )
                if (clinic.isAdmin) {
                    Spacer(Modifier.height(40.dp))
                    AccessLogEntry(onOpen = { logOpen = true }, Modifier.widthIn(max = 560.dp))
                }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 96.dp)) {
        Column(Modifier.widthIn(max = 720.dp)) {
            Text(
                if (clinic.isAdmin) stringResource(Res.string.team_intro_admin)
                else stringResource(Res.string.team_intro_head, branches.single().name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            val list = members
            when {
                list == null && loadFailed -> Column {
                    Text(stringResource(Res.string.team_load_failed), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
                }
                list == null -> CircularProgressIndicator()
                else -> Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
                    branches.forEach { branch ->
                        // Heads first, then workers, each in the order they were added.
                        val people = list.filter { it.branchId == branch.id }.sortedBy { it.role != Role.BRANCH_HEAD }
                        BranchTeam(
                            branch, people, session.email, canManage = { clinic.canManage(it.role, it.branchId) },
                            hasSchedule = { it.staffType.attendsPatients && clinic.mayEditSchedule(it.email, it.branchId, session.email) },
                            onEdit = { editing = it }, onRemove = { removing = it }, onOpenSchedule = { onOpenSchedule(it.email) },
                        )
                    }
                }
            }
            // D2: the people come first; the add form folds behind one outlined button and folds back once used.
            Spacer(Modifier.height(24.dp))
            if (addOpen) {
                AddMemberForm(clinic, branches, onCancel = { addOpen = false }) { member ->
                    when (val result = api.addMember(session.token, clinic.id, member)) {
                        is ApiResult.Ok -> {
                            reload++
                            addOpen = false
                            scope.launch { notify(getString(Res.string.team_added, result.value.email)) }
                            null
                        }
                        ApiResult.Conflict -> Res.string.team_already
                        ApiResult.Rejected -> Res.string.team_is_admin
                        ApiResult.SessionExpired -> { onSessionExpired(); null }
                        ApiResult.Failed -> { scope.launch { notify(getString(Res.string.team_add_failed)) }; null }
                    }
                }
            } else {
                OutlinedButton(onClick = { addOpen = true }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(painterResource(Res.drawable.ic_person_add), null, Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(Res.string.team_add_person))
                }
            }
            if (clinic.isAdmin) {
                Spacer(Modifier.height(40.dp))
                AccessLogEntry(onOpen = { logOpen = true })
            }
        }
    }

    editing?.let { member ->
        EditMemberDialog(member, clinic, branches, saving = savingMember, error = memberError, onDismiss = { editing = null; memberError = null }) { edited ->
            savingMember = true
            memberError = null
            scope.launch {
                val result = api.updateMember(session.token, clinic.id, edited)
                savingMember = false
                // On failure the dialog stays open with the choices made, so the user can retry.
                when (result) {
                    is ApiResult.Ok -> {
                        editing = null
                        members = members?.map { if (it.email == member.email) result.value else it }
                        notify(getString(Res.string.team_updated, member.email))
                    }
                    ApiResult.SessionExpired -> { editing = null; onSessionExpired() }
                    else -> memberError = getString(Res.string.team_update_failed)
                }
            }
        }
    }

    removing?.let { member ->
        ConfirmDialog(
            title = stringResource(Res.string.team_remove_title, member.email),
            body = stringResource(Res.string.team_remove_body, clinic.name),
            confirmLabel = stringResource(Res.string.team_remove),
            onDismiss = { removing = null },
            onConfirm = {
                removing = null
                scope.launch {
                    when (api.removeMember(session.token, clinic.id, member.email)) {
                        is ApiResult.Ok -> {
                            members = members?.filter { it.email != member.email }
                            val undo = notify(getString(Res.string.team_removed, member.email), getString(Res.string.action_undo))
                            if (undo == SnackbarResult.ActionPerformed) {
                                api.addMember(session.token, clinic.id, member)
                                reload++
                            }
                        }
                        ApiResult.SessionExpired -> onSessionExpired()
                        else -> notify(getString(Res.string.team_remove_failed))
                    }
                }
            },
        )
    }
}

/**
 * E-mail (focused on opening), then role and branch only when there is a choice: a head always adds workers to their
 * own branch. [onCancel] folds it back without adding. [onAdd] returns an error for the e-mail field, or null when it went through (or was reported elsewhere).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddMemberForm(clinic: Clinic, branches: List<Branch>, onCancel: () -> Unit, onAdd: suspend (Member) -> StringResource?) {
    val scope = rememberCoroutineScope()
    val emailFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { emailFocus.requestFocus() } // it was opened to type an e-mail
    var email by remember(clinic.id) { mutableStateOf("") }
    var role by remember(clinic.id) { mutableStateOf(Role.WORKER) }
    var branchId by remember(clinic.id) { mutableStateOf(branches.first().id) }
    // R-21: asked every time, with nothing preselected: the type decides who sees clinical data.
    var staffType by remember(clinic.id) { mutableStateOf<StaffType?>(null) }
    var error by remember(clinic.id) { mutableStateOf<StringResource?>(null) }
    var adding by remember { mutableStateOf(false) }
    val submit = submit@{
        val type = staffType
        if (adding || type == null) return@submit
        val member = Member(normalizeEmail(email), role, branchId, staffType = type)
        if (MemberError.EMAIL_INVALID in member.validate(clinic)) {
            error = Res.string.new_patient_email_invalid
            return@submit
        }
        adding = true
        scope.launch {
            error = onAdd(member)
            if (error == null) { email = ""; staffType = null }
            adding = false
        }
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp)) {
            Text(stringResource(Res.string.team_add_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = email,
                onValueChange = { email = it; error = null },
                label = { Text(stringResource(Res.string.team_email)) },
                singleLine = true,
                isError = error != null,
                supportingText = { Text(error?.let { stringResource(it) } ?: "") }, // reserved, so the form doesn't jump
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth().focusRequester(emailFocus),
            )
            if (clinic.isAdmin) {
                ChoiceRow(Res.string.team_role) {
                    listOf(Role.WORKER, Role.BRANCH_HEAD).forEach { value ->
                        FilterChip(selected = role == value, onClick = { role = value }, label = { Text(stringResource(value.label)) })
                    }
                }
                if (branches.size > 1) {
                    ChoiceRow(Res.string.team_branch) {
                        branches.forEach { branch ->
                            FilterChip(selected = branchId == branch.id, onClick = { branchId = branch.id }, label = { Text(branch.name) })
                        }
                    }
                }
            }
            StaffTypeChips(staffType, { staffType = it }, Res.string.team_staff_type)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.team_add_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(end = 16.dp),
                )
                TextButton(onClick = onCancel, enabled = !adding) { Text(stringResource(Res.string.action_cancel)) }
                Spacer(Modifier.width(8.dp))
                LoadingButton(stringResource(Res.string.team_add), loading = adding, onClick = submit, enabled = email.isNotBlank() && staffType != null)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceRow(label: StringResource, chips: @Composable FlowRowScope.() -> Unit) {
    Spacer(Modifier.height(4.dp))
    Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = chips)
}

/**
 * Changes a team member's staff type (R-21: it decides who sees clinical data) and, for the administrator, their role
 * and branch, as in [AddMemberForm]. The e-mail can't change: that is someone else, removed and added instead.
 * [onSave] gets the edited member; the caller closes the dialog once the server confirms, or passes [error].
 * Closing it with a choice changed asks to discard first.
 */
@Composable
private fun EditMemberDialog(
    member: Member,
    clinic: Clinic,
    branches: List<Branch>,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (Member) -> Unit,
) {
    var role by remember { mutableStateOf(member.role) }
    var branchId by remember { mutableStateOf(member.branchId) }
    var staffType by remember { mutableStateOf(member.staffType) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val changed = role != member.role || branchId != member.branchId || staffType != member.staffType
    val cancel: () -> Unit = { if (!saving) { if (changed) confirmDiscard = true else onDismiss() } }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, // the StepDialog's surface: one look for every form
        onDismissRequest = cancel,
        title = { DialogTitle(stringResource(Res.string.team_edit_title, member.name ?: member.email)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (clinic.isAdmin) {
                    ChoiceRow(Res.string.team_role) {
                        listOf(Role.WORKER, Role.BRANCH_HEAD).forEach { value ->
                            FilterChip(selected = role == value, onClick = { role = value }, label = { Text(stringResource(value.label)) })
                        }
                    }
                    if (branches.size > 1) {
                        ChoiceRow(Res.string.team_branch) {
                            branches.forEach { branch ->
                                FilterChip(selected = branchId == branch.id, onClick = { branchId = branch.id }, label = { Text(branch.name) })
                            }
                        }
                    }
                }
                StaffTypeChips(staffType, { staffType = it }, Res.string.team_staff_type)
                if (error != null) {
                    Spacer(Modifier.height(16.dp))
                    DialogError(error)
                }
            }
        },
        confirmButton = {
            LoadingButton(
                stringResource(Res.string.action_save_changes), loading = saving,
                onClick = { onSave(member.copy(role = role, branchId = branchId, staffType = staffType)) },
            )
        },
        dismissButton = { TextButton(onClick = cancel, enabled = !saving) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) {
        DiscardDialog(stringResource(Res.string.discard_clinic_title), onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss)
    }
}

/** A branch's people under its name, in one outlined list, like the branches in Clínicas. */
@Composable
private fun BranchTeam(
    branch: Branch,
    people: List<Member>,
    me: String,
    canManage: (Member) -> Boolean,
    hasSchedule: (Member) -> Boolean,
    onEdit: (Member) -> Unit,
    onRemove: (Member) -> Unit,
    onOpenSchedule: (Member) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(Res.drawable.ic_location), contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(branch.name, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        if (people.isEmpty()) {
            Text(
                stringResource(Res.string.team_empty_branch),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 26.dp),
            )
            return
        }
        Surface(shape = MaterialTheme.shapes.large, border = BorderStroke(1.dp, colors.outlineVariant), color = colors.surface) {
            Column {
                people.forEachIndexed { i, member ->
                    if (i > 0) HorizontalDivider(color = colors.outlineVariant)
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProfileAvatar(Profile(email = member.email, name = member.name.orEmpty()), 36.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            // Their name once they have filled in their profile; the e-mail stays visible below it.
                            Text(member.name ?: member.email, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val staffLabel = stringResource(member.staffType.label)
                            // Rol · tipo de personal once; the job title only when it says more than the staff type.
                            val details = listOfNotNull(
                                member.email.takeIf { member.name != null },
                                member.title?.takeUnless { it.trim().equals(staffLabel, ignoreCase = true) },
                                stringResource(member.role.label),
                                staffLabel,
                                stringResource(Res.string.team_you).takeIf { member.email == me },
                                stringResource(Res.string.team_pending).takeIf { !member.registered },
                            )
                            Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        OverflowMenu(
                            listOfNotNull(MenuAction(Res.string.agenda_tab_schedule) { onOpenSchedule(member) }.takeIf { hasSchedule(member) }) +
                                if (member.email != me && canManage(member)) listOf(
                                    MenuAction(Res.string.action_edit) { onEdit(member) },
                                    MenuAction(Res.string.team_remove, destructive = true, group = 1) { onRemove(member) },
                                ) else emptyList(),
                        )
                    }
                }
            }
        }
    }
}
