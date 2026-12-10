package com.luminesway.infinityclinic.settings

import kotlin.math.roundToInt
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.ui.focusRing
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.stringResource

/** Quick picks, each with the name a screen reader says instead of its hex code. */
private val Presets = listOf(
    0xFF0F6E6A to Res.string.color_teal, 0xFF1F5FAF to Res.string.color_blue, 0xFF4F46E5 to Res.string.color_indigo,
    0xFF7B3FA0 to Res.string.color_purple, 0xFFB4235A to Res.string.color_raspberry, 0xFFC2410C to Res.string.color_orange,
    0xFF2E7D32 to Res.string.color_green, 0xFF475569 to Res.string.color_slate,
).map { (argb, name) -> Color(argb) to name }

/**
 * Any color: a saturation/brightness square, a hue bar, a hex field (the keyboard path) and quick presets.
 * Reports every change; the caller decides what to do with it.
 *
 * Screen readers hear the square's saturation and brightness and can set the hue bar and the saturation like sliders;
 * the keyboard moves both with the arrow keys (1 step, 10 with Shift). Presets are picked as
 * radio buttons named by color («Azul»), never by hex. The hue bar and presets are 48dp targets.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPicker(color: Color, onColorChange: (Color) -> Unit, modifier: Modifier = Modifier) {
    // Kept as HSV so the hue survives dragging to white or black, where RGB would forget it.
    var hsv by remember { mutableStateOf(color.toHsv()) }
    LaunchedEffect(color) { if (hsv.toColor().toHex() != color.toHex()) hsv = color.toHsv() }
    val update by rememberUpdatedState { next: Hsv -> hsv = next; onColorChange(next.toColor()) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val pure = Color.hsv(hsv.h, 1f, 1f)
        val svLabel = stringResource(Res.string.color_sv_label)
        val svState = stringResource(Res.string.color_sv_state, (hsv.s * 100).roundToInt(), (hsv.v * 100).roundToInt())
        val hueLabel = stringResource(Res.string.color_hue_label)
        val hueState = stringResource(Res.string.color_hue_state, hsv.h.roundToInt())
        Box(
            Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium)
                .background(Brush.horizontalGradient(listOf(Color.White, pure)))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .semantics {
                    contentDescription = svLabel
                    stateDescription = svState
                    // Set like a slider: saturation, the square's horizontal axis (brightness by arrow keys).
                    progressBarRangeInfo = ProgressBarRangeInfo(hsv.s * 100f, 0f..100f)
                    setProgress { update(hsv.copy(s = (it / 100f).coerceIn(0f, 1f))); true }
                }
                // ←/→ saturation, ↑/↓ brightness: 1%, 10% with Shift.
                .focusRing(MaterialTheme.shapes.medium)
                .focusable()
                .onKeyEvent { e ->
                    val step = if (e.isShiftPressed) 0.1f else 0.01f
                    val next = when (e.key) {
                        Key.DirectionLeft -> hsv.copy(s = hsv.s - step)
                        Key.DirectionRight -> hsv.copy(s = hsv.s + step)
                        Key.DirectionUp -> hsv.copy(v = hsv.v + step)
                        Key.DirectionDown -> hsv.copy(v = hsv.v - step)
                        else -> return@onKeyEvent false
                    }
                    if (e.type == KeyEventType.KeyDown) update(next.copy(s = next.s.coerceIn(0f, 1f), v = next.v.coerceIn(0f, 1f)))
                    true
                }
                .pointerInput(Unit) {
                    fun at(p: Offset) = update(
                        hsv.copy(
                            s = (p.x / size.width).coerceIn(0f, 1f),
                            v = 1f - (p.y / size.height).coerceIn(0f, 1f),
                        ),
                    )
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        at(down.position)
                        drag(down.id) { at(it.position); it.consume() }
                    }
                }
                .drawWithContent {
                    drawContent()
                    val c = Offset(hsv.s * size.width, (1f - hsv.v) * size.height)
                    drawCircle(Color.White, radius = 9.dp.toPx(), center = c, style = Stroke(3.dp.toPx()))
                    drawCircle(Color.Black.copy(alpha = 0.4f), radius = 10.5f.dp.toPx(), center = c, style = Stroke(1.dp.toPx()))
                },
        )
        // A 48dp target around the thin bar; read and set like a slider (0–360°).
        Box(
            Modifier.fillMaxWidth().height(48.dp)
                .semantics {
                    contentDescription = hueLabel
                    stateDescription = hueState
                    progressBarRangeInfo = ProgressBarRangeInfo(hsv.h, 0f..360f)
                    setProgress { update(hsv.copy(h = it.coerceIn(0f, 359.9f))); true }
                }
                // ←/→ (or ↓/↑): 1°, 10° with Shift.
                .focusRing(MaterialTheme.shapes.small)
                .focusable()
                .onKeyEvent { e ->
                    val step = if (e.isShiftPressed) 10f else 1f
                    val delta = when (e.key) {
                        Key.DirectionLeft, Key.DirectionDown -> -step
                        Key.DirectionRight, Key.DirectionUp -> step
                        else -> return@onKeyEvent false
                    }
                    if (e.type == KeyEventType.KeyDown) update(hsv.copy(h = (hsv.h + delta).coerceIn(0f, 359.9f)))
                    true
                }
                .pointerInput(Unit) {
                    fun at(p: Offset) = update(hsv.copy(h = ((p.x / size.width).coerceIn(0f, 1f) * 359.9f)))
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        at(down.position)
                        drag(down.id) { at(it.position); it.consume() }
                    }
                }
                .drawWithContent {
                    drawContent()
                    val c = Offset(hsv.h / 360f * size.width, size.height / 2)
                    drawCircle(Color.White, radius = 12.dp.toPx(), center = c, style = Stroke(3.dp.toPx()))
                    // A dark outer ring, as on the square's thumb, so it shows on the bar's light yellows and cyans.
                    drawCircle(Color.Black.copy(alpha = 0.4f), radius = 13.5f.dp.toPx(), center = c, style = Stroke(1.dp.toPx()))
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxWidth().height(20.dp).clip(CircleShape)
                    .background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) })),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(color)
                    .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
            )
            Spacer(Modifier.width(12.dp))
            HexField(color, onColorChange = { onColorChange(it); hsv = it.toHsv() }, Modifier.width(180.dp))
        }
        FlowRow(Modifier.selectableGroup()) {
            Presets.forEach { (preset, name) ->
                val selected = preset.toHex() == color.toHex()
                val label = stringResource(name)
                Box(
                    Modifier.size(48.dp).focusRing().clip(CircleShape)
                        .selectable(selected, role = Role.RadioButton) { onColorChange(preset); hsv = preset.toHsv() }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(preset)
                            .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape),
                    )
                }
            }
        }
    }
}

@Composable
private fun HexField(color: Color, onColorChange: (Color) -> Unit, modifier: Modifier) {
    val hex = color.toHex()
    var text by remember(hex) { mutableStateOf(hex) }
    val valid = parseHex(text) != null
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed.removePrefix("#").take(6).uppercase()
            parseHex(text)?.let(onColorChange)
        },
        label = { Text(stringResource(Res.string.settings_color_hex)) },
        prefix = { Text("#") },
        singleLine = true,
        isError = !valid,
        modifier = modifier,
    )
}

private data class Hsv(val h: Float, val s: Float, val v: Float) {
    fun toColor() = Color.hsv(h, s, v)
}

private fun Color.toHsv(): Hsv {
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val d = max - min
    val h = when {
        d == 0f -> 0f
        max == red -> 60 * (((green - blue) / d) % 6)
        max == green -> 60 * ((blue - red) / d + 2)
        else -> 60 * ((red - green) / d + 4)
    }
    return Hsv(if (h < 0) h + 360 else h, if (max == 0f) 0f else d / max, max)
}
