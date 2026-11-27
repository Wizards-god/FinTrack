// Horizontal bars, one row per category: the name and amount on one line, the bar under it.
// The same chart as the website's (public/js/ui/charts/category-bars.js), stacked for a phone's width.

package me.parjanya.fintrack.ui.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.HatchedDot
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.drawHatchedRoundRect
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.ui.theme.Shapes
import kotlin.math.roundToInt

/** One bar. A row with an [onClick] is tappable (it opens that category's activity). */
data class BarRow(
    val label: String,
    val value: Double,
    val color: Color,
    val onClick: (() -> Unit)? = null,
    /** Drawn with diagonal stripes, for One-time: it reads as apart from the regular groups. */
    val hatched: Boolean = false,
)

private val BAR_HEIGHT = 7.dp

/** Even the smallest amount shows as a sliver, so its row never looks empty. */
private const val SMALLEST_BAR_FRACTION = 0.012f

/**
 * The longest bar fills the track; the percentages are of [total] (or of the rows' sum).
 * The bars draw themselves in when the chart first appears.
 *
 * [showShare] turns the percentage beside each amount on or off. It is on by default; turn it off for
 * bars that are not slices of a whole (an average for each day of the week, say).
 *
 * [oneTime], when given, adds a separate row below the others: a striped bar, no percentage, and "Not in the
 * totals above", because one-time purchases are not part of regular spending.
 */
@Composable
fun CategoryBars(
    rows: List<BarRow>,
    modifier: Modifier = Modifier,
    total: Double? = null,
    showShare: Boolean = true,
    oneTime: BarRow? = null,
) {
    if (rows.isEmpty() && oneTime == null) {
        EmptyState(title = "No spending here yet", message = "Nothing in this period.", modifier = modifier)
        return
    }

    val largestValue = maxOf(rows.maxOfOrNull { row -> row.value } ?: 0.0, oneTime?.value ?: 0.0, 0.01)
    val grandTotal = total ?: rows.sumOf { row -> maxOf(row.value, 0.0) }

    // One shared 0 → 1 that every bar multiplies its length by.
    val grown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, Motion.medium()) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (row in rows) {
            val percentOfTotal = if (grandTotal > 0) (row.value / grandTotal * 100).roundToInt() else 0
            val lengthFraction = (row.value / largestValue).toFloat().coerceIn(SMALLEST_BAR_FRACTION, 1f)
            CategoryBarRow(row, percentOfTotal, lengthFraction, showShare, grown = { grown.value })
        }

        if (oneTime != null) {
            val lengthFraction = (oneTime.value / largestValue).toFloat().coerceIn(SMALLEST_BAR_FRACTION, 1f)
            RowDivider(Modifier.padding(top = 6.dp))
            CategoryBarRow(oneTime, percentOfTotal = 0, lengthFraction, showShare = false, grown = { grown.value })
            Text(
                text = "Not in the totals above",
                style = FinTrackTheme.type.caption,
                color = FinTrackTheme.colors.faint,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun CategoryBarRow(row: BarRow, percentOfTotal: Int, lengthFraction: Float, showShare: Boolean, grown: () -> Float) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val tappable = if (row.onClick != null) Modifier.pressable(onClickLabel = "Show in Activity", onClick = row.onClick) else Modifier

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .then(tappable)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (row.hatched) HatchedDot(row.color) else ColorDot(row.color)
            Text(
                text = row.label,
                style = type.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            AmountText(text = formatMoney(row.value))
            if (showShare) {
                Text(
                    text = "$percentOfTotal%",
                    style = type.secondary,
                    color = colors.faint,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 34.dp),
                )
            }
        }

        // The track, with the bar drawn straight onto it. Reading grown() while drawing means the
        // draw-in animation repaints the bar without recomposing the row.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .clip(Shapes.pill)
                .drawBehind {
                    drawRect(colors.track)
                    val barSize = Size(size.width * lengthFraction * grown(), size.height)
                    if (row.hatched) {
                        drawHatchedRoundRect(
                            stripeColor = row.color,
                            backgroundColor = colors.track,
                            topLeft = Offset.Zero,
                            size = barSize,
                            cornerRadius = CornerRadius(size.height / 2),
                        )
                    } else {
                        drawRoundRect(color = row.color, size = barSize, cornerRadius = CornerRadius(size.height / 2))
                    }
                },
        )
    }
}
