package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * One headline number with its label: a count or a rate of the dashboard (F10), in an outlined card.
 *
 * Use it for a figure that reads on its own, without a chart; put several in a row or a grid. A trend or a
 * comparison over days is a chart, not a row of tiles.
 *
 * The screen reader reads it as one item, "label: value, supporting". The value comes formatted by the caller:
 * «—» means there is no data (e.g. a no-show rate with nothing finished), never 0.
 *
 * @param value the figure, already formatted ("12", "25 %", "—").
 * @param supporting a short line under the value (the range or what it counts); nothing is drawn when null.
 */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, supporting: String? = null) {
    OutlinedCard(
        modifier.clearAndSetSemantics { contentDescription = listOfNotNull("$label: $value", supporting).joinToString(", ") },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Preview
@Composable
private fun StatTilePreview() {
    MaterialTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("Citas", "48", Modifier.weight(1f), supporting = "Últimos 30 días")
            StatTile("Inasistencia", "—", Modifier.weight(1f))
        }
    }
}
