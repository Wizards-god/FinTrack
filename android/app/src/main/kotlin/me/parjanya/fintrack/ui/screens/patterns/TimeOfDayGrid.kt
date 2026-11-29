// The grid of days of the week down the side and times of day across the top, each square shaded by
// what was spent then. The same grid as the website's weekdayTimeHeatmapHtml
// (public/js/ui/charts/heatmap.js). Only card purchases come with a time, so a note under the grid
// says how many purchases it covers.

package me.parjanya.fintrack.ui.screens.patterns

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.TIME_BANDS
import me.parjanya.fintrack.core.finance.TimeCell
import me.parjanya.fintrack.core.finance.WeekdayTimeGrid
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatCompactMoney
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.LocalAmountsHidden
import me.parjanya.fintrack.ui.theme.FinTrackTheme

private val CELL_HEIGHT = 42.dp
private val CELL_GAP = 4.dp
private val WEEKDAY_LABEL_WIDTH = 38.dp
private val CELL_SHAPE = RoundedCornerShape(8.dp)

/** A phone is too narrow for the long names of some times of day, so those get a short one. */
private val SHORT_BAND_LABELS = mapOf("Morning" to "Morn", "Afternoon" to "Aftn", "Evening" to "Eve")

/**
 * The grid, from spendingByWeekdayAndTime. Shows an empty message when no purchase has a time.
 */
@Composable
fun TimeOfDayGrid(grid: WeekdayTimeGrid, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    if (grid.timedCount == 0) {
        EmptyState(title = "No times yet", message = "Only card purchases come with a time of day.", modifier = modifier)
        return
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
        // The headings: one per time of day, over its column.
        Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
            Box(modifier = Modifier.width(WEEKDAY_LABEL_WIDTH))
            for (band in TIME_BANDS) {
                Text(
                    text = SHORT_BAND_LABELS[band.label] ?: band.label,
                    style = type.caption,
                    color = colors.faint,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        for (row in grid.rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.weekday,
                    style = type.secondary,
                    color = colors.muted,
                    modifier = Modifier.width(WEEKDAY_LABEL_WIDTH),
                )
                for (cell in row.cells) {
                    TimeCellSquare(weekday = row.weekday, cell = cell, maxTotal = grid.maxTotal, modifier = Modifier.weight(1f))
                }
            }
        }
    }

    // Only card purchases have a time, so say how much of the picture this is.
    if (grid.untimedCount > 0) {
        val allPurchases = grid.timedCount + grid.untimedCount
        Text(
            text = "Only card purchases come with a time of day, so this covers ${grid.timedCount} of ${countOf(allPurchases, "purchase")}.",
            style = type.caption,
            color = colors.faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** One square: shaded by what was spent at that weekday and time of day, with the amount in it. */
@Composable
private fun TimeCellSquare(weekday: String, cell: TimeCell, maxTotal: Double, modifier: Modifier = Modifier) {
    val type = FinTrackTheme.type
    val level = shadeLevel(cell.total, maxTotal)

    // A screen reader reads the amount, unless Hide amounts is on.
    val name = "$weekday ${cell.band.lowercase()}"
    val spokenLabel = when {
        cell.count == 0 -> "$name, no purchases"
        LocalAmountsHidden.current -> "$name, ${countOf(cell.count, "purchase")}"
        else -> "$name, ${formatMoney(cell.total)}, ${countOf(cell.count, "purchase")}"
    }

    Box(
        modifier = modifier
            .height(CELL_HEIGHT)
            .clip(CELL_SHAPE)
            .background(shadeColor(level))
            .semantics { contentDescription = spokenLabel },
        contentAlignment = Alignment.Center,
    ) {
        if (cell.count > 0) {
            AmountText(
                text = formatCompactMoney(cell.total),
                style = type.caption,
                color = textOnShade(level),
                textAlign = TextAlign.Center,
            )
        }
    }
}
