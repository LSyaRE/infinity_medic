package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.patients.PatientSummary
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.ic_chevron_right
import com.luminesway.infinityclinic.resources.nav_patients
import com.luminesway.infinityclinic.resources.patient_meta
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Who the open record belongs to, on top of the patient overview and of each of its sections: the «Pacientes ›»
 * breadcrumb back to the list, initials avatar, name, «Doc. · edad · sucursal» and, for the health chain, an
 * [AllergyStrip].
 *
 * It replaces the page title while a patient is open, so whoever is writing always sees who it is for; it stays put
 * while the section below scrolls. R-08: a catastrophic patient is named by document
 * ([PatientSummary.displayLabel]) until [nameShown]. R-21: without [showClinical] nothing clinical is drawn, not even
 * «Alergias no registradas».
 *
 * @param nameShown the full name was revealed (and logged, R-22) for this record.
 * @param showClinical the viewer is in the health chain (`StaffType.seesClinical`).
 * @param onOpenList called from the «Pacientes» breadcrumb; goes back to the patients list.
 * @param actions controls at the end of the name row: the page's one main action (≥600dp) and, on the overview, ⋮ and ✕.
 */
@Composable
fun PatientBand(
    patient: PatientSummary,
    nameShown: Boolean,
    showClinical: Boolean,
    onOpenList: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        // The button's own padding is pulled back so the word lines up with the name below.
        TextButton(onClick = onOpenList, modifier = Modifier.offset(x = (-12).dp)) {
            Text(stringResource(Res.string.nav_patients))
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(Res.drawable.ic_chevron_right), contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text(patient.initials, style = MaterialTheme.typography.titleSmall, color = colors.onPrimary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (nameShown) patient.fullName else patient.displayLabel, style = MaterialTheme.typography.headlineSmall)
                Text(
                    listOfNotNull(stringResource(Res.string.patient_meta, patient.document, patient.age), patient.branchName).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
            actions()
        }
        if (showClinical) AllergyStrip(patient.allergies, patient.noKnownAllergies, Modifier.padding(top = 12.dp))
    }
}

@Preview
@Composable
private fun PatientBandPreview() {
    MaterialTheme {
        PatientBand(
            PatientSummary("Mora", "Lucía", "0912345678", LocalDate(1990, 4, 2), allergies = "Penicilina", branchName = "Centro"),
            nameShown = false, showClinical = true, onOpenList = {},
        )
    }
}
