package com.luminesway.infinityclinic.clinics

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.agenda.AgendaApi
import com.luminesway.infinityclinic.agenda.Specialty
import com.luminesway.infinityclinic.agenda.validate
import com.luminesway.infinityclinic.auth.AuthResponse
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.WithTooltip
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * «Especialidades» of the clinic editor, for its administrator: the catalog offered when booking and on each range of
 * a schedule, each with ✕ (Quitar; soft on the server, so ranges and appointments that name it keep it), then a field
 * and «Agregar». Unlike the rest of the form these go to the server at once, as the hint says.
 */
@Composable
internal fun ClinicSpecialties(session: AuthResponse, clinic: Clinic, onSessionExpired: () -> Unit) {
    val api = remember { AgendaApi() }
    val scope = rememberCoroutineScope()
    var specialties by remember(clinic.id) { mutableStateOf<List<Specialty>?>(null) }
    var name by remember(clinic.id) { mutableStateOf("") }
    var problem by remember { mutableStateOf<StringResource?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun <T> handle(result: ApiResult<T>, ok: (T) -> Unit) {
        when (result) {
            is ApiResult.Ok -> { problem = null; ok(result.value) }
            ApiResult.SessionExpired -> onSessionExpired()
            ApiResult.Rejected, ApiResult.Conflict -> problem = Res.string.save_rejected
            ApiResult.Failed -> problem = Res.string.save_failed_offline
        }
    }
    LaunchedEffect(clinic.id) { handle(api.specialties(session.token, clinic.id)) { specialties = it } }
    val valid = Specialty(name = name).validate().isEmpty()
    val add: () -> Unit = {
        if (valid && !busy) {
            busy = true
            scope.launch {
                handle(api.addSpecialty(session.token, clinic.id, Specialty(name = name))) { specialties = specialties.orEmpty() + it; name = "" }
                busy = false
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    FormSection(Res.string.specialties_section, Res.string.specialties_hint) {
        val list = specialties
        if (list != null && list.isEmpty()) {
            Text(stringResource(Res.string.specialties_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        list.orEmpty().forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                val label = stringResource(Res.string.specialties_remove, s.name)
                WithTooltip(label) {
                    IconButton(onClick = { scope.launch { handle(api.removeSpecialty(session.token, clinic.id, s.id)) { specialties = it } } }) {
                        Icon(painterResource(Res.drawable.ic_close), label)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                name, { name = it; problem = null },
                label = { Text(stringResource(Res.string.specialties_new)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = add, enabled = valid && !busy) { Text(stringResource(Res.string.specialties_add)) }
        }
        DialogError(problem?.let { stringResource(it) }, Modifier.padding(top = 8.dp))
    }
}
