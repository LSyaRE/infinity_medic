package com.luminesway.infinityclinic.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import demo1.app.shared.generated.resources.*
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

@Composable
fun ClinicTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = clinicTypography(),
        shapes = ClinicShapes,
        content = content,
    )
}
