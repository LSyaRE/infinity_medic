package com.luminesway.infinityclinic.patients

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.luminesway.infinityclinic.ui.EmptyState
import com.luminesway.infinityclinic.resources.*

/** "No patients yet" empty state. Public so it can be placed on other screens. */
@Composable
fun EmptyPatients(modifier: Modifier = Modifier) =
    EmptyState(Res.drawable.ic_person_add, Res.string.patients_empty_title, Res.string.patients_empty_body, modifier)

/** Dashboard before a patient is picked: the record buttons appear here once one is selected. */
@Composable
fun NoPatientSelected(modifier: Modifier = Modifier) =
    EmptyState(Res.drawable.ic_search, Res.string.dashboard_empty_title, Res.string.dashboard_empty_body, modifier)
