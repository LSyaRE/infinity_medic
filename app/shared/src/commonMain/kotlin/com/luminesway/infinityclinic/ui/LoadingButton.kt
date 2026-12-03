package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A filled button that shows a small spinner in place of its label while its work runs.
 *
 * Use it for actions that wait on the server (save, sign in, add). The button is disabled while
 * [loading], so a second tap can't send the request twice, and keeps its size because the spinner
 * takes the label's place. The spinner uses the button's content color, so it reads on any [colors].
 *
 * @param text the label shown when not loading.
 * @param loading true while the action runs: shows the spinner and blocks clicks.
 * @param enabled false when the action isn't possible yet (empty form, nothing changed).
 * @param colors pass error colors for destructive actions, like closing the account.
 */
@Composable
fun LoadingButton(
    text: String,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
) {
    Button(onClick = onClick, enabled = enabled && !loading, colors = colors, modifier = modifier) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
        else Text(text)
    }
}
