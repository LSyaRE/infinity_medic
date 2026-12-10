package com.luminesway.infinityclinic.medications

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DialogTitle
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.RetryEmptyState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val DUPLICATE_CODE = "DUPLICATE"

/** The texts for a medication's [errors] and the codes the server answered with ([serverCodes], only "DUPLICATE" is known). */
internal fun medicationErrorText(errors: Set<MedicationError>, serverCodes: List<String>): List<StringResource> = buildList {
    if (MedicationError.INCOMPLETE in errors) add(Res.string.medication_error_incomplete)
    if (MedicationError.TOO_LONG in errors) add(Res.string.medication_error_too_long)
    if (MedicationError.DUPLICATE in errors || DUPLICATE_CODE in serverCodes) add(Res.string.medication_error_duplicate)
}

/**
 * The clinic's medication catalog: a search box, the list and «Mostrar ocultos». Every member reads it; whoever
 * [editsMedications] also gets each row's ⋮ menu (Editar, Ocultar/Mostrar) and the page's «Añadir medicamento».
 *
 * Search filters the loaded list on the device, by generic or brand name ([matches]); hidden entries load only
 * while «Mostrar ocultos» is on.
 *
 * @param addRequests going up opens the new-medication dialog (the page's main action, as `bookRequests` in the agenda).
 * @param onSessionExpired called when the server answers 401.
 */
@Composable
internal fun MedicationsScreen(
    session: AuthResponse,
    clinic: Clinic,
    snackbar: SnackbarHostState,
    addRequests: Int,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val api = remember { MedicationApi() }
    val scope = rememberCoroutineScope()
    val canEdit = clinic.editsMedications
    var items by remember(clinic.id) { mutableStateOf<List<Medication>?>(null) }
    var loadFailed by remember(clinic.id) { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Medication?>(null) }

    // Only presses made while this screen is shown open the dialog.
    var handled by remember { mutableStateOf(addRequests) }
    LaunchedEffect(addRequests) {
        if (addRequests > handled) {
            handled = addRequests
            if (canEdit) editing = Medication("", null, "", "", "", "")
        }
    }
    LaunchedEffect(clinic.id, showHidden, reload) {
        loadFailed = false
        when (val result = api.list(session.token, clinic.id, includeHidden = showHidden)) {
            is ApiResult.Ok -> items = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> loadFailed = true
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                query, { query = it },
                label = { Text(stringResource(Res.string.medication_search)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(16.dp))
            Row(
                Modifier.heightIn(min = 48.dp).toggleable(showHidden, role = Role.Switch, onValueChange = { showHidden = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.medication_show_hidden), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                Switch(showHidden, onCheckedChange = null)
            }
        }
        Spacer(Modifier.height(8.dp))
        val list = items?.filter { query.isBlank() || it.matches(query) }
        when {
            list == null && loadFailed -> RetryEmptyState(Res.string.medication_load_failed, Res.string.agenda_error_body, { reload++ })
            list == null -> CircularProgressIndicator()
            list.isEmpty() -> EmptyState(Res.drawable.ic_pharmacy, Res.string.medication_empty, Res.string.medication_empty_body)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { m ->
                    MedicationRow(
                        m,
                        actions = if (!canEdit) emptyList() else listOf(
                            MenuAction(Res.string.medication_edit) { editing = m },
                            MenuAction(if (m.hidden) Res.string.medication_show else Res.string.medication_hide) {
                                scope.launch {
                                    when (val r = api.update(session.token, clinic.id, m.copy(hidden = !m.hidden))) {
                                        is ApiResult.Ok -> reload++
                                        ApiResult.SessionExpired -> onSessionExpired()
                                        else -> {
                                            snackbar.currentSnackbarData?.dismiss()
                                            snackbar.showSnackbar(getString(Res.string.save_failed_offline), withDismissAction = true)
                                        }
                                    }
                                }
                            },
                        ),
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    editing?.let { target ->
        MedicationDialog(
            medication = target,
            onDismiss = { editing = null },
            onSave = { saved ->
                if (saved.id == 0L) api.create(session.token, clinic.id, saved) else api.update(session.token, clinic.id, saved)
            },
            onSaved = { editing = null; reload++ },
            onSessionExpired = onSessionExpired,
        )
    }
}

@Composable
private fun MedicationRow(m: Medication, actions: List<MenuAction>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                m.genericName, style = MaterialTheme.typography.titleSmall,
                color = if (m.hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "${m.concentration} · ${m.form} · ${m.route}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            m.brandName?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (m.antimicrobial) {
                Text(stringResource(Res.string.medication_antimicrobial), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
            if (m.hidden) {
                Text(stringResource(Res.string.medication_hidden), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        OverflowMenu(actions)
    }
}

/** Create or edit form for [medication] (new when its id is 0); [onSave] returns the server's answer, 409 meaning the same medicine is already listed. */
@Composable
private fun MedicationDialog(
    medication: Medication,
    onDismiss: () -> Unit,
    onSave: suspend (Medication) -> ApiResult<Medication>,
    onSaved: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(medication) }
    var brand by remember { mutableStateOf(medication.brandName.orEmpty()) }
    var attempted by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val cleaned = draft.copy(brandName = brand).cleaned()

    // One field's error, once the user tried to save.
    @Composable
    fun field(label: StringResource, value: String, required: Boolean, onChange: (String) -> Unit, extra: Boolean = false) {
        val own = buildSet {
            if (required && value.isBlank()) add(MedicationError.INCOMPLETE)
            if (value.trim().length > MAX_MEDICATION_TEXT) add(MedicationError.TOO_LONG)
        }
        val text = if (attempted) medicationErrorText(own, if (extra) listOf(DUPLICATE_CODE).filter { duplicate } else emptyList()).firstOrNull() else null
        OutlinedTextField(
            value, { onChange(it); duplicate = false },
            label = { Text(stringResource(label)) },
            isError = text != null,
            supportingText = text?.let { { Text(stringResource(it)) } },
            enabled = !saving, singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        onDismissRequest = { if (!saving) onDismiss() },
        title = { DialogTitle(stringResource(if (medication.id == 0L) Res.string.medication_new else Res.string.medication_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                field(Res.string.medication_generic, draft.genericName, true, { draft = draft.copy(genericName = it) }, extra = true)
                field(Res.string.medication_brand, brand, false, { brand = it })
                field(Res.string.medication_concentration, draft.concentration, true, { draft = draft.copy(concentration = it) })
                field(Res.string.medication_form, draft.form, true, { draft = draft.copy(form = it) })
                field(Res.string.medication_route, draft.route, true, { draft = draft.copy(route = it) })
                field(Res.string.medication_unit, draft.unit, true, { draft = draft.copy(unit = it) })
                CheckboxRow(draft.antimicrobial, { draft = draft.copy(antimicrobial = it) }, stringResource(Res.string.medication_antimicrobial))
                DialogError(error)
            }
        },
        confirmButton = {
            LoadingButton(stringResource(Res.string.action_save_changes), loading = saving, onClick = {
                attempted = true
                if (cleaned.validate().isNotEmpty()) return@LoadingButton
                saving = true
                error = null
                scope.launch {
                    when (onSave(cleaned)) {
                        is ApiResult.Ok -> onSaved()
                        ApiResult.SessionExpired -> onSessionExpired()
                        ApiResult.Conflict -> duplicate = true
                        ApiResult.Rejected -> error = getString(Res.string.save_rejected)
                        ApiResult.Failed -> error = getString(Res.string.save_failed_offline)
                    }
                    saving = false
                }
            })
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
