package com.luminesway.infinityclinic.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.luminesway.infinityclinic.patients.display
import com.luminesway.infinityclinic.reports.DayCount
import com.luminesway.infinityclinic.resources.*
import com.luminesway.infinityclinic.ui.EmptyState
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** What a day's bar draws: open, completed and missed appointments. Cancelled ones only reach the table. */
internal val DayCount.drawn: Int get() = scheduled + completed + noShow

/** Each day's bar height, proportional to [drawn] over the busiest day; all 0 (no division) when every day is empty. */
internal fun barHeights(days: List<DayCount>, maxHeight: Float): List<Float> {
    val most = days.maxOfOrNull { it.drawn } ?: 0
    return days.map { if (most == 0) 0f else it.drawn * maxHeight / most }
}

/** A no-show rate as a whole percentage ("25 %"), or «—» when there is none: never 0 % for "no data". */
internal fun formatRate(rate: Double?): String = rate?.let { "${(it * 100).roundToInt()} %" } ?: "—"

/** H15: the chart's series colors, from the theme. */
internal data class ChartColors(val completed: Color, val open: Color, val openOutline: Color, val noShow: Color, val hatch: Color)

/**
 * H15: series told apart without hue: completed `primary` (dark in light theme), open `primaryContainer` (light) with
 * an `outline` edge, since its fill alone is too close to the surface, and no-shows `error` with a surface hatch, so
 * they don't read as completed where primary and error have the same lightness. Checked at 3:1 by DailyBarsTest.
 */
internal fun chartColors(scheme: ColorScheme) =
    ChartColors(scheme.primary, scheme.primaryContainer, scheme.outline, scheme.error, scheme.surface)

private enum class Series { COMPLETED, OPEN, NO_SHOW }

/** One segment (or legend swatch) of [series] in [path]: its fill, then the open ones' edge or the no-shows' hatch. */
private fun DrawScope.drawSegment(path: Path, series: Series, colors: ChartColors) {
    when (series) {
        Series.COMPLETED -> drawPath(path, colors.completed)
        Series.OPEN -> {
            drawPath(path, colors.open)
            drawPath(path, colors.openOutline, style = Stroke(1.dp.toPx()))
        }
        Series.NO_SHOW -> {
            drawPath(path, colors.noShow)
            val bounds = path.getBounds()
            val step = 5.dp.toPx()
            clipPath(path) {
                var x = bounds.left - bounds.height
                while (x < bounds.right) {
                    drawLine(colors.hatch, Offset(x, bounds.bottom), Offset(x + bounds.height, bounds.top), strokeWidth = 1.dp.toPx())
                    x += step
                }
            }
        }
    }
}

/**
 * The appointments of each day of a report as stacked bars (completed, open, missed; [chartColors]: lightness and a
 * hatch tell them apart, not hue alone), a legend, and the busiest day's count as the scale. The screen reader gets
 * one summary of the range that points to the table the dashboard always draws below, with each day's numbers. With
 * no appointment at all it shows an [EmptyState] instead of an empty frame.
 */
@Composable
internal fun DailyBars(days: List<DayCount>, modifier: Modifier = Modifier) {
    if (days.all { it.total == 0 }) {
        Box(modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
            EmptyState(Res.drawable.ic_event, Res.string.chart_empty_title, Res.string.chart_empty_body)
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    val series = chartColors(colors)
    val grid = colors.outlineVariant
    val summary = stringResource(
        Res.string.chart_summary, days.sumOf { it.total }, days.first().date.display(), days.last().date.display(),
        days.sumOf { it.completed }, days.sumOf { it.scheduled }, days.sumOf { it.noShow }, days.sumOf { it.cancelled },
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendItem(Series.COMPLETED, series, stringResource(Res.string.chart_completed))
            LegendItem(Series.OPEN, series, stringResource(Res.string.chart_open))
            LegendItem(Series.NO_SHOW, series, stringResource(Res.string.chart_no_show))
        }
        Text(
            "${days.maxOf { it.drawn }}",
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
        )
        Canvas(Modifier.fillMaxWidth().height(160.dp).semantics { contentDescription = summary }) {
            val gap = 2.dp.toPx()
            val slot = size.width / days.size
            val barWidth = (slot - gap).coerceAtLeast(1f).coerceAtMost(24.dp.toPx())
            val radius = CornerRadius(4.dp.toPx().coerceAtMost(barWidth / 2))
            drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
            barHeights(days, size.height).forEachIndexed { i, height ->
                if (height == 0f) return@forEachIndexed
                val day = days[i]
                val unit = height / day.drawn
                val left = i * slot + (slot - barWidth) / 2
                var bottom = size.height
                val segments = listOf(day.completed to Series.COMPLETED, day.scheduled to Series.OPEN, day.noShow to Series.NO_SHOW).filter { it.first > 0 }
                segments.forEachIndexed { s, (count, kind) ->
                    val top = bottom - count * unit
                    val last = s == segments.lastIndex
                    val segmentTop = if (last) top else top + gap / 2 // a 2dp surface gap between stacked segments
                    // The last one has the rounded data end, square at the baseline.
                    val end = if (last) radius else CornerRadius.Zero
                    val path = Path().apply {
                        addRoundRect(RoundRect(left, segmentTop, left + barWidth, bottom.coerceAtLeast(segmentTop), end, end, CornerRadius.Zero, CornerRadius.Zero))
                    }
                    drawSegment(path, kind, series)
                    bottom = top - gap / 2
                }
            }
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
        }
        Row(Modifier.fillMaxWidth()) {
            Text(days.first().date.display(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(days.last().date.display(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun LegendItem(kind: Series, colors: ChartColors, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(Modifier.size(12.dp)) {
            drawSegment(Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(2.dp.toPx()))) }, kind, colors)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Preview
@Composable
private fun DailyBarsPreview() {
    val start = LocalDate(2027, 1, 4)
    MaterialTheme {
        DailyBars(
            listOf(
                DayCount(start, completed = 6, noShow = 1),
                DayCount(LocalDate(2027, 1, 5), completed = 4, scheduled = 2, cancelled = 1),
                DayCount(LocalDate(2027, 1, 6)),
                DayCount(LocalDate(2027, 1, 7), scheduled = 5, noShow = 2),
            ),
        )
    }
}
