package com.luminesway.infinityclinic.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_cancel
import org.jetbrains.compose.resources.stringResource

/**
 * Asks before a destructive step: delete, remove, void, discard changes. The confirm button is in the error color.
 *
 * Use it only for a yes/no question. A confirmation that needs input (like the password to close
 * the account) is its own dialog; discarding typed data has [DiscardDialog]. Neither button closes the dialog on its
 * own: the caller hides it.
 *
 * With [loading] (the confirmed step waits on the server, like voiding a prescription) the confirm shows a spinner
 * in its label's place, as [LoadingButton] does, both buttons are disabled and Esc or a click outside do nothing, so
 * it can't be sent twice or left half done. A failure stays in the dialog as [error], above the buttons.
 *
 * @param title the question, naming what is affected ("Remove ana@mail.com?").
 * @param body what happens next, such as whether it can be undone.
 * @param confirmLabel the destructive verb ("Delete", "Discard"), never a plain "OK".
 * @param onConfirm runs when the destructive button is pressed.
 * @param onDismiss runs on the dismiss button, a tap outside or Back (not while [loading]).
 * @param dismissLabel the safe way out; "Cancel" unless something clearer fits ("Keep editing").
 * @param loading true while the confirmed step runs.
 * @param error why the confirmed step failed, shown with [DialogError]; null for none.
 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = stringResource(Res.string.action_cancel),
    loading: Boolean = false,
    error: String? = null,
) {
    AlertDialog(
        onDismissRequest = { if (!loading) onDismiss() },
        title = { Text(title, Modifier.semantics { heading() }) },
        text = {
            Column {
                Text(body)
                if (error != null) {
                    Spacer(Modifier.height(16.dp))
                    DialogError(error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !loading,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
                else Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !loading) { Text(dismissLabel) } },
    )
}
