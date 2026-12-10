package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.cie10.Cie10
import com.luminesway.infinityclinic.cie10.Diagnosis
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.diagnosis_no_results
import com.luminesway.infinityclinic.resources.diagnosis_search_label
import org.jetbrains.compose.resources.stringResource

private const val MAX_RESULTS = 8

/**
 * A search field for CIE‑10 diagnoses, with the matches listed under it: the only way to enter a diagnosis code.
 *
 * Use it wherever a diagnosis is recorded (consultation, prescription, sick-leave certificate), so codes always
 * come from [Cie10] and never from free text (R-13). It searches by code prefix ("J06") or by words, ignoring
 * accents. A blank query shows no list; a query with no match shows one line saying so. At most 8 matches show.
 *
 * @param query the text in the field.
 * @param onQueryChange called on every keystroke with the new text.
 * @param onSelect called when a match is clicked. The caller stores the code together with [Cie10.SYSTEM] and
 *   [Cie10.VERSION], and usually clears [query].
 */
@Composable
fun DiagnosisPicker(
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (Diagnosis) -> Unit,
    modifier: Modifier = Modifier,
) {
    val matches = remember(query) { Cie10.search(query, MAX_RESULTS) }
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(Res.string.diagnosis_search_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (query.isNotBlank() && matches.isEmpty()) {
            Text(
                stringResource(Res.string.diagnosis_no_results, query.trim()),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        matches.forEach { diagnosis ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(diagnosis) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    diagnosis.code,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                    modifier = Modifier.width(56.dp),
                )
                Text(diagnosis.title, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            }
        }
    }
}

@Preview
@Composable
private fun DiagnosisPickerPreview() {
    var query by remember { mutableStateOf("infeccion") }
    MaterialTheme { DiagnosisPicker(query, { query = it }, onSelect = { query = "" }) }
}
