package com.luminesway.infinityclinic.consultations

import com.luminesway.infinityclinic.ui.DialogTitle
import com.luminesway.infinityclinic.newUid
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.patients.today
import com.luminesway.infinityclinic.ui.CheckboxRow
import com.luminesway.infinityclinic.ui.DateField
import com.luminesway.infinityclinic.ui.DialogError
import com.luminesway.infinityclinic.ui.DiscardDialog
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.onSubmitShortcut
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.ReviewStep
import com.luminesway.infinityclinic.resources.*
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.stringResource

/** One issued certificate (R-44) under its consultation; an annulled one says so (R-12) and can't be annulled again. */
@Composable
internal fun RestCertificateRow(cert: RestCertificate, onPdf: () -> Unit, onReplace: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(Res.string.rest_certificate_row, cert.id, cert.from.display(), cert.to.display(), daysText(cert.days)),
                style = MaterialTheme.typography.bodyMedium,
            )
            cert.replacedById?.let {
                Text(stringResource(Res.string.rest_certificate_annulled, it), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
            }
        }
        OverflowMenu(
            listOfNotNull(
                MenuAction(Res.string.rest_certificate_pdf, onClick = onPdf),
                onReplace?.let { MenuAction(Res.string.rest_certificate_replace, destructive = true, onClick = it) },
            ),
        )
    }
}

@Composable
private fun daysText(days: Int) =
    if (days == 1) stringResource(Res.string.rest_certificate_one_day) else stringResource(Res.string.rest_certificate_days, days)

/**
 * Issues a rest certificate from [consultation], or one that annuls [replacing] (R-12). Rest starts on the day picked
 * (today by default; back to the day of the consultation at most, ahead to the day after it at most, R-44) and lasts the days typed, never hours. If the
 * patient was hospitalized, the admission and discharge (and the birth, for maternity) go on it too, as the IESS asks.
 * [errorsOf] is the shared check of core for a certificate issued on a given day, and [maxDays] the limit it applies
 * with or without hospitalization, shown as a hint. [onIssue] gets it cleaned and valid. [error] is why the last
 * issue failed, shown above the buttons; while [saving] nothing else can be pressed. Closing it with something
 * changed asks to discard first.
 */
@Composable
internal fun RestCertificateDialog(
    consultation: Consultation,
    replacing: RestCertificate?,
    maxDays: (hospitalized: Boolean) -> Int,
    errorsOf: (RestCertificate, today: LocalDate) -> Set<RestCertificateError>,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onIssue: (RestCertificate) -> Unit,
) {
    val today = remember { today() }
    val seenOn = localDay(consultation.attendedAt ?: consultation.createdAt)
    var from by remember { mutableStateOf(replacing?.from ?: today) }
    var days by remember { mutableStateOf(replacing?.days?.toString() ?: "1") }
    var diagnosis by remember { mutableStateOf(replacing?.diagnosis ?: consultation.diagnoses.first()) }
    var employer by remember { mutableStateOf(replacing?.employer.orEmpty()) }
    var jobTitle by remember { mutableStateOf(replacing?.jobTitle.orEmpty()) }
    var symptomatic by remember { mutableStateOf(replacing?.symptomatic ?: false) }
    var hospitalized by remember { mutableStateOf(replacing?.hospitalizedFrom != null) }
    var admitted by remember { mutableStateOf(replacing?.hospitalizedFrom) }
    var discharged by remember { mutableStateOf(replacing?.hospitalizedTo) }
    var maternity by remember { mutableStateOf(replacing?.deliveredOn != null) }
    var delivered by remember { mutableStateOf(replacing?.deliveredOn) }
    var attempted by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    // H11: the date fields with a half-typed day; while any is, nothing is issued.
    var badDates by remember { mutableStateOf(emptySet<String>()) }
    fun dateValidity(name: String): (Boolean) -> Unit = { ok -> badDates = if (ok) badDates - name else badDates + name }
    val uid = remember { newUid() } // A08: one per dialog, so issuing twice stores one certificate
    val count = days.toIntOrNull()?.takeIf { it >= 1 }
    val cert = RestCertificate(
        consultationId = consultation.id, from = from, to = from.plus(DatePeriod(days = (count ?: 1) - 1)), diagnosis = diagnosis,
        hospitalizedFrom = admitted.takeIf { hospitalized }, hospitalizedTo = discharged.takeIf { hospitalized },
        deliveredOn = delivered.takeIf { hospitalized && maternity },
        symptomatic = symptomatic, employer = employer, jobTitle = jobTitle, replacesId = replacing?.id, uid = uid,
    ).cleaned()
    val errors = errorsOf(cert, today)
    // Hospitalization ticked but a date missing is invalid too: core sees "both or neither".
    val hospitalizationMissing = hospitalized && (admitted == null || discharged == null || (maternity && delivered == null))
    val limit = maxDays(hospitalized)
    val daysError = when {
        count == null -> stringResource(Res.string.rest_certificate_days_invalid)
        RestCertificateError.TOO_MANY_DAYS in errors -> stringResource(Res.string.rest_certificate_too_many_days, limit)
        RestCertificateError.NOT_ORAL_HEALTH in errors -> stringResource(Res.string.rest_certificate_not_oral)
        else -> null
    }
    val fromError = stringResource(Res.string.rest_certificate_from_invalid, seenOn.display())
        .takeIf { RestCertificateError.START_OUT_OF_RANGE in errors }
    val hospitalizationError = stringResource(Res.string.rest_certificate_hospitalization_invalid)
        .takeIf { attempted && (hospitalizationMissing || RestCertificateError.HOSPITALIZATION_INVALID in errors) }

    val valid = count != null && !hospitalizationMissing && errors.isEmpty() && badDates.isEmpty()
    val untouched = remember { cert }
    val cancel: () -> Unit = { if (!saving) { if (cert != untouched) confirmDiscard = true else onDismiss() } }

    // R-12: the form, then a review of what will be issued; Esc and Cancelar close it, a click outside doesn't.
    val issue = { if (valid) onIssue(cert) }
    val review = { attempted = true; reviewing = valid }
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, // the StepDialog's surface: one look for every form
        // A7: Ctrl/⌘+Enter is the filled button: Revisar, then Emitir.
        modifier = Modifier.onSubmitShortcut { if (!reviewing) review() else if (!saving) issue() },
        onDismissRequest = cancel,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { DialogTitle(stringResource(if (replacing == null) Res.string.rest_certificate_new else Res.string.rest_certificate_replace)) },
        text = { Column {
            if (reviewing) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // R-12: what happens to the annulled one, then the note every certificate gets.
                replacing?.let {
                    Text(stringResource(Res.string.rest_certificate_replace_hint, it.id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ReviewStep(
                    stringResource(Res.string.review_note_certificate),
                    listOf(
                        Res.string.rest_certificate_diagnosis to "${cert.diagnosis.code} · ${cert.diagnosis.description}",
                        Res.string.rest_certificate_days_label to
                            "${daysText(cert.days)} · ${stringResource(Res.string.rest_certificate_range, cert.from.display(), cert.to.display())}",
                        Res.string.rest_certificate_admitted to cert.hospitalizedFrom?.display(),
                        Res.string.rest_certificate_discharged to cert.hospitalizedTo?.display(),
                        Res.string.rest_certificate_delivered to cert.deliveredOn?.display(),
                        Res.string.rest_certificate_employer to cert.employer,
                        Res.string.rest_certificate_job to cert.jobTitle,
                        Res.string.rest_certificate_symptomatic to stringResource(Res.string.review_yes).takeIf { cert.symptomatic == true },
                    ),
                )
            } else Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                replacing?.let {
                    Text(stringResource(Res.string.rest_certificate_replace_hint, it.id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(Res.string.rest_certificate_diagnosis), style = MaterialTheme.typography.labelMedium)
                consultation.diagnoses.forEach { dx ->
                    FilterChip(selected = dx.code == diagnosis.code, onClick = { diagnosis = dx }, label = { Text("${dx.code} · ${dx.description}") })
                }
                DateField(
                    from, { from = it }, stringResource(Res.string.rest_certificate_from), Modifier.fillMaxWidth(),
                    error = fromError, supporting = stringResource(Res.string.rest_certificate_from_hint), min = seenOn, max = maxOf(today, seenOn.plus(DatePeriod(days = 1))),
                    required = true, showErrors = attempted, onValidityChange = dateValidity("from"),
                )
                OutlinedTextField(
                    days, { days = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(Res.string.rest_certificate_days_label)) },
                    singleLine = true,
                    isError = attempted && daysError != null,
                    supportingText = {
                        Text(if (attempted && daysError != null) daysError else stringResource(Res.string.rest_certificate_max_hint, limit))
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(Res.string.rest_certificate_range, cert.from.display(), cert.to.display()), style = MaterialTheme.typography.bodyMedium)
                // R-44 (IESS instructions, point 8): admission and discharge; for maternity also the birth.
                CheckboxRow(hospitalized, { hospitalized = it }, stringResource(Res.string.rest_certificate_hospitalized))
                if (hospitalized) {
                    DateField(
                        admitted, { admitted = it }, stringResource(Res.string.rest_certificate_admitted), Modifier.fillMaxWidth(), max = today,
                        required = true, showErrors = attempted, onValidityChange = dateValidity("admitted"),
                    )
                    DateField(
                        discharged, { discharged = it }, stringResource(Res.string.rest_certificate_discharged), Modifier.fillMaxWidth(),
                        error = hospitalizationError.takeIf { !maternity }, min = admitted, max = today,
                        required = true, showErrors = attempted, onValidityChange = dateValidity("discharged"),
                    )
                    CheckboxRow(maternity, { maternity = it }, stringResource(Res.string.rest_certificate_maternity))
                    if (maternity) {
                        DateField(
                            delivered, { delivered = it }, stringResource(Res.string.rest_certificate_delivered), Modifier.fillMaxWidth(),
                            error = hospitalizationError, min = admitted, max = discharged ?: today,
                            required = true, showErrors = attempted, onValidityChange = dateValidity("delivered"),
                        )
                    }
                }
                OutlinedTextField(employer, { employer = it }, label = { Text(stringResource(Res.string.rest_certificate_employer)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(jobTitle, { jobTitle = it }, label = { Text(stringResource(Res.string.rest_certificate_job)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                CheckboxRow(symptomatic, { symptomatic = it }, stringResource(Res.string.rest_certificate_symptomatic))
            }
            if (error != null) {
                Spacer(Modifier.height(16.dp))
                DialogError(error)
            }
        } },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (reviewing) {
                    OutlinedButton(onClick = { reviewing = false }, enabled = !saving) { Text(stringResource(Res.string.action_back)) }
                    LoadingButton(stringResource(Res.string.rest_certificate_issue), loading = saving, onClick = issue)
                } else {
                    Button(onClick = review) { Text(stringResource(Res.string.review_action)) }
                }
            }
        },
        dismissButton = { TextButton(onClick = cancel, enabled = !saving) { Text(stringResource(Res.string.action_cancel)) } },
    )
    if (confirmDiscard) {
        DiscardDialog(
            stringResource(Res.string.rest_certificate_discard_title),
            onKeepEditing = { confirmDiscard = false }, onDiscard = onDismiss,
        )
    }
}
