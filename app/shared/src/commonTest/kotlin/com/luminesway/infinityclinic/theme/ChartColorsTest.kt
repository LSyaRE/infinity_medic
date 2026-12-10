package com.luminesway.infinityclinic.theme

import androidx.compose.ui.graphics.Color
import com.luminesway.infinityclinic.dashboard.chartColors
import kotlin.test.Test
import kotlin.test.assertTrue

/** H15: the chart's series differ by lightness (3:1, WCAG 1.4.11), not hue alone, in every theme. */
class ChartColorsTest {
    private val seeds = listOf(Color(0xFF0F6E6A), Color(0xFFFFEB3B), Color(0xFF00E5FF), Color(0xFFFF1744), Color(0xFF7C4DFF), Color(0xFF808080))

    @Test
    fun adjacentSeriesAndTheSurfaceReachThreeToOne() {
        for (seed in seeds) for (dark in listOf(false, true)) {
            val scheme = customColorScheme(seed, dark)
            val c = chartColors(scheme)
            fun check(a: Color, b: Color, what: String) = assertTrue(contrast(a, b) >= 3f, "seed $seed dark=$dark: $what ${contrast(a, b)}")
            check(c.completed, c.open, "completed/open")
            check(c.open, c.noShow, "open/no-show")
            check(c.completed, scheme.surface, "completed/surface")
            check(c.noShow, scheme.surface, "no-show/surface")
            check(c.openOutline, scheme.surface, "open edge/surface") // the open fill itself is light: its edge carries it
        }
    }
}
