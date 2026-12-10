package com.luminesway.infinityclinic.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview

/**
 * The title of a dialog: `headlineSmall`, as Material sets dialog titles, and read out as a heading.
 *
 * Use it in every `AlertDialog`'s `title` slot and in hand-built dialogs ([StepDialog]); [ConfirmDialog] already
 * uses it. Screen-reader users jump by headings, so a plain `Text` would leave the dialog without one.
 */
@Composable
fun DialogTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
}

@Preview
@Composable
private fun DialogTitlePreview() = MaterialTheme {
    DialogTitle("¿Eliminar paciente?")
}
