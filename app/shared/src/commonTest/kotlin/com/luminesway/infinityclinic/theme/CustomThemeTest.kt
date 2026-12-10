package com.luminesway.infinityclinic.theme

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertTrue

class CustomThemeTest {
    private val seeds = listOf(
        Color(0xFFFFEB3B), Color(0xFF00E5FF), Color(0xFFFF1744), Color(0xFF7C4DFF),
        Color(0xFF0F6E6A), Color.White, Color.Black, Color(0xFF808080),
    )

    @Test
    fun primaryTextIsReadableForAnyColor() {
        for (seed in seeds) for (dark in listOf(false, true)) {
            val scheme = customColorScheme(seed, dark)
            val ratio = contrast(scheme.primary, scheme.onPrimary)
            assertTrue(ratio >= 4.5f, "seed $seed dark=$dark: primary/onPrimary $ratio")
            assertTrue(contrast(scheme.surface, scheme.onSurface) >= 7f, "seed $seed dark=$dark: surface text")
            // P12: primary as text (links, text buttons) on the canvas, raised surfaces and dialogs.
            for (bg in listOf(scheme.surface, scheme.background, scheme.surfaceContainerLowest, scheme.surfaceContainerHigh)) {
                val onBg = contrast(scheme.primary, bg)
                assertTrue(onBg >= 4.5f, "seed $seed dark=$dark: primary on $bg $onBg")
            }
        }
    }
}
