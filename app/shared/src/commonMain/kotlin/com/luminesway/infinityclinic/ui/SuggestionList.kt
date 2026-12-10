package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * The clickable matches listed under a search field, or one line saying nothing matched.
 *
 * Use it under any field that suggests existing entries ([DiagnosisPicker], the medicine in a prescription). The
 * caller does the searching and passes the result; this only draws it.
 * Nothing is drawn while [query] is blank; a non-blank [query] with no [items] shows [noResults] instead.
 *
 * @param items the matches, in display order.
 * @param query the text in the field.
 * @param noResults the line shown when [query] is not blank and [items] is empty.
 * @param onSelect called when a row is clicked.
 * @param row the content of one match, laid out in a [Row].
 */
@Composable
fun <T> SuggestionList(
    items: List<T>,
    query: String,
    noResults: String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable RowScope.(T) -> Unit,
) {
    if (query.isBlank()) return
    Column(modifier.fillMaxWidth()) {
        if (items.isEmpty()) {
            Text(
                noResults,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        items.forEach { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickableRow(onClick = { onSelect(item) })
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                content = { row(item) },
            )
        }
    }
}

@Preview
@Composable
private fun SuggestionListPreview() {
    MaterialTheme {
        SuggestionList(listOf("Amoxicilina", "Amoxicilina + ácido clavulánico"), "amox", "Sin resultados", onSelect = {}) {
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
