package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ui.MenuAction
import com.luminesway.infinityclinic.ui.OverflowMenu
import com.luminesway.infinityclinic.ui.PaginationBar
import com.luminesway.infinityclinic.ui.rememberPagination
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.stringResource

private val DocumentColumn = 140.dp
private val AgeColumn = 64.dp
private val MenuColumn = 48.dp

// ponytail: fixed page size; add a rows-per-page selector if users ask for one.
const val PATIENTS_PAGE_SIZE = 20


/**
 * Paged patients table. Wide: name | document | age | ⋮. Narrow: the document moves under the name.
 * [canDelete]: whether the row's ⋮ offers "Eliminar paciente" (patients of the active clinic, not shared ones).
 */
@Composable
fun PatientsTable(
    patients: List<PatientSummary>,
    onPatientClick: (PatientSummary) -> Unit,
    canDelete: (PatientSummary) -> Boolean,
    onDelete: (PatientSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val pagination = rememberPagination(patients, PATIENTS_PAGE_SIZE)

    if (patients.isEmpty()) {
        Box(modifier.fillMaxSize().padding(bottom = 96.dp), contentAlignment = Alignment.Center) { EmptyPatients() }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 96.dp)) {
        val wide = maxWidth >= 560.dp
        Surface(
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    HeaderCell(stringResource(Res.string.table_name), Modifier.weight(1f))
                    if (wide) HeaderCell(stringResource(Res.string.table_document), Modifier.width(DocumentColumn))
                    HeaderCell(stringResource(Res.string.table_age), Modifier.width(AgeColumn), TextAlign.End)
                    Spacer(Modifier.width(MenuColumn))
                }
                HorizontalDivider(color = colors.outlineVariant)
                pagination.pageItems.forEachIndexed { index, patient ->
                    if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                    PatientRow(
                        patient, wide, onClick = { onPatientClick(patient) },
                        actions = if (canDelete(patient)) listOf(MenuAction(Res.string.patient_delete, destructive = true) { onDelete(patient) }) else emptyList(),
                    )
                }
                PaginationBar(pagination)
            }
        }
    }
}

@Composable
private fun PatientRow(patient: PatientSummary, wide: Boolean, onClick: () -> Unit, actions: List<MenuAction>) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).background(colors.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(patient.initials, style = MaterialTheme.typography.labelMedium, color = colors.onPrimaryContainer)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(patient.displayLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // The branch that registered it; narrow screens put the document in the same line.
                val secondary = listOfNotNull(patient.document.takeIf { !wide }, patient.branchName).joinToString(" · ")
                if (secondary.isNotEmpty()) {
                    Text(secondary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (wide) {
            Text(
                patient.document,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.width(DocumentColumn),
            )
        }
        Text(
            patient.age.toString(),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.width(AgeColumn),
        )
        // Fixed slot, so ages line up whether or not the row has options (shared patients don't).
        Box(Modifier.width(MenuColumn), contentAlignment = Alignment.Center) { OverflowMenu(actions) }
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        modifier = modifier,
    )
}
