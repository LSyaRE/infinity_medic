package com.luminesway.infinityclinic.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.consultation_transcribed
import org.jetbrains.compose.resources.stringResource

/**
 * A checkbox with its label beside it, for a yes/no option inside a form.
 *
 * The whole line is one target: a click on the label toggles it too, and screen readers read it as one checkbox.
 * Use [SettingRow] instead for an action on a settings page.
 *
 * @param onCheckedChange called with the new value when the line is clicked.
 */
@Composable
fun CheckboxRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier) {
    Row(
        modifier.focusRing(MaterialTheme.shapes.small).clip(MaterialTheme.shapes.small)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onCheckedChange).padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, Modifier.padding(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Preview
@Composable
private fun CheckboxRowPreview() {
    MaterialTheme { CheckboxRow(true, {}, stringResource(Res.string.consultation_transcribed)) }
}
