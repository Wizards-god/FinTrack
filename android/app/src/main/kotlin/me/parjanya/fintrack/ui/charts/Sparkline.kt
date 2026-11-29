// A tiny trend line with no axes, e.g. what you owed on the card across your last few screenshots.
// The same chart as the website's (public/js/ui/charts/sparkline.js): the same 120 x 32 box, the same
// 4-point margin, a rounded 2-point line and a dot on the newest value.

package me.parjanya.fintrack.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/** The drawing box and its margin, in dp, as the website's (width 120, height 32, 4 of room around the line). */
private const val BOX_WIDTH = 120f
private const val BOX_HEIGHT = 32f
private const val MARGIN = 4f

/**
 * Draws [values] (oldest first) as a line. Needs at least two values; with fewer it draws nothing,
 * as the website's does.
 *
 * @param dotRing the colour of the thin ring around the newest value's dot, so the dot stands out
 *   from the line; use the colour of whatever is behind the chart
 */
@Composable
fun Sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    color: Color = FinTrackTheme.colors.paletteColor(1),
    dotRing: Color = FinTrackTheme.colors.surface,
) {
    if (values.size < 2) return

    val lowest = values.min()
    val highest = values.max()
    // A flat line still needs a range to divide by.
    val range = if (highest - lowest == 0.0) 1.0 else highest - lowest

    Canvas(modifier = modifier.size(width = BOX_WIDTH.dp, height = BOX_HEIGHT.dp)) {
        // The box is drawn in dp-sized units, so one unit here is one dp on screen.
        val unit = density

        val points = values.mapIndexed { index, value ->
            val x = index.toFloat() / (values.size - 1) * (BOX_WIDTH - 2 * MARGIN) + MARGIN
            val y = BOX_HEIGHT - MARGIN - ((value - lowest) / range).toFloat() * (BOX_HEIGHT - 2 * MARGIN)
            Offset(x * unit, y * unit)
        }

        val line = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) line.moveTo(point.x, point.y) else line.lineTo(point.x, point.y)
        }
        drawPath(line, color, style = Stroke(width = 2f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // The dot on the newest value, with a ring so it reads against the line.
        val newest = points.last()
        drawCircle(dotRing, radius = 4.5f * unit, center = newest)
        drawCircle(color, radius = 3.5f * unit, center = newest)
    }
}
