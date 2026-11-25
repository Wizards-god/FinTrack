// "Monthly spending": the last few months as stacked columns, one colour per group of categories.
// The same card as the website's (public/js/ui/monthly-spending.js), shared by Flow and by Overview's
// All time view. Tapping a month opens it, as double-clicking one does on the website.

package me.parjanya.fintrack.ui.charts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.GROUP_ORDER
import me.parjanya.fintrack.core.finance.MonthTotals
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import java.time.YearMonth

/**
 * @param months the months to draw, oldest first (from monthlyTotals)
 * @param subtitle the line under the card's title
 * @param onOpenMonth called with the month whose column or label was tapped
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonthlySpendingCard(months: List<MonthTotals>, subtitle: String, onOpenMonth: (YearMonth) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Monthly spending", subtitle = subtitle) {
        if (months.isEmpty()) {
            EmptyState(title = "No months yet", message = "Spending shows up here once there's some history.")
            return@Card
        }

        val tallest = months.maxOf { month -> month.spent }.coerceAtLeast(0.01)
        val groupsPresent = GROUP_ORDER.filter { group -> months.any { month -> (month.spentByGroup[group] ?: 0.0) > 0.004 } }

        // The columns: one per month, each stacked from its groups in the legend's order.
        // A row of invisible tap targets lies over the drawing, one per month.
        val description = months.joinToString(", ") { month -> "${formatShortMonthName(month.month)} ${formatMoney(month.spent)}" }
        Box(modifier = Modifier.fillMaxWidth().height(170.dp)) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .semantics { contentDescription = "Monthly spending: $description" },
            ) {
                val slotWidth = size.width / months.size
                val columnWidth = slotWidth * 0.56f
                val corner = CornerRadius(5.dp.toPx())
                months.forEachIndexed { index, month ->
                    val left = slotWidth * index + (slotWidth - columnWidth) / 2
                    var top = size.height
                    for (group in groupsPresent) {
                        val amount = (month.spentByGroup[group] ?: 0.0).coerceAtLeast(0.0)
                        if (amount <= 0) continue
                        val height = (size.height * (amount / tallest)).toFloat()
                        top -= height
                        drawRoundRect(
                            color = colors.paletteColor(groupPaletteSlot(group)),
                            topLeft = Offset(left, top),
                            size = Size(columnWidth, height - 1.5f), // a hairline gap between groups
                            cornerRadius = corner,
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                for (month in months) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            // The labels below announce "Open <month>"; this one stays silent so TalkBack
                            // doesn't list every month twice.
                            .clearAndSetSemantics {}
                            .pressable(onClick = { onOpenMonth(month.month) }),
                    )
                }
            }
        }

        // Each month's name and total under its column; these open the month too.
        Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for (month in months) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .pressable(onClickLabel = "Open ${formatMonthAndYear(month.month)}", onClick = { onOpenMonth(month.month) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text = formatShortMonthName(month.month), style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.muted)
                    AmountText(text = formatMoney(month.spent), style = type.caption.copy(fontFeatureSettings = "tnum"), color = colors.faint)
                }
            }
        }

        FlowRow(
            modifier = Modifier.padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (group in groupsPresent) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ColorDot(colors.paletteColor(groupPaletteSlot(group)))
                    Text(text = group, style = type.secondary, color = colors.muted)
                }
            }
        }
    }
}
