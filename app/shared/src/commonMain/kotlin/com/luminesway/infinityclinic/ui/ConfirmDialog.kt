package com.luminesway.infinityclinic.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_cancel
import org.jetbrains.compose.resources.stringResource

/**
 * Asks before a destructive step: delete, remove, discard changes. The confirm button is in the error color.
 *
 * Use it only for a yes/no question. A confirmation that needs input (like the password to close
 * the account) is its own dialog. Neither button closes the dialog on its own: the caller hides it.
 *
 * @param title the question, naming what is affected ("Remove ana@mail.com?").
 * @param body what happens next, such as whether it can be undone.
 * @param confirmLabel the destructive verb ("Delete", "Discard"), never a plain "OK".
 * @param onConfirm runs when the destructive button is pressed.
 * @param onDismiss runs on the dismiss button, a tap outside or Back.
 * @param dismissLabel the safe way out; "Cancel" unless something clearer fits ("Keep editing").
 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = stringResource(Res.string.action_cancel),
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}
