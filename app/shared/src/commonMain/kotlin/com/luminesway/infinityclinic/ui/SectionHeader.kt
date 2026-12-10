package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_back
import com.luminesway.infinityclinic.resources.action_edit
import com.luminesway.infinityclinic.resources.ic_chevron_left
import com.luminesway.infinityclinic.resources.option_personal_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The top row of a patient record section: «Back», the section's title and its main action at the end.
 *
 * Use it for every screen that replaces the patient overview (history, personal data, prescriptions…), so the way
 * back always sits where the eye starts.
 *
 * @param onBack called from the back arrow; returns to the patient overview.
 * @param action the section's one main action (usually a [Button]); leave it empty when there is none.
 */
@Composable
fun SectionHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, action: @Composable RowScope.() -> Unit = {}) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(painterResource(Res.drawable.ic_chevron_left), stringResource(Res.string.action_back))
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        action()
    }
}

@Preview
@Composable
private fun SectionHeaderPreview() {
    MaterialTheme {
        SectionHeader(stringResource(Res.string.option_personal_title), onBack = {}) {
            Button(onClick = {}) { Text(stringResource(Res.string.action_edit)) }
        }
    }
}
