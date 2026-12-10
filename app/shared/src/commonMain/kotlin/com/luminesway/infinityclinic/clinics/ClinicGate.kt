package com.luminesway.infinityclinic.clinics

import com.luminesway.infinityclinic.newUid
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.APP_TITLE
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.auth.MfaSetupFlow
import com.luminesway.infinityclinic.patients.MainScreen
import com.luminesway.infinityclinic.ui.logoPainter
import com.luminesway.infinityclinic.resources.*
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * Everything after sign-in: loads the account's clinics, asks to create the first one if there is none,
 * then opens the app on the active clinic.
 * ponytail: the active clinic is remembered only while the app is open; it starts on the first one.
 */
@Composable
fun SignedInApp(
    snackbar: SnackbarHostState,
    session: AuthResponse,
    onLogout: () -> Unit,
    onSessionExpired: () -> Unit,
    onTitleChange: (String) -> Unit = {},
    onAccountClosed: () -> Unit = onLogout,
) {
    val api = remember { ClinicApi() }
    var clinics by remember { mutableStateOf<List<Clinic>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var activeId by remember { mutableStateOf<Long?>(null) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun notify(text: String, action: String? = null): SnackbarResult {
        snackbar.currentSnackbarData?.dismiss()
        return snackbar.showSnackbar(text, actionLabel = action, withDismissAction = true)
    }

    // Lives here, not in MainScreen: deleting the last clinic leaves MainScreen, and the undo must survive that.
    fun deleteClinic(target: Clinic, onDeleted: () -> Unit) {
        scope.launch {
            when (api.delete(session.token, target.id)) {
                is ApiResult.Ok -> {
                    val index = clinics.orEmpty().indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                    val wasActive = activeId == target.id || (activeId == null && index == 0)
                    clinics = clinics.orEmpty().filter { it.id != target.id }
                    if (wasActive) activeId = null // the first remaining one, or the "create your clinic" screen
                    onDeleted()
                    val undo = notify(getString(Res.string.clinic_deleted, target.name), getString(Res.string.action_undo))
                    if (undo != SnackbarResult.ActionPerformed) return@launch
                    when (val back = api.restore(session.token, target.id)) {
                        is ApiResult.Ok -> {
                            val now = clinics.orEmpty()
                            clinics = now.toMutableList().apply { add(index.coerceAtMost(now.size), back.value) }
                            if (wasActive) activeId = back.value.id
                        }
                        ApiResult.SessionExpired -> onSessionExpired()
                        else -> notify(getString(Res.string.clinic_restore_failed))
                    }
                }
                ApiResult.SessionExpired -> onSessionExpired()
                else -> notify(getString(Res.string.clinic_delete_failed))
            }
        }
    }

    LaunchedEffect(attempt) {
        loadFailed = false
        when (val result = api.list(session.token)) {
            is ApiResult.Ok -> clinics = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> loadFailed = true
        }
    }

    // A13: the list carries each logo's hash, not its bytes: fetched once per hash while signed in, then put back on
    // the clinics, so everything below (header, list, form) reads Clinic.logo as before.
    val logos = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(clinics) {
        for (c in clinics.orEmpty()) {
            val hash = c.logoHash ?: continue
            if (hash in logos) continue
            (api.logo(session.token, c.id) as? ApiResult.Ok)?.let { logos[hash] = Base64.encode(it.value) }
        }
    }
    val list = clinics?.map { it.copy(logo = it.logoHash?.let(logos::get)) }
    val active = list?.let { l -> l.firstOrNull { it.id == activeId } ?: l.firstOrNull() }
    when {
        list == null -> GateScaffold(snackbar) {
            if (loadFailed) {
                Text(stringResource(Res.string.clinics_load_failed), style = MaterialTheme.typography.titleMedium)
                Button(onClick = { attempt++ }) { Text(stringResource(Res.string.server_retry)) }
                TextButton(onClick = onLogout) { Text(stringResource(Res.string.auth_logout)) }
            } else {
                CircularProgressIndicator()
            }
        }
        list.isEmpty() -> GateScaffold(snackbar) {
            Image(logoPainter(), contentDescription = null, modifier = Modifier.size(56.dp))
            Text(stringResource(Res.string.clinic_create_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(Res.string.clinic_create_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            ClinicForm(
                initial = remember { Clinic(name = "", uid = newUid()) }, // A08: one uid, so a retried create stores one clinic
                saving = creating,
                submitLabel = Res.string.clinic_create_action,
                onSubmit = { clinic ->
                    creating = true
                    scope.launch {
                        val result = api.save(session.token, clinic)
                        creating = false
                        when (result) {
                            is ApiResult.Ok -> { clinics = listOf(result.value); activeId = result.value.id }
                            ApiResult.SessionExpired -> onSessionExpired()
                            else -> {
                                snackbar.currentSnackbarData?.dismiss()
                                val message = if (result == ApiResult.Rejected) Res.string.save_rejected else Res.string.save_failed_offline
                                snackbar.showSnackbar(getString(message), withDismissAction = true)
                            }
                        }
                    }
                },
                secondaryAction = { TextButton(onClick = onLogout) { Text(stringResource(Res.string.auth_logout)) } },
            )
        }
        // F4, R-24, D4: the central server asks this account for a second factor here; nothing opens until it has one.
        active?.mfaSetupRequired == true -> GateScaffold(snackbar) {
            Text(stringResource(Res.string.mfa_gate_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                stringResource(Res.string.mfa_gate_body, active.name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            MfaSetupFlow(session.token, onDone = { attempt++ }, onSessionExpired = onSessionExpired, modifier = Modifier.widthIn(max = 400.dp))
            // Clinics that don't ask for it (e.g. where this account is reception) stay open meanwhile.
            for (other in list.filter { !it.mfaSetupRequired }) {
                TextButton(onClick = { activeId = other.id }) { Text(stringResource(Res.string.mfa_gate_open_other, other.name)) }
            }
            TextButton(onClick = onLogout) { Text(stringResource(Res.string.auth_logout)) }
        }
        active != null -> {
            // The taskbar / browser tab names the clinic too, so two windows of two clinics are told apart.
            LaunchedEffect(active.name) { onTitleChange("${active.name} — $APP_TITLE") }
            MainScreen(
            snackbar = snackbar,
            session = session,
            clinic = active,
            clinics = list,
            onClinicSaved = { saved, activate ->
                clinics = if (list.any { it.id == saved.id }) list.map { if (it.id == saved.id) saved else it } else list + saved
                if (activate) activeId = saved.id
            },
            onClinicSelected = { activeId = it.id },
            onLogout = onLogout,
            onSessionExpired = onSessionExpired,
            onDeleteClinic = ::deleteClinic,
            onClinicTerminated = { gone ->
                clinics = list.filter { it.id != gone.id }
                if (activeId == gone.id) activeId = null // the first remaining one, or the "create your clinic" screen
            },
            onAccountClosed = onAccountClosed,
            )
        }
    }
}

/** Centered, width-capped and scrollable, like the login, with room for snackbars. */
@Composable
private fun GateScaffold(snackbar: SnackbarHostState, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val viewport = maxHeight // read outside the scroll, where the height is still finite
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.heightIn(min = viewport).widthIn(max = 640.dp).fillMaxWidth().padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = content,
                )
            }
        }
    }
}
