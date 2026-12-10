package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.AllergyStrip
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.ui.LabeledValue
import com.luminesway.infinityclinic.ui.SectionHeader
import org.jetbrains.compose.resources.stringResource

/** Whether any of the clinical baseline fields (blood type, allergies or «none known», conditions, medication) is filled in. */
internal fun PatientSummary.hasBaseline(): Boolean =
    noKnownAllergies || listOf(bloodType, allergies, conditions, medications).any { !it.isNullOrBlank() }

/**
 * The «Allergies and history» section of a patient's record: blood type, allergies, chronic conditions and current
 * medication, for the health chain only (R-21). Allergies come first, in the same [AllergyStrip] as everywhere else
 * (patient safety).
 *
 * Edits go through the patient form («Editar», the page's main action, drawn by the caller); the server keeps every
 * replaced version (R-12), shown by [onShowHistory]. Without any of the four fields an [EmptyState] offers to record them.
 *
 * @param onBack back to the patient overview.
 * @param onShowHistory opens the patient's change history ([PatientVersionsDialog]).
 * @param onRecord opens the patient form on its health step, from the empty state; null where the patient can't be
 *   edited from here.
 */
@Composable
fun PatientBaselineScreen(
    patient: PatientSummary,
    onBack: () -> Unit,
    onShowHistory: () -> Unit,
    modifier: Modifier = Modifier,
    onRecord: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        SectionHeader(stringResource(PatientSection.ALLERGIES.title), onBack) {
            TextButton(onClick = onShowHistory) { Text(stringResource(Res.string.patient_versions)) }
        }
        Spacer(Modifier.height(16.dp))
        if (!patient.hasBaseline()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                // The page has no action of its own here: «Registrar» is the empty state's.
                EmptyState(
                    Res.drawable.ic_warning, Res.string.baseline_empty_title,
                    if (onRecord != null) Res.string.baseline_empty_body else Res.string.baseline_empty_body_readonly,
                    action = onRecord?.let { record -> { OutlinedButton(onClick = record) { Text(stringResource(Res.string.baseline_record)) } } },
                )
            }
            return@Column
        }
        AllergyStrip(patient.allergies, patient.noKnownAllergies) // R-43: the same strip as the band and the prescription
        if (listOf(patient.bloodType, patient.conditions, patient.medications).all { it.isNullOrBlank() }) return@Column
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, colors.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LabeledValue(Res.string.new_patient_blood_type, patient.bloodType)
                LabeledValue(Res.string.new_patient_conditions, patient.conditions)
                LabeledValue(Res.string.new_patient_medications, patient.medications)
            }
        }
    }
}
