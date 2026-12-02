package com.luminesway.infinityclinic.patients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import demo1.app.shared.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val DocumentColumn = 140.dp
private val AgeColumn = 64.dp

/** Patients table. Wide: name | document | age. Narrow: the document moves under the name. */
@Composable
fun PatientsTable(patients: List<PatientSummary>, onPatientClick: (PatientSummary) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxSize().padding(top = 24.dp, bottom = 96.dp)) {
        val wide = maxWidth >= 560.dp
        Surface(
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLowest,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            LazyColumn {
                item {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        HeaderCell(stringResource(Res.string.table_name), Modifier.weight(1f))
                        if (wide) HeaderCell(stringResource(Res.string.table_document), Modifier.width(DocumentColumn))
                        HeaderCell(stringResource(Res.string.table_age), Modifier.width(AgeColumn), TextAlign.End)
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                }
                items(patients, key = { it.document }) { patient ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPatientClick(patient) }.padding(horizontal = 16.dp, vertical = 12.dp),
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
                                Text(patient.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (!wide) {
                                    Text(patient.document, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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
                    }
                    if (patient != patients.last()) HorizontalDivider(color = colors.outlineVariant)
                }
            }
        }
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
