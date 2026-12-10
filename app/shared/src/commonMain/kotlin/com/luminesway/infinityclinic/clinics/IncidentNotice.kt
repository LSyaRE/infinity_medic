package com.luminesway.infinityclinic.clinics

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.incidents.Incident
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.incident_ack
import com.luminesway.infinityclinic.resources.incident_label
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * R-25: a fixed banner with the oldest breach notice for [clinic] that nobody has acknowledged, shown to its
 * administrator only, under the header and on every page until they press «Entendido» (which the server records).
 * Draws nothing for other roles, when there is no notice, or when the server can't be reached (it asks again on the
 * next clinic change or start).
 */
@Composable
internal fun IncidentNotice(token: String, clinic: Clinic, modifier: Modifier = Modifier) {
    if (!clinic.isAdmin) return
    val api = remember { ClinicApi() }
    var pending by remember(clinic.id) { mutableStateOf(emptyList<Incident>()) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(token, clinic.id) {
        (api.incidents(token, clinic.id) as? ApiResult.Ok)?.let { pending = it.value }
    }
    val incident = pending.firstOrNull() ?: return
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.incident_label), style = MaterialTheme.typography.labelMedium)
                Text(incident.title, style = MaterialTheme.typography.titleSmall)
                Text(incident.body, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.width(16.dp))
            Button(
                enabled = !sending,
                onClick = {
                    sending = true
                    scope.launch {
                        // On failure the notice stays: it must be acknowledged, not dismissed.
                        (api.acknowledgeIncident(token, clinic.id, incident.id) as? ApiResult.Ok)?.let { pending = it.value }
                        sending = false
                    }
                },
            ) { Text(stringResource(Res.string.incident_ack)) }
        }
    }
}
