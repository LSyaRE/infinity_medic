package com.luminesway.infinityclinic.ui

import com.luminesway.infinityclinic.shortcutHint
import com.luminesway.infinityclinic.appShortcutHint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.key.*
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.composed
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.stringResource

/** True after Tab or an arrow key, false again on the next pointer press: the ring is for keyboard users only. */
private var keyboardNavigation by mutableStateOf(false)

/** Put once at the root: tracks whether the user is moving with the keyboard or the pointer. */
fun Modifier.trackInputMode(): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.key in NavigationKeys) keyboardNavigation = true
        false
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) keyboardNavigation = false
            }
        }
    }

private val NavigationKeys = setOf(Key.Tab, Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/**
 * A 2dp primary ring while the control has focus and the user is navigating with the keyboard. Material's own focus
 * state layer is too faint to find where Tab went; clicks also move focus, so they must not show it.
 */
fun Modifier.focusRing(shape: Shape = CircleShape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.primary
    onFocusChanged { focused = it.isFocused }
        .then(if (focused && keyboardNavigation) Modifier.border(2.dp, color, shape) else Modifier)
}

/** Plain tooltip on hover / long-press, for icon-only controls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithTooltip(text: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(text) } },
        state = rememberTooltipState(),
        content = content,
    )
}

/** A key cap, e.g. "Ctrl K". */
@Composable
fun KeyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Every keyboard shortcut of the app, opened with "?" / F1 or from the account menu. */
@Composable
fun ShortcutsDialog(onDismiss: () -> Unit) {
    val rows = listOf(
        listOf(shortcutHint("K") ?: "Ctrl K", "/") to Res.string.shortcut_search,
        listOf(appShortcutHint("N") ?: "Ctrl N") to Res.string.patients_create,
        listOf(appShortcutHint("1–9") ?: "Ctrl 1–9") to Res.string.shortcut_switch_clinic,
        listOf(appShortcutHint("S") ?: "Ctrl S") to Res.string.shortcut_save_clinic,
        listOf("?", "F1") to Res.string.shortcut_help,
        listOf("Esc") to Res.string.shortcut_close,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.shortcuts_title)) },
        text = {
            Column(Modifier.widthIn(min = 320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { (keys, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        keys.forEachIndexed { i, key ->
                            if (i > 0) Spacer(Modifier.width(6.dp))
                            KeyHint(key)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}
