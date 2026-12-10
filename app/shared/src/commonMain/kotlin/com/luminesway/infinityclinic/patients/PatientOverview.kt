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
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Sections of a patient's record; each one opens its own screen ([APPOINTMENTS] once F8 lands).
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
 * Selected patient: identity header plus one button per record section.
 * Without [showClinical] (R-21: reception and administration) the clinical sections aren't offered.
 * [onEdit], [onDownloadPdf] (R-40), [onExport] (R-41), [onToggleCatastrophic], [onEraseContact] and [onDelete] go in the ⋮
 * menu; null leaves the option out.
 *
 * R-08: a catastrophic patient is headed by document ([PatientSummary.displayLabel]); the name only shows once
 * [nameShown], after the caller logged [onShowName] (R-22).
 *
 * @param onShowName called from the «Show name» button, offered while a catastrophic patient's name is hidden.
 * @param onToggleCatastrophic marks or unmarks the catastrophic disease; null for staff outside the health chain (R-21).
 * @param onEraseContact the «Data erasure request» option (R-32), called before any confirmation; null for all but the administrator.
 * @param onShowVersions opens the change history (R-12, [PatientVersionsDialog]) from the ⋮ menu.
 * @param onEdit the «Edit» option, which opens [NewPatientDialog] on this patient; null where the patient can't be
 * edited from here (a sharing clinic's).
 */
@Composable
fun PatientOverview(
    patient: PatientSummary,
    onSectionClick: (PatientSection) -> Unit,
    onClose: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null,
    showClinical: Boolean = true,
    onDownloadPdf: (() -> Unit)? = null,
    nameShown: Boolean = false,
    onShowName: (() -> Unit)? = null,
    onToggleCatastrophic: (() -> Unit)? = null,
    onEraseContact: (() -> Unit)? = null,
    onShowVersions: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        PatientHeader(patient, onClose, onDelete, onExport, onDownloadPdf, nameShown, onShowName, onToggleCatastrophic, onEraseContact, onShowVersions, onEdit)
        Spacer(Modifier.height(24.dp))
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

@Composable
private fun PatientHeader(
    patient: PatientSummary,
    onClose: () -> Unit,
    onDelete: (() -> Unit)?,
    onExport: (() -> Unit)?,
    onDownloadPdf: (() -> Unit)?,
    nameShown: Boolean,
    onShowName: (() -> Unit)?,
    onToggleCatastrophic: (() -> Unit)?,
    onEraseContact: (() -> Unit)?,
    onShowVersions: (() -> Unit)?,
    onEdit: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
            Text(patient.initials, style = MaterialTheme.typography.titleMedium, color = colors.onPrimary)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(if (nameShown) patient.fullName else patient.displayLabel, style = MaterialTheme.typography.headlineSmall)
            if (patient.catastrophic) {
                Text(stringResource(Res.string.patient_catastrophic), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                if (!nameShown && onShowName != null) {
                    TextButton(onClick = onShowName) { Text(stringResource(Res.string.patient_show_name)) }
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
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(Res.string.patient_meta, patient.document, patient.age),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            patient.branchName?.let {
                Text(
                    stringResource(Res.string.patient_branch, it),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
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
        }
        OverflowMenu(
            listOfNotNull(
                onEdit?.let { MenuAction(Res.string.action_edit, onClick = it) },
                onDownloadPdf?.let { MenuAction(Res.string.patient_download_pdf, onClick = it) },
                onExport?.let { MenuAction(Res.string.patient_export, onClick = it) },
                onShowVersions?.let { MenuAction(Res.string.patient_versions, onClick = it) },
                onToggleCatastrophic?.let {
                    MenuAction(if (patient.catastrophic) Res.string.patient_unmark_catastrophic else Res.string.patient_mark_catastrophic, onClick = it)
                },
                onEraseContact?.let { MenuAction(Res.string.patient_erase_contact, destructive = true, onClick = it) },
                onDelete?.let { MenuAction(Res.string.patient_delete, destructive = true, onClick = it) },
            ),
        )
        IconButton(onClick = onClose) {
            Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.patient_close))
        }
    }
}

@Composable
private fun SectionButton(section: PatientSection, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = modifier,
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
