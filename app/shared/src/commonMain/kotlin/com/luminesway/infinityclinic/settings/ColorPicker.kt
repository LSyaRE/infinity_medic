package com.luminesway.infinityclinic.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

private val Presets = listOf(
    0xFF0F6E6A, 0xFF1F5FAF, 0xFF4F46E5, 0xFF7B3FA0, 0xFFB4235A, 0xFFC2410C, 0xFF2E7D32, 0xFF475569,
).map(::Color)

/**
 * Any color: a saturation/brightness square, a hue bar, a hex field (the keyboard path) and quick presets.
 * Reports every change; the caller decides what to do with it.
 */
@Composable
fun ColorPicker(color: Color, onColorChange: (Color) -> Unit, modifier: Modifier = Modifier) {
    // Kept as HSV so the hue survives dragging to white or black, where RGB would forget it.
    var hsv by remember { mutableStateOf(color.toHsv()) }
    LaunchedEffect(color) { if (hsv.toColor().toHex() != color.toHex()) hsv = color.toHsv() }
    val update by rememberUpdatedState { next: Hsv -> hsv = next; onColorChange(next.toColor()) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val pure = Color.hsv(hsv.h, 1f, 1f)
        Box(
            Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.medium)
                .background(Brush.horizontalGradient(listOf(Color.White, pure)))
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                .semantics { contentDescription = "" }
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
        Box(
            Modifier.fillMaxWidth().height(20.dp).clip(CircleShape)
                .background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }))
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
                    drawCircle(Color.White, radius = size.height / 2 + 2.dp.toPx(), center = c, style = Stroke(3.dp.toPx()))
                },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(MaterialTheme.shapes.small).background(color)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
            )
            Spacer(Modifier.width(12.dp))
            HexField(color, onColorChange = { onColorChange(it); hsv = it.toHsv() }, Modifier.width(180.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Presets.forEach { preset ->
                val selected = preset.toHex() == color.toHex()
                Box(
                    Modifier.size(32.dp).focusRing().clip(CircleShape).background(preset)
                        .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                        .semantics { contentDescription = "#${preset.toHex()}" }
                        .clickable { onColorChange(preset); hsv = preset.toHsv() },
                )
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
