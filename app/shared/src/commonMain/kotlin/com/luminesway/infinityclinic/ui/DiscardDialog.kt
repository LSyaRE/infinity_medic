package com.luminesway.infinityclinic.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_discard
import com.luminesway.infinityclinic.resources.action_keep_editing
import com.luminesway.infinityclinic.resources.discard_body
import com.luminesway.infinityclinic.resources.prescription_discard_title
import org.jetbrains.compose.resources.stringResource

/**
 * «¿Descartar …?» before a form with typed data closes: «Descartar» in the error color, «Seguir editando» beside it.
 *
 * Every way out of a form dialog (Cancelar, Esc, a click outside) asks this when something was typed, and closes at
 * once when nothing was. It is a [ConfirmDialog] with the discard words fixed, so every form asks the same way.
 *
 * @param title names what is dropped («¿Descartar la receta?», «¿Descartar los cambios?»).
 * @param onKeepEditing closes this question only; the form stays as it was.
 * @param onDiscard closes the form, dropping what was typed.
 * @param body what is lost; «Se perderá lo que escribiste.» unless something more precise fits.
 */
@Composable
fun DiscardDialog(
    title: String,
    onKeepEditing: () -> Unit,
    onDiscard: () -> Unit,
    body: String = stringResource(Res.string.discard_body),
) {
    ConfirmDialog(
        title = title,
        body = body,
        confirmLabel = stringResource(Res.string.action_discard),
        dismissLabel = stringResource(Res.string.action_keep_editing),
        onDismiss = onKeepEditing,
        onConfirm = onDiscard,
    )
}

@Preview
@Composable
private fun DiscardDialogPreview() {
    MaterialTheme { DiscardDialog(stringResource(Res.string.prescription_discard_title), onKeepEditing = {}, onDiscard = {}) }
}
