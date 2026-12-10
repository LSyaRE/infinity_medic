package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/**
 * Makes a whole row (a list item, a search result, a tile) one button: at least 48dp tall, read as a button, with the
 * keyboard [focusRing] drawn in [shape] and the ripple clipped to it.
 *
 * Use it instead of a bare `clickable` on any row that opens or picks something, so every list answers the keyboard
 * and screen readers the same way. Put it before the row's padding, so the padding is part of the target.
 *
 * @param onClick called when the row is clicked, tapped or activated with Enter/Space.
 * @param onClickLabel what activating it does, for screen readers («Editar»); null lets them say only «button».
 * @param shape the row's outline: `RectangleShape` for rows inside an outlined list, the row's rounded shape otherwise.
 * @param enabled false keeps the row in place but not clickable (a fold held open by an error).
 * @param selected null for a plain row; true/false for an option in a list with a current one (the open patient, the
 *   highlighted search result): screen readers then say whether it is the selected one. It doesn't draw anything:
 *   the caller colors the selected row.
 */
fun Modifier.clickableRow(
    onClick: () -> Unit,
    onClickLabel: String? = null,
    shape: Shape = RectangleShape,
    enabled: Boolean = true,
    selected: Boolean? = null,
): Modifier = heightIn(min = 48.dp)
    .focusRing(shape)
    .clip(shape)
    .clickable(enabled = enabled, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
    .then(if (selected != null) Modifier.semantics { this.selected = selected } else Modifier)

@Preview
@Composable
private fun ClickableRowPreview() {
    MaterialTheme {
        Row(Modifier.fillMaxWidth().clickableRow(onClick = {}, shape = MaterialTheme.shapes.medium).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text("Mora Lucía")
        }
    }
}
