package com.luminesway.infinityclinic.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_back
import com.luminesway.infinityclinic.resources.ic_chevron_left
import com.luminesway.infinityclinic.resources.option_allergies_title
import com.luminesway.infinityclinic.resources.patient_versions
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The top row of a patient record section: «Back», the section's title and its secondary controls at the end.
 *
 * Use it for every screen that replaces the patient overview (history, personal data, prescriptions…), under the
 * [PatientBand], so the way back always sits where the eye starts. Name it like the overview tile that opens it.
 * The section's main action is not here: it is the page's, at the end of the [PatientBand] (or the FAB on phones).
 *
 * @param onBack called from the back arrow; returns to the patient overview.
 * @param action text or outlined buttons for the section's secondary actions; leave it empty when there are none.
 */
@Composable
fun SectionHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, action: @Composable RowScope.() -> Unit = {}) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.action_back))
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
        action()
    }
}

@Preview
@Composable
private fun SectionHeaderPreview() {
    MaterialTheme {
        SectionHeader(stringResource(Res.string.option_allergies_title), onBack = {}) {
            TextButton(onClick = {}) { Text(stringResource(Res.string.patient_versions)) }
        }
    }
}
