package com.luminesway.infinityclinic.consultations

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.ui.LoadingButton
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import demo1.app.shared.generated.resources.*
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Instant

/** One issued certificate (R-44) under its consultation; an annulled one says so (R-12) and can't be annulled again. */
@Composable
internal fun RestCertificateRow(cert: RestCertificate, onPdf: () -> Unit, onReplace: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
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
 * Issues a rest certificate from [consultation], or one that annuls [replacing] (R-12). Rest starts on the day the
 * patient was seen and lasts the days typed, never hours (R-44); [errorsOf] is the shared check of core, and
 * [maxDays] the limit it applies, shown as a hint. [onIssue] gets it cleaned and valid.
 */
@Composable
internal fun RestCertificateDialog(
    consultation: Consultation,
    replacing: RestCertificate?,
    maxDays: Int,
    errorsOf: (RestCertificate) -> Set<RestCertificateError>,
    saving: Boolean,
    onDismiss: () -> Unit,
    onIssue: (RestCertificate) -> Unit,
) {
    // ponytail: rest starts the day of the consultation and there is no hospitalization in the form; the server takes
    // both (from, hospitalizedFrom/To), add date pickers when a clinic issues hospital certificates.
    val from = replacing?.from ?: Instant.fromEpochMilliseconds(consultation.attendedAt ?: consultation.createdAt)
        .toLocalDateTime(TimeZone.currentSystemDefault()).date
    var days by remember { mutableStateOf(replacing?.days?.toString() ?: "1") }
    var diagnosis by remember { mutableStateOf(replacing?.diagnosis ?: consultation.diagnoses.first()) }
    var employer by remember { mutableStateOf(replacing?.employer.orEmpty()) }
    var jobTitle by remember { mutableStateOf(replacing?.jobTitle.orEmpty()) }
    var symptomatic by remember { mutableStateOf(replacing?.symptomatic ?: false) }
    var attempted by remember { mutableStateOf(false) }
    val count = days.toIntOrNull()?.takeIf { it >= 1 }
    val cert = RestCertificate(
        consultationId = consultation.id, from = from, to = from.plus(DatePeriod(days = (count ?: 1) - 1)), diagnosis = diagnosis,
        symptomatic = symptomatic, employer = employer, jobTitle = jobTitle, replacesId = replacing?.id,
    ).cleaned()
    val errors = errorsOf(cert)
    val daysError = when {
        count == null -> stringResource(Res.string.rest_certificate_days_invalid)
        RestCertificateError.TOO_MANY_DAYS in errors -> stringResource(Res.string.rest_certificate_too_many_days, maxDays)
        RestCertificateError.NOT_ORAL_HEALTH in errors -> stringResource(Res.string.rest_certificate_not_oral)
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (replacing == null) Res.string.rest_certificate_new else Res.string.rest_certificate_replace)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                replacing?.let {
                    Text(stringResource(Res.string.rest_certificate_replace_hint, it.id), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(Res.string.rest_certificate_diagnosis), style = MaterialTheme.typography.labelMedium)
                consultation.diagnoses.forEach { dx ->
                    FilterChip(selected = dx.code == diagnosis.code, onClick = { diagnosis = dx }, label = { Text("${dx.code} · ${dx.description}") })
                }
                OutlinedTextField(
                    days, { days = it.filter(Char::isDigit).take(3) },
                    label = { Text(stringResource(Res.string.rest_certificate_days_label)) },
                    singleLine = true,
                    isError = attempted && daysError != null,
                    supportingText = {
                        Text(if (attempted && daysError != null) daysError else stringResource(Res.string.rest_certificate_max_hint, maxDays))
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(Res.string.rest_certificate_range, cert.from.display(), cert.to.display()), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(employer, { employer = it }, label = { Text(stringResource(Res.string.rest_certificate_employer)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(jobTitle, { jobTitle = it }, label = { Text(stringResource(Res.string.rest_certificate_job)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(symptomatic, { symptomatic = it })
                    Text(stringResource(Res.string.rest_certificate_symptomatic))
                }
            }
        },
        confirmButton = {
            LoadingButton(stringResource(Res.string.rest_certificate_issue), loading = saving, onClick = {
                attempted = true
                if (count != null && errors.isEmpty()) onIssue(cert)
            })
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
}
