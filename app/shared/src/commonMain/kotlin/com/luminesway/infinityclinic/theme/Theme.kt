package com.luminesway.infinityclinic.theme

import com.luminesway.infinityclinic.settings.ThemeStyle
import com.luminesway.infinityclinic.settings.DefaultCustomColor
import androidx.compose.runtime.remember
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminesway.infinityclinic.resources.*
import org.jetbrains.compose.resources.Font

/*
 * "Clinical serene": cool neutrals tinted toward teal, one teal accent reserved for actions,
 * focus and selection. Dark theme is composed separately (raised surfaces get lighter), not inverted.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F6E6A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDEBE7),
    onPrimaryContainer = Color(0xFF00201E),
    secondary = Color(0xFF4A6361),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE8E6),
    onSecondaryContainer = Color(0xFF13201F),
    background = Color(0xFFF6F8F8),
    onBackground = Color(0xFF161D1D),
    surface = Color(0xFFF6F8F8),
    onSurface = Color(0xFF161D1D),
    surfaceVariant = Color(0xFFE3EAE9),
    onSurfaceVariant = Color(0xFF3F4948),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F4F4),
    surfaceContainer = Color(0xFFEAF0EF),
    surfaceContainerHigh = Color(0xFFE4EAE9),
    surfaceContainerHighest = Color(0xFFDEE4E3),
    outline = Color(0xFF6F7978),
    outlineVariant = Color(0xFFC7D0CF),
    inverseSurface = Color(0xFF2B3231),
    inverseOnSurface = Color(0xFFECF2F1),
    inversePrimary = Color(0xFF7FD3CC),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7FD3CC),
    onPrimary = Color(0xFF003734),
    primaryContainer = Color(0xFF00504C),
    onPrimaryContainer = Color(0xFF9EF2EA),
    secondary = Color(0xFFB0CCC9),
    onSecondary = Color(0xFF1C3533),
    secondaryContainer = Color(0xFF334B49),
    onSecondaryContainer = Color(0xFFCCE8E5),
    background = Color(0xFF0F1514),
    onBackground = Color(0xFFDDE4E3),
    surface = Color(0xFF0F1514),
    onSurface = Color(0xFFDDE4E3),
    surfaceVariant = Color(0xFF3F4948),
    onSurfaceVariant = Color(0xFFBEC9C7),
    surfaceContainerLowest = Color(0xFF0A0F0F),
    surfaceContainerLow = Color(0xFF171D1C),
    surfaceContainer = Color(0xFF1B2120),
    surfaceContainerHigh = Color(0xFF252B2A),
    surfaceContainerHighest = Color(0xFF303635),
    outline = Color(0xFF899392),
    outlineVariant = Color(0xFF3F4948),
    inverseSurface = Color(0xFFDDE4E3),
    inverseOnSurface = Color(0xFF2B3231),
    inversePrimary = Color(0xFF0F6E6A),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
)

@Composable
private fun manrope() = FontFamily(
    Font(Res.font.manrope_regular, FontWeight.Normal),
    Font(Res.font.manrope_medium, FontWeight.Medium),
    Font(Res.font.manrope_semibold, FontWeight.SemiBold),
    Font(Res.font.manrope_bold, FontWeight.Bold),
)

@Composable
private fun clinicTypography(): Typography {
    val family = manrope()
    val base = Typography()
    fun TextStyle.withFamily(weight: FontWeight? = null, tracking: Float? = null) = copy(
        fontFamily = family,
        fontWeight = weight ?: fontWeight,
        letterSpacing = tracking?.sp ?: letterSpacing,
    )
    return Typography(
        displaySmall = base.displaySmall.withFamily(FontWeight.SemiBold, -0.5f),
        headlineLarge = base.headlineLarge.withFamily(FontWeight.SemiBold, -0.6f),
        headlineMedium = base.headlineMedium.withFamily(FontWeight.SemiBold, -0.5f),
        headlineSmall = base.headlineSmall.withFamily(FontWeight.SemiBold, -0.3f),
        titleLarge = base.titleLarge.withFamily(FontWeight.SemiBold, -0.2f),
        titleMedium = base.titleMedium.withFamily(FontWeight.SemiBold),
        titleSmall = base.titleSmall.withFamily(FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.withFamily(tracking = 0f),
        bodyMedium = base.bodyMedium.withFamily(tracking = 0f),
        bodySmall = base.bodySmall.withFamily(),
        labelLarge = base.labelLarge.withFamily(FontWeight.SemiBold, 0.1f),
        labelMedium = base.labelMedium.withFamily(FontWeight.SemiBold),
        labelSmall = base.labelSmall.withFamily(FontWeight.Medium),
    )
}

private val ClinicShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
)

/**
 * [style] null follows the system. CUSTOM builds the palette from [customColor] on a light or dark base:
 * the hue tints every surface lightly, and primary is moved in lightness until its text reaches 4.5:1.
 */
@Composable
fun ClinicTheme(
    style: ThemeStyle? = null,
    customColor: Color = DefaultCustomColor,
    customDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val scheme = when (style) {
        null -> if (systemDark) DarkColors else LightColors
        ThemeStyle.LIGHT -> LightColors
        ThemeStyle.DARK -> DarkColors
        ThemeStyle.CUSTOM -> remember(customColor, customDark) { customColorScheme(customColor, customDark) }
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = clinicTypography(),
        shapes = ClinicShapes,
        content = content,
    )
}

internal fun customColorScheme(seed: Color, dark: Boolean): ColorScheme {
    val (h, s, _) = seed.toHsl()
    fun tone(l: Float, satScale: Float = 1f) = Color.hsl(h, (s * satScale).coerceIn(0f, 1f), l)
    fun neutral(l: Float) = Color.hsl(h, minOf(s * 0.12f, 0.12f), l)
    fun variant(l: Float) = Color.hsl(h, minOf(s * 0.2f, 0.18f), l)
    return if (!dark) {
        // P12: primary is also text (links, text buttons) on the canvas and on dialogs and menus (surfaceContainerHigh,
        // the darkest of them): readable on white, the canvas and that container.
        val primary = seed.adjustUntilReadable(on = listOf(Color.White, neutral(0.97f), neutral(0.915f)), darker = true)
        LightColors.copy(
            primary = primary, onPrimary = Color.White,
            primaryContainer = tone(0.90f, 0.6f), onPrimaryContainer = tone(0.10f),
            secondary = tone(0.35f, 0.25f), onSecondary = Color.White,
            secondaryContainer = tone(0.90f, 0.25f), onSecondaryContainer = tone(0.12f, 0.3f),
            background = neutral(0.97f), onBackground = neutral(0.10f),
            surface = neutral(0.97f), onSurface = neutral(0.10f),
            surfaceVariant = variant(0.90f), onSurfaceVariant = variant(0.27f),
            surfaceContainerLowest = Color.White, surfaceContainerLow = neutral(0.955f),
            surfaceContainer = neutral(0.935f), surfaceContainerHigh = neutral(0.915f),
            surfaceContainerHighest = neutral(0.89f),
            outline = variant(0.45f), outlineVariant = variant(0.80f),
            inverseSurface = neutral(0.18f), inverseOnSurface = neutral(0.94f), inversePrimary = tone(0.75f),
            surfaceTint = primary,
        )
    } else {
        val onPrimary = tone(0.15f)
        // Text in primary sits on the canvas and on dialogs (surfaceContainerHigh, the lightest of them).
        val primary = Color.hsl(h, minOf(s, 0.75f), 0.72f)
            .adjustUntilReadable(on = listOf(onPrimary, neutral(0.07f), neutral(0.16f)), darker = false)
        DarkColors.copy(
            primary = primary, onPrimary = onPrimary,
            primaryContainer = tone(0.25f, 0.8f), onPrimaryContainer = tone(0.88f),
            secondary = tone(0.75f, 0.25f), onSecondary = tone(0.15f, 0.3f),
            secondaryContainer = tone(0.28f, 0.25f), onSecondaryContainer = tone(0.88f, 0.3f),
            background = neutral(0.07f), onBackground = neutral(0.88f),
            surface = neutral(0.07f), onSurface = neutral(0.88f),
            surfaceVariant = variant(0.27f), onSurfaceVariant = variant(0.77f),
            surfaceContainerLowest = neutral(0.05f), surfaceContainerLow = neutral(0.10f),
            surfaceContainer = neutral(0.12f), surfaceContainerHigh = neutral(0.16f),
            surfaceContainerHighest = neutral(0.20f),
            outline = variant(0.57f), outlineVariant = variant(0.27f),
            inverseSurface = neutral(0.88f), inverseOnSurface = neutral(0.18f), inversePrimary = tone(0.35f),
            surfaceTint = primary,
        )
    }
}

/** WCAG contrast ratio, 1..21. */
internal fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return maxOf(la, lb) / minOf(la, lb)
}

/** Steps lightness (keeping hue and saturation) until this color and each of [on] read at 4.5:1. */
private fun Color.adjustUntilReadable(on: List<Color>, darker: Boolean): Color {
    val (h, s, start) = toHsl()
    var l = start
    var color = this
    while (on.any { contrast(color, it) < 4.5f } && (if (darker) l > 0f else l < 1f)) {
        l = (l + if (darker) -0.02f else 0.02f).coerceIn(0f, 1f)
        color = Color.hsl(h, s, l)
    }
    return color
}

/** Hue 0..360, saturation and lightness 0..1. */
internal fun Color.toHsl(): Triple<Float, Float, Float> {
    val max = maxOf(red, green, blue)
    val min = minOf(red, green, blue)
    val l = (max + min) / 2
    if (max == min) return Triple(0f, 0f, l)
    val d = max - min
    val s = d / (1 - kotlin.math.abs(2 * l - 1))
    val h = when (max) {
        red -> 60 * (((green - blue) / d) % 6)
        green -> 60 * ((blue - red) / d + 2)
        else -> 60 * ((red - green) / d + 4)
    }
    return Triple(if (h < 0) h + 360 else h, s.coerceIn(0f, 1f), l)
}
