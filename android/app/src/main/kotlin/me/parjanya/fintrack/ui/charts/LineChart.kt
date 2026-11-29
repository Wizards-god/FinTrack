// A line chart of running totals through a month: this month against last month, and (for a month
// still under way) the forecast as a dashed line inside a soft band.
// The same chart as the website's (public/js/ui/charts/line-chart.js), drawn natively.
//
// Touch it and slide: a guide line follows your finger and the legend shows that day's figures.

package me.parjanya.fintrack.ui.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.format.formatCompactMoney
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.LocalAmountsHidden
import me.parjanya.fintrack.ui.components.step
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Motion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** One line on the chart. */
data class ChartLine(
    val name: String,
    val color: Color,
    /** The line's value on each day it has one. */
    val points: List<ChartPoint>,
    /** Drawn thinner and fainter: the month being compared against. */
    val isMuted: Boolean = false,
    /** Drawn dashed: a forecast, not something that happened. */
    val isDashed: Boolean = false,
)

data class ChartPoint(
    val day: Int,
    val value: Double,
)

/** The likely range around a forecast on one day. */
data class ChartBandPoint(
    val day: Int,
    val low: Double,
    val high: Double,
)

/** Room at the left of the plot for the "$1.2K" labels, and under it for the day labels. */
private val AXIS_LABEL_WIDTH = 44.dp
private val DAY_LABEL_HEIGHT = 22.dp

/** How many horizontal grid lines to aim for (the real count depends on which steps come out round). */
private const val TARGET_GRID_LINES = 4

/** How see-through the forecast's band is. */
private const val BAND_ALPHA = 0.13f

/**
 * @param lines drawn in order, so the first sits underneath
 * @param band the forecast's likely range, if there is a forecast
 * @param dayCount how many days the bottom axis covers (the days in the month)
 * @param dayLabel names a day for the legend while scrubbing: "Oct 12"
 * @param axisLabel names a day under the chart; the day's number unless given
 */
@Composable
fun LineChart(
    lines: List<ChartLine>,
    dayCount: Int,
    dayLabel: (day: Int) -> String,
    modifier: Modifier = Modifier,
    band: List<ChartBandPoint>? = null,
    height: Dp = 210.dp,
    axisLabel: (day: Int) -> String = { day -> day.toString() },
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val amountsHidden = LocalAmountsHidden.current
    val haptics = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()

    // The top of the scale: a round number just above the largest value on the chart.
    val largestValue = remember(lines, band) {
        val lineMax = lines.maxOfOrNull { line -> line.points.maxOfOrNull { point -> point.value } ?: 0.0 } ?: 0.0
        val bandMax = band?.maxOfOrNull { point -> point.high } ?: 0.0
        maxOf(lineMax, bandMax, 1.0)
    }
    // The bottom of the scale is $0, unless something on the chart goes below it (a forecast can).
    val smallestValue = remember(lines, band) {
        val lineMin = lines.minOfOrNull { line -> line.points.minOfOrNull { point -> point.value } ?: 0.0 } ?: 0.0
        val bandMin = band?.minOfOrNull { point -> point.low } ?: 0.0
        minOf(lineMin, bandMin, 0.0)
    }
    val gridStep = remember(largestValue, smallestValue) { roundGridStep((largestValue - smallestValue) / TARGET_GRID_LINES) }
    val scaleTop = remember(largestValue, gridStep) { ceil(largestValue / gridStep) * gridStep }
    val scaleBottom = remember(smallestValue, gridStep) { floor(smallestValue / gridStep) * gridStep }

    // The lines draw themselves in from left to right when the chart first appears.
    val revealed = remember { Animatable(0f) }
    LaunchedEffect(Unit) { revealed.animateTo(1f, androidx.compose.animation.core.tween(Motion.LONG_MS, easing = Motion.standard)) }

    // The day under the finger while scrubbing, or null.
    var scrubbedDay by remember { mutableStateOf<Int?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .semantics { contentDescription = lines.joinToString(", ") { line -> line.name } + " through the month" }
                .pointerInput(dayCount) {
                    val plotLeft = AXIS_LABEL_WIDTH.toPx()
                    fun dayAt(x: Float): Int {
                        val fraction = ((x - plotLeft) / (size.width - plotLeft)).coerceIn(0f, 1f)
                        return (1 + fraction * (dayCount - 1)).roundToInt().coerceIn(1, dayCount)
                    }
                    detectTapGestures(
                        onPress = { position ->
                            scrubbedDay = dayAt(position.x)
                            tryAwaitRelease()
                            scrubbedDay = null
                        },
                    )
                }
                .pointerInput(dayCount) {
                    val plotLeft = AXIS_LABEL_WIDTH.toPx()
                    fun dayAt(x: Float): Int {
                        val fraction = ((x - plotLeft) / (size.width - plotLeft)).coerceIn(0f, 1f)
                        return (1 + fraction * (dayCount - 1)).roundToInt().coerceIn(1, dayCount)
                    }
                    detectHorizontalDragGestures(
                        onDragEnd = { scrubbedDay = null },
                        onDragCancel = { scrubbedDay = null },
                    ) { change, _ ->
                        val day = dayAt(change.position.x)
                        if (day != scrubbedDay) {
                            haptics.step()
                            scrubbedDay = day
                        }
                    }
                },
        ) {
            val plotLeft = AXIS_LABEL_WIDTH.toPx()
            val plotBottom = size.height - DAY_LABEL_HEIGHT.toPx()
            val plotTop = 6.dp.toPx()
            val plotWidth = size.width - plotLeft
            val plotHeight = plotBottom - plotTop

            fun xOf(day: Int): Float = plotLeft + plotWidth * (day - 1) / (dayCount - 1).coerceAtLeast(1)
            fun yOf(value: Double): Float = plotBottom - plotHeight * ((value - scaleBottom) / (scaleTop - scaleBottom)).toFloat()

            // Grid lines with their amounts at the left. The $0 line is drawn darker.
            var gridValue = scaleBottom
            while (gridValue <= scaleTop + gridStep / 2) {
                val y = yOf(gridValue)
                drawLine(
                    // Stepping up from a value below zero, $0 may land a hair off, so "near zero" counts.
                    color = if (abs(gridValue) < gridStep / 1000) colors.axisLine else colors.gridLine,
                    start = Offset(plotLeft, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
                if (!amountsHidden) {
                    drawAxisLabel(textMeasurer, formatCompactMoney(gridValue), type.caption.copy(color = colors.faint), rightEdge = plotLeft - 8.dp.toPx(), centerY = y)
                }
                gridValue += gridStep
            }

            // Day numbers along the bottom: the 1st, then every week.
            for (day in dayLabelsFor(dayCount)) {
                val label = textMeasurer.measure(axisLabel(day), type.caption.copy(color = colors.faint))
                val x = (xOf(day) - label.size.width / 2f).coerceIn(plotLeft, size.width - label.size.width)
                drawText(label, topLeft = Offset(x, plotBottom + 6.dp.toPx()))
            }

            // Everything below is clipped to how much has been revealed so far.
            clipRect(right = plotLeft + plotWidth * revealed.value) {
                if (band != null && band.size >= 2) {
                    val bandPath = Path()
                    band.forEachIndexed { index, point ->
                        if (index == 0) bandPath.moveTo(xOf(point.day), yOf(point.high)) else bandPath.lineTo(xOf(point.day), yOf(point.high))
                    }
                    for (point in band.asReversed()) bandPath.lineTo(xOf(point.day), yOf(point.low))
                    bandPath.close()
                    val bandColor = lines.lastOrNull { line -> line.isDashed }?.color ?: colors.accent
                    drawPath(bandPath, bandColor.copy(alpha = BAND_ALPHA))
                }

                for (line in lines) {
                    if (line.points.isEmpty()) continue
                    val path = Path()
                    line.points.forEachIndexed { index, point ->
                        if (index == 0) path.moveTo(xOf(point.day), yOf(point.value)) else path.lineTo(xOf(point.day), yOf(point.value))
                    }
                    val strokeWidth = if (line.isMuted) 1.75.dp.toPx() else 2.5.dp.toPx()
                    val dashes = if (line.isDashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 5.dp.toPx())) else null
                    drawPath(
                        path = path,
                        color = line.color,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashes),
                    )

                    // A dot where a solid, un-muted line ends: "you are here".
                    if (!line.isMuted && !line.isDashed) {
                        val lastPoint = line.points.last()
                        drawCircle(colors.surface, radius = 5.dp.toPx(), center = Offset(xOf(lastPoint.day), yOf(lastPoint.value)))
                        drawCircle(line.color, radius = 3.5.dp.toPx(), center = Offset(xOf(lastPoint.day), yOf(lastPoint.value)))
                    }
                }
            }

            // The guide line and dots under the finger.
            val day = scrubbedDay
            if (day != null) {
                val x = xOf(day)
                drawLine(colors.axisLine, start = Offset(x, plotTop), end = Offset(x, plotBottom), strokeWidth = 1.dp.toPx())
                for (line in lines) {
                    val point = line.points.firstOrNull { it.day == day } ?: continue
                    drawCircle(colors.surface, radius = 5.5.dp.toPx(), center = Offset(x, yOf(point.value)))
                    drawCircle(line.color, radius = 4.dp.toPx(), center = Offset(x, yOf(point.value)))
                }
            }
        }

        ChartLegend(lines = lines, scrubbedDay = scrubbedDay, dayLabel = dayLabel)
    }
}

/**
 * Under the chart: which line is which. While a finger is on the chart it shows that day's figures
 * instead ("Oct 12 · October $512.20 · September $430.00").
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartLegend(lines: List<ChartLine>, scrubbedDay: Int?, dayLabel: (Int) -> String) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 26.dp)
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (scrubbedDay != null) {
            Text(text = dayLabel(scrubbedDay), style = type.secondary.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = colors.text)
        }

        // Solid lines first, the forecast next, the muted comparison last.
        val legendOrder = lines.sortedBy { line -> if (line.isMuted) 2 else if (line.isDashed) 1 else 0 }
        for (line in legendOrder) {
            val scrubbedValue = scrubbedDay?.let { day -> line.points.firstOrNull { it.day == day }?.value }
            if (scrubbedDay != null && scrubbedValue == null) continue

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LegendSwatch(color = line.color, isDashed = line.isDashed)
                Text(text = line.name, style = type.secondary, color = colors.muted)
                if (scrubbedValue != null) {
                    AmountText(text = formatMoney(scrubbedValue), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.text)
                }
            }
        }
    }
}

/** The short piece of line in front of a legend entry. */
@Composable
private fun LegendSwatch(color: Color, isDashed: Boolean) {
    Canvas(
        modifier = Modifier
            .width(16.dp)
            .height(3.dp),
    ) {
        val dashes = if (isDashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
        drawLine(
            color = color,
            start = Offset(0f, size.height / 2),
            end = Offset(size.width, size.height / 2),
            strokeWidth = size.height,
            cap = StrokeCap.Round,
            pathEffect = dashes,
        )
    }
}

/** Draws an amount right-aligned against the plot's left edge, centered on a grid line. */
private fun DrawScope.drawAxisLabel(textMeasurer: TextMeasurer, text: String, style: TextStyle, rightEdge: Float, centerY: Float) {
    val label = textMeasurer.measure(text, style)
    drawText(label, topLeft = Offset(rightEdge - label.size.width, centerY - label.size.height / 2f))
}

/** The days that get a number under the chart: the 1st, then every 7 days. */
private fun dayLabelsFor(dayCount: Int): List<Int> {
    val days = mutableListOf<Int>()
    var day = 1
    while (day <= dayCount) {
        days.add(day)
        day += 7
    }
    return days
}

/**
 * Rounds a grid step up to a "round" amount: 1, 2 or 5 times a power of ten ($20, $50, $100, $200…),
 * so the labels on the grid lines are numbers a person would have picked.
 */
internal fun roundGridStep(roughStep: Double): Double {
    if (roughStep <= 0) return 1.0
    val magnitude = 10.0.pow(floor(log10(roughStep)))
    val leadingDigit = roughStep / magnitude
    val roundDigit = when {
        leadingDigit <= 1 -> 1.0
        leadingDigit <= 2 -> 2.0
        leadingDigit <= 5 -> 5.0
        else -> 10.0
    }
    return roundDigit * magnitude
}
