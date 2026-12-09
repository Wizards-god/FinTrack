// The "Month by month" chart of the Year in review: two columns for each month, money in next to
// spending. The same chart as the website's drawPairedColumns (public/js/ui/charts/paired-columns.js).
//
// The website shows both amounts when you hover a month; here you tap a month and its two amounts and
// the difference appear in a line under the chart.

package me.parjanya.fintrack.ui.screens.year

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.YearMonthRow
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.ui.components.LocalAmountsHidden
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import java.time.YearMonth

/** How tall the columns can grow. */
private val CHART_HEIGHT = 180.dp

/** The room between a month's two columns, and the least room left at each side of the pair. */
private val GAP_BETWEEN_COLUMNS = 2.dp
private val SIDE_ROOM = 2.dp

/** Even the smallest amount shows as a sliver, so its column never looks missing. */
private val SMALLEST_COLUMN = 2.dp

/**
 * Twelve months (or fewer), each with a money-in column and a spending column on a shared scale.
 *
 * @param months the months to draw, oldest first
 */
@Composable
fun MonthColumns(months: List<YearMonthRow>, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // The same two colors as the Flow page: money in, and spending.
    val moneyInColor = colors.paletteColor(3)
    val spentColor = colors.paletteColor(2)

    // The spending column is everything that went out (one-time purchases and housing included), so its difference
    // agrees with the Left over tile.
    val tallest = remember(months) { maxOf(months.maxOfOrNull { month -> maxOf(month.moneyIn, month.spent + month.oneTime + month.housing) } ?: 0.0, 0.01) }
    var selectedMonth by remember(months) { mutableStateOf<YearMonth?>(null) }
    val amountsAreHidden = LocalAmountsHidden.current

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth()) {
            for (month in months) {
                val isSelected = month.month == selectedMonth
                val spokenLabel = if (amountsAreHidden) {
                    formatMonthAndYear(month.month)
                } else {
                    "${formatMonthAndYear(month.month)}, money in ${formatMoney(month.moneyIn)}, spending ${formatMoney(month.spent + month.oneTime + month.housing)}"
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .pressable(onClick = { selectedMonth = if (isSelected) null else month.month })
                        .semantics { contentDescription = spokenLabel },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The two columns, drawn straight onto a box that is the chart's height.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(CHART_HEIGHT)
                            .drawBehind {
                                val columnWidth = ((size.width - SIDE_ROOM.toPx() * 2 - GAP_BETWEEN_COLUMNS.toPx()) / 2).coerceIn(2f, 14.dp.toPx())
                                val pairWidth = columnWidth * 2 + GAP_BETWEEN_COLUMNS.toPx()
                                val pairLeft = (size.width - pairWidth) / 2
                                val smallest = SMALLEST_COLUMN.toPx()

                                // A faint wash behind the tapped month.
                                if (isSelected) drawRect(colors.accentTint)

                                fun drawColumn(amount: Double, left: Float, color: androidx.compose.ui.graphics.Color) {
                                    if (amount <= 0) return
                                    val height = maxOf((amount / tallest).toFloat() * size.height, smallest)
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(left, size.height - height),
                                        size = Size(columnWidth, height),
                                        cornerRadius = CornerRadius(3.dp.toPx()),
                                    )
                                }
                                drawColumn(month.moneyIn, pairLeft, moneyInColor)
                                drawColumn(month.spent + month.oneTime + month.housing, pairLeft + columnWidth + GAP_BETWEEN_COLUMNS.toPx(), spentColor)

                                // The baseline the columns stand on.
                                drawLine(colors.axisLine, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
                            },
                    )
                    Text(
                        text = formatShortMonthName(month.month),
                        style = type.caption,
                        color = if (isSelected) colors.text else colors.faint,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }

        // What the tapped month came to.
        val selected = months.firstOrNull { month -> month.month == selectedMonth }
        if (selected == null) {
            Text(text = "Tap a month to see its amounts", style = type.secondary, color = colors.faint)
        } else {
            SelectedMonthDetails(selected, moneyInColor, spentColor)
        }
    }
}

/** The tapped month's name, its two amounts and the difference. */
@Composable
private fun SelectedMonthDetails(month: YearMonthRow, moneyInColor: androidx.compose.ui.graphics.Color, spentColor: androidx.compose.ui.graphics.Color) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val title = if (month.isFull) formatMonthAndYear(month.month) else "${formatMonthAndYear(month.month)} (part of the month)"

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = title, style = type.bodyStrong, color = colors.text)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).drawBehind { drawRect(moneyInColor) })
            Text(
                text = "Money in ${formatMoney(month.moneyIn)}",
                style = type.secondary,
                color = colors.muted,
                modifier = Modifier.hiddenWhenPrivate(),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).drawBehind { drawRect(spentColor) })
            // "Spending $X (incl. $Y one-time and $Z housing)": only the amounts blur under Hide amounts.
            val spendingParts = mutableListOf(SentencePart("Spending "), SentencePart(formatMoney(month.spent + month.oneTime + month.housing), isAmount = true))
            val setApart = listOf(month.oneTime to "one-time", month.housing to "housing").filter { (amount, _) -> amount > 0.004 }
            if (setApart.isNotEmpty()) {
                spendingParts.add(SentencePart(" (incl. "))
                setApart.forEachIndexed { index, (amount, word) ->
                    if (index > 0) spendingParts.add(SentencePart(" and "))
                    spendingParts.add(SentencePart(formatMoney(amount), isAmount = true))
                    spendingParts.add(SentencePart(" $word"))
                }
                spendingParts.add(SentencePart(")"))
            }
            SentenceWithAmounts(parts = spendingParts, style = type.secondary, color = colors.muted)
        }
        Text(
            text = "Difference ${formatSignedMoney(month.moneyIn - month.spent - month.oneTime - month.housing)}",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.hiddenWhenPrivate(),
        )
    }
}
