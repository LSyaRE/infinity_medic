package com.luminesway.infinityclinic.patients

import com.luminesway.infinityclinic.ui.DialogTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.sync.PATIENT_FIELDS
import com.luminesway.infinityclinic.sync.displayTime
import com.luminesway.infinityclinic.sync.displayValue
import com.luminesway.infinityclinic.sync.fieldLabel
import com.luminesway.infinityclinic.resources.*
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import org.jetbrains.compose.resources.stringResource

/** R-14: the fields versioned apart, as clinical data. */
private val CLINICAL_FIELDS = setOf("bloodType", "allergies", "noKnownAllergies", "conditions", "medications", "catastrophic")
private val NAME_FIELDS = setOf("firstSurname", "secondSurname", "firstName", "middleName")
private val json = Json { encodeDefaults = true }

/** A field a version changed: its value in that version and in the one that replaced it. */
internal data class FieldChange(val field: String, val before: JsonElement, val after: JsonElement)

/**
 * The fields each of [versions] (newest first) changed: compared with the next newer version of the same kind,
 * identification or clinical (R-14), or with [current] for the newest. Name fields are left out with [hideName]
 * (R-08: a catastrophic patient whose name wasn't revealed).
 */
internal fun versionChanges(versions: List<PatientVersion>, current: PatientSummary, hideName: Boolean): List<Pair<PatientVersion, List<FieldChange>>> {
    fun fields(p: PatientSummary) = json.encodeToJsonElement(PatientSummary.serializer(), p).jsonObject
    val newer = mutableMapOf(false to fields(current), true to fields(current))
    return versions.map { v ->
        val before = fields(v.data)
        val after = newer.getValue(v.clinical)
        newer[v.clinical] = before
        val shown = PATIENT_FIELDS.filter { (it in CLINICAL_FIELDS) == v.clinical && !(hideName && it in NAME_FIELDS) }
        v to shown.mapNotNull { f ->
            val b = before[f] ?: JsonNull
            val a = after[f] ?: JsonNull
            if (a == b) null else FieldChange(f, b, a)
        }
    }
}

/**
 * R-12: the patient's change history, opened from the record's ⋮ menu: per replaced version, newest first, who
 * replaced it and when (R-11), and only the fields that changed (before → after).
 *
 * [versions] come from [PatientApi.versions], already without the clinical ones for staff who don't see them (R-21).
 *
 * @param current the live patient, what the newest version was replaced by.
 * @param nameShown whether a catastrophic patient's name was revealed (R-08); until then name changes aren't shown.
 * @param onDismiss called from «Close» or outside the dialog.
 */
@Composable
fun PatientVersionsDialog(
    versions: List<PatientVersion>,
    current: PatientSummary,
    nameShown: Boolean,
    onDismiss: () -> Unit,
) {
    val changes = remember(versions, current, nameShown) { versionChanges(versions, current, hideName = current.catastrophic && !nameShown) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { DialogTitle(stringResource(Res.string.patient_versions)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (changes.isEmpty()) Text(stringResource(Res.string.patient_versions_empty))
                for ((version, fields) in changes) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(Res.string.patient_versions_by, displayTime(version.replacedAt), version.replacedBy),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        // A10 (R-11): a synced edit shows its author's time above and here when it really arrived.
                        val received = version.receivedAt
                        if (version.viaSync && received != null) {
                            Text(
                                stringResource(Res.string.patient_version_synced, displayTime(received)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (fields.isEmpty()) {
                            Text(
                                stringResource(Res.string.patient_versions_no_visible_changes),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        for (change in fields) {
                            Text(stringResource(fieldLabel(change.field)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                stringResource(Res.string.patient_versions_change, displayValue(change.field, change.before), displayValue(change.field, change.after)),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}

@Preview
@Composable
private fun PatientVersionsDialogPreview() {
    val current = PatientSummary(firstSurname = "Torres", firstName = "Ana", document = "1700000001", birthDate = LocalDate(1990, 1, 1), phone = "0999999999")
    MaterialTheme {
        PatientVersionsDialog(
            listOf(PatientVersion(1, current.copy(phone = null), "medico@clinica.com", 1_764_000_000_000)),
            current, nameShown = false, onDismiss = {},
        )
    }
}
