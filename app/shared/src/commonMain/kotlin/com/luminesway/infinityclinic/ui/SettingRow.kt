package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.account_delete
import com.luminesway.infinityclinic.resources.profile_delete_hint
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A labelled line of a settings-like section: what it is and what it does on the left, its control at the end.
 *
 * Use it for one-off actions on a page (change the password, close the account, export the clinic's data), not for
 * form fields: those are text fields with their own label.
 *
 * @param label what the line is about; drawn in the error color when [destructive].
 * @param hint one line saying what the action does or what it affects.
 * @param value the current value, shown between [label] and [hint], if the line has one.
 * @param destructive whether the action erases or closes something.
 * @param action the control at the end, usually an outlined button; may be empty for a line that only informs.
 */
@Composable
fun SettingRow(
    label: StringResource,
    hint: StringResource,
    modifier: Modifier = Modifier,
    value: String? = null,
    destructive: Boolean = false,
    action: @Composable () -> Unit,
) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(label), style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        action()
    }
}

@Preview
@Composable
private fun SettingRowPreview() {
    MaterialTheme {
        SettingRow(Res.string.account_delete, Res.string.profile_delete_hint, destructive = true) {
            OutlinedButton(onClick = {}, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(Res.string.account_delete))
            }
        }
    }
}
