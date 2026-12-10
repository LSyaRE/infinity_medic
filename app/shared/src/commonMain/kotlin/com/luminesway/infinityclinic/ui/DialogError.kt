package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.ic_warning
import com.luminesway.infinityclinic.resources.save_failed_offline
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * Why saving failed, inside the open dialog right above its buttons: a warning icon and the text in the error color,
 * announced by screen readers when it appears.
 *
 * Use it for the save errors of a form or confirm dialog (`save_failed_offline`, `save_rejected` or a specific
 * refusal), so the message isn't a snackbar hidden behind the scrim. [StepDialog] and [ConfirmDialog] draw it
 * themselves through their `error`; a field's own error stays under the field. Outside dialogs it is also the
 * one-line load error beside a «Reintentar» (documents of Historia clínica that failed to load, H8).
 *
 * Nothing is drawn, and no space is kept, while [text] is null: dialogs without an error keep their buttons where
 * they were, and an error pushes them down once, by one line.
 */
@Composable
fun DialogError(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    val color = MaterialTheme.colorScheme.error
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(Res.drawable.ic_warning), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Preview
@Composable
private fun DialogErrorPreview() {
    MaterialTheme { DialogError(stringResource(Res.string.save_failed_offline)) }
}
