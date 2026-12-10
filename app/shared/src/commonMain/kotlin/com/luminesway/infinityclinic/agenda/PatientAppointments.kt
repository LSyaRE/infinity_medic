package com.luminesway.infinityclinic.agenda

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ApiResult
import com.luminesway.infinityclinic.clinics.Clinic
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.WithTooltip
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The «Citas» section of a patient's file (F8): upcoming appointments first, then past ones, each with its status
 * and what the account may do with it. Opening it logs a READ for the patient on the server (R-22). «Nueva cita» opens
 * the booking dialog with the patient filled in.
 *
 * @param onBack returns to the patient overview.
 * @param onOpenConsultation runs when the signed-in professional starts one of these appointments.
 */
@Composable
fun PatientAppointments(
    token: String,
    clinic: Clinic,
    patient: PatientSummary,
    me: String,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpenConsultation: (Appointment) -> Unit,
    onSessionExpired: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val api = remember { AgendaApi() }
    var appointments by remember { mutableStateOf<List<Appointment>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var booking by remember { mutableStateOf<BookingDraft?>(null) }
    var rescheduling by remember { mutableStateOf<Appointment?>(null) }
    LaunchedEffect(patient.document, reload) {
        failed = false
        when (val result = api.appointments(token, clinic.id, null, null, document = patient.document)) {
            is ApiResult.Ok -> appointments = result.value
            ApiResult.SessionExpired -> onSessionExpired()
            else -> failed = true
        }
    }
    Column(modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WithTooltip(stringResource(Res.string.action_back)) {
                IconButton(onClick = onBack, modifier = Modifier.offset(x = (-12).dp)) {
                    Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.action_back))
                }
            }
            Text(stringResource(Res.string.patient_appointments_title, patient.displayLabel), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Button(onClick = { booking = BookingDraft(document = patient.document) }) { Text(stringResource(Res.string.agenda_new)) }
        }
        val list = appointments
        when {
            failed -> {
                EmptyState(Res.drawable.ic_cloud_off, Res.string.agenda_error_title, Res.string.agenda_error_body)
                Button(onClick = { reload++ }) { Text(stringResource(Res.string.server_retry)) }
            }
            list == null -> CircularProgressIndicator()
            list.isEmpty() -> EmptyState(Res.drawable.ic_event, Res.string.patient_appointments_empty_title, Res.string.patient_appointments_empty_body)
            else -> {
                val (upcoming, past) = list.partition { !it.status.isFinal && it.end >= clinic.nowIn(it.branchId) }
                for ((title, items) in listOf(Res.string.patient_appointments_upcoming to upcoming, Res.string.patient_appointments_past to past.reversed())) {
                    if (items.isEmpty()) continue
                    Section(title) {
                        AppointmentItems(
                            items, token, clinic, me, snackbar, onChanged = { reload++ }, onOpenConsultation = onOpenConsultation,
                            onReschedule = { rescheduling = it }, onSessionExpired = onSessionExpired,
                        )
                    }
                }
            }
        }
    }
    booking?.let {
        BookingDialog(token, clinic, me, it, listOf(patient), onDismiss = { booking = null }, onBooked = { booking = null; reload++ }, onSessionExpired = onSessionExpired)
    }
    rescheduling?.let { a ->
        BookingDialog(
            token, clinic, me, BookingDraft(a.document, a.professionalEmail, a.branchId, a.start.date), listOf(patient),
            onDismiss = { rescheduling = null }, onBooked = { rescheduling = null; reload++ }, onSessionExpired = onSessionExpired, rescheduling = a,
        )
    }
}

@Composable
private fun Section(title: StringResource, content: @Composable () -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
    OutlinedCard(Modifier.fillMaxWidth(), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { content() }
}
