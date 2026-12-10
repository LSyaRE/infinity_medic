package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.new_patient_phone
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * One read-only field of a record: a small muted label above its value.
 *
 * Use it wherever saved data is shown, not edited (a consultation's details, the patient's personal data and
 * clinical baseline). Nothing is drawn when [value] is null or blank, so optional fields simply drop out.
 */
@Composable
fun LabeledValue(label: StringResource, value: String?, modifier: Modifier = Modifier) =
    LabeledValue(stringResource(label), value, modifier)

/** [LabeledValue] with a label already resolved ([ReviewStep] drops the form's «*»). */
@Composable
fun LabeledValue(label: String, value: String?, modifier: Modifier = Modifier) {
    if (value.isNullOrBlank()) return
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Preview
@Composable
private fun LabeledValuePreview() {
    MaterialTheme { LabeledValue(Res.string.new_patient_phone, "0999999999") }
}
