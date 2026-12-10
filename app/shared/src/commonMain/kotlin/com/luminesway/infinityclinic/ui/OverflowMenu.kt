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

/**
 * One option of an [OverflowMenu]. [destructive] ones (delete, remove) go in the error color. Options with different
 * [group]s get a divider between them, so a long menu reads as a few short ones (keep the destructive group last).
 */
class MenuAction(val label: StringResource, val destructive: Boolean = false, val group: Int = 0, val onClick: () -> Unit)

/**
 * The ⋮ button of a row or header: its options in a menu instead of a row of buttons. Nothing is drawn
 * when there are no options, so rows without any line up on their content. A divider separates options of
 * different [MenuAction.group]s.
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
            actions.forEachIndexed { i, action ->
                if (i > 0 && actions[i - 1].group != action.group) HorizontalDivider()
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
