package com.luminesway.infinityclinic.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.luminesway.infinityclinic.resources.Res
import com.luminesway.infinityclinic.resources.action_more
import com.luminesway.infinityclinic.resources.ic_more_vert
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** One option of an [OverflowMenu]. [destructive] ones (delete, remove) go in the error color. */
class MenuAction(val label: StringResource, val destructive: Boolean = false, val onClick: () -> Unit)

/**
 * The ⋮ button of a row or header: its options in a menu instead of a row of buttons. Nothing is drawn
 * when there are no options, so rows without any line up on their content.
 */
@Composable
fun OverflowMenu(actions: List<MenuAction>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.action_more)
    Box(modifier) {
        WithTooltip(label) {
            IconButton(onClick = { open = true }, modifier = Modifier.focusRing()) {
                Icon(painterResource(Res.drawable.ic_more_vert), contentDescription = label)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(action.label),
                            color = if (action.destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = { open = false; action.onClick() },
                )
            }
        }
    }
}
