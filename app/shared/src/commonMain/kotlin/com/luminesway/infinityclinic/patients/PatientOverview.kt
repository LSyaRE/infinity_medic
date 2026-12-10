package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.clickableRow
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Sections of a patient's record; each one opens its own screen.
 * [clinical] ones are only for the health chain (R-21).
 */
enum class PatientSection(val title: StringResource, val description: StringResource, val icon: DrawableResource, val clinical: Boolean) {
    PERSONAL(Res.string.option_personal_title, Res.string.option_personal_desc, Res.drawable.ic_person, false),
    HISTORY(Res.string.option_history_title, Res.string.option_history_desc, Res.drawable.ic_description, true),
    APPOINTMENTS(Res.string.option_appointments_title, Res.string.option_appointments_desc, Res.drawable.ic_event, false),
    PRESCRIPTIONS(Res.string.option_prescriptions_title, Res.string.option_prescriptions_desc, Res.drawable.ic_pharmacy, true),
    EXAMS(Res.string.option_exams_title, Res.string.option_exams_desc, Res.drawable.ic_science, true),
    ALLERGIES(Res.string.option_allergies_title, Res.string.option_allergies_desc, Res.drawable.ic_warning, true),
}

/** The sections offered to someone who does ([showClinical]) or doesn't see clinical data (R-21), in display order. */
fun visibleSections(showClinical: Boolean): List<PatientSection> = PatientSection.entries.filter { showClinical || !it.clinical }

/**
 * Selected patient, under its [com.luminesway.infinityclinic.ui.PatientBand]: what needs fixing in the record, then one
 * button per record section. Without [showClinical] (R-21: reception and administration) the clinical sections and the
 * catastrophic-disease note aren't shown; R-08 still applies to them through the band (document instead of name).
 *
 * @param onShowName called from the «Show name» button, offered while a catastrophic patient's name is hidden; the
 *   caller logs it (R-22) and then passes [nameShown].
 */
@Composable
fun PatientOverview(
    patient: PatientSummary,
    onSectionClick: (PatientSection) -> Unit,
    modifier: Modifier = Modifier,
    showClinical: Boolean = true,
    nameShown: Boolean = false,
    onShowName: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 16.dp, bottom = 96.dp)) {
        if (patient.catastrophic) {
            // R-21: that the patient has a catastrophic disease is clinical data.
            if (showClinical) Text(stringResource(Res.string.patient_catastrophic), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (!nameShown && onShowName != null) {
                TextButton(onClick = onShowName, modifier = Modifier.offset(x = (-12).dp)) { Text(stringResource(Res.string.patient_show_name)) }
            }
        }
        // R-01: a name from before surnames were separate, still whole in the first name.
        if (patient.nameNeedsReview) {
            Text(stringResource(Res.string.patient_name_needs_review), style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        // R-02: from before document types, and not a valid cédula, so no type could be assumed.
        if (patient.documentType == null) {
            Text(stringResource(Res.string.patient_document_type_missing), style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        // R-06: a minor or legally incapable patient without (all of) their representative, e.g. from before R-06.
        if (patient.missingRepresentative(today())) {
            Text(stringResource(Res.string.patient_representative_missing), style = MaterialTheme.typography.bodyMedium, color = colors.error)
        }
        // R-06: who signs for the patient.
        val representative = listOfNotNull(
            patient.representativeName, patient.representativeRelation?.let { "($it)" }, patient.representativeDocument, patient.representativePhone,
        )
        if (representative.isNotEmpty()) {
            Text(
                stringResource(Res.string.patient_representative, representative.joinToString(" · ")),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
        BoxWithConstraints {
            val columns = when {
                maxWidth >= 720.dp -> 3
                maxWidth >= 440.dp -> 2
                else -> 1
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                visibleSections(showClinical).chunked(columns).forEach { row ->
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { section ->
                            SectionButton(section, { onSectionClick(section) }, Modifier.weight(1f).fillMaxHeight())
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/**
 * The ⋮ of the open patient, at the end of its band on the overview. Each option is left out when its callback is null.
 *
 * @param onEdit opens [NewPatientDialog] on this patient; null where it can't be edited from here (a sharing clinic's).
 * @param onDownloadPdf the clinical history as PDF (R-40); null outside the health chain (R-21).
 * @param onExport the patient's data as a file (R-41); null outside the health chain.
 * @param onShowVersions opens the change history (R-12, [PatientVersionsDialog]).
 * @param onToggleCatastrophic marks or unmarks the catastrophic disease (R-08); null outside the health chain (R-21).
 * @param onEraseContact the «Data erasure request» option (R-32), called before any confirmation; null for all but the administrator.
 * @param onDelete the logical delete, confirmed by the caller (R-30).
 */
@Composable
fun PatientMenu(
    patient: PatientSummary,
    onEdit: (() -> Unit)?,
    onDownloadPdf: (() -> Unit)?,
    onExport: (() -> Unit)?,
    onShowVersions: (() -> Unit)?,
    onToggleCatastrophic: (() -> Unit)?,
    onEraseContact: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // D4: documents · the record's data · destructive last, a divider between groups.
    OverflowMenu(
        listOfNotNull(
            onDownloadPdf?.let { MenuAction(Res.string.patient_download_pdf, onClick = it) },
            onExport?.let { MenuAction(Res.string.patient_export, onClick = it) },
            onEdit?.let { MenuAction(Res.string.action_edit, group = 1, onClick = it) },
            onShowVersions?.let { MenuAction(Res.string.patient_versions, group = 1, onClick = it) },
            onToggleCatastrophic?.let {
                MenuAction(if (patient.catastrophic) Res.string.patient_unmark_catastrophic else Res.string.patient_mark_catastrophic, group = 1, onClick = it)
            },
            onEraseContact?.let { MenuAction(Res.string.patient_erase_contact, destructive = true, group = 2, onClick = it) },
            onDelete?.let { MenuAction(Res.string.patient_delete, destructive = true, group = 2, onClick = it) },
        ),
        modifier,
    )
}

@Composable
private fun SectionButton(section: PatientSection, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier.clickableRow(onClick, shape = MaterialTheme.shapes.large),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(40.dp).background(colors.primaryContainer, MaterialTheme.shapes.medium),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(section.icon), null, Modifier.size(22.dp), tint = colors.onPrimaryContainer)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(stringResource(section.title), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    stringResource(section.description),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}
