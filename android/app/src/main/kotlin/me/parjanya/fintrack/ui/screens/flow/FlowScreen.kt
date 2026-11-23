// Flow: where money came from and where it went, monthly spending by group, moves between your own
// accounts, and money in against spending. The same page as the website's (public/js/views/flow.js).
//
// The website draws the first card as a Sankey diagram. On a phone's width that becomes two stacked
// columns of bars, "came from" and "went to", drawn to the same scale so the two sides can be compared.

package me.parjanya.fintrack.ui.screens.flow

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.FlowNode
import me.parjanya.fintrack.core.finance.GROUP_ORDER
import me.parjanya.fintrack.core.finance.MoneyFlow
import me.parjanya.fintrack.core.finance.MonthTotals
import me.parjanya.fintrack.core.finance.Period
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.isInPeriod
import me.parjanya.fintrack.core.finance.moneyFlow
import me.parjanya.fintrack.core.finance.monthlyTotals
import me.parjanya.fintrack.core.finance.movesBetweenAccounts
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.ui.charts.BarRow
import me.parjanya.fintrack.ui.charts.CategoryBars
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.PeriodPicker
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics

/** How many months the monthly chart covers. */
private const val MONTHS_SHOWN = 6

@Composable
fun FlowScreen(page: PageContext) {
    val database = page.database
    val period = page.periodSelection.period
    val periodName = when (period) {
        is Period.Month -> formatMonthAndYear(period.month)
        is Period.AllTime -> "All time"
    }

    val transactions = remember(database, period) { database.transactions.filter { transaction -> isInPeriod(transaction, period) } }
    val flow = remember(database, transactions) { moneyFlow(database, transactions) }
    val moves = remember(database, transactions) { movesBetweenAccounts(database, transactions) }
    val months = remember(database) { monthlyTotals(database, MONTHS_SHOWN) }

    FinTrackScreen(
        title = "Flow",
        subtitle = "Where money came from and where it went",
        actions = { StandardBarActions(page) },
    ) {
        item(key = "period") {
            PeriodPicker(page.periodSelection, database, page.realToday, page.actions.selectPeriod)
        }
        item(key = "flow") { MoneyFlowCard(flow, periodName) }
        item(key = "monthly") { MonthlySpendingCard(months) }
        item(key = "moves") { MovesCard(database, moves, periodName) }
        item(key = "in-vs-out") { MoneyInVsSpendingCard(months) }
    }
}

/* -------------------------------------------------------------------------- */
/* Where money came from, and where it went                                   */
/* -------------------------------------------------------------------------- */

@Composable
private fun MoneyFlowCard(flow: MoneyFlow, periodName: String) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val kept = flow.uses.firstOrNull { node -> node.kept }
    val drawnFromBalances = flow.sources.firstOrNull { node -> node.muted }

    Card(
        title = "Where money came from, and where it went",
        subtitle = "$periodName · transfers, card payments and tuition pass-through are left out",
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 14.dp),
    ) {
        if (flow.sources.isEmpty() && flow.uses.isEmpty()) {
            EmptyState(title = "Nothing moved", message = "No money in or spending in this period.")
            return@Card
        }

        // Both sides drawn against the bigger side, so a longer bar is always more money.
        FlowSide(heading = "Came from", nodes = flow.sources, scaleTo = flow.total, defaultColor = colors.positive)
        FlowSide(heading = "Went to", nodes = flow.uses, scaleTo = flow.total, defaultColor = colors.palette[0])

        val note = when {
            kept != null -> "You kept ${formatMoney(kept.value)} of what came in."
            drawnFromBalances != null -> "Spending and investing ran ${formatMoney(drawnFromBalances.value)} ahead of money in, covered from your balances."
            else -> null
        }
        if (note != null) {
            Text(text = note, style = type.secondary, color = colors.muted, modifier = Modifier.padding(horizontal = 8.dp).padding(top = 6.dp).hiddenWhenPrivate())
        }
    }
}

/** One side of the flow: a heading, then a bar for each block. */
@Composable
private fun FlowSide(heading: String, nodes: List<FlowNode>, scaleTo: Double, defaultColor: Color) {
    val colors = FinTrackTheme.colors
    Text(
        text = heading,
        style = FinTrackTheme.type.sectionHeader,
        color = colors.accent,
        modifier = Modifier.padding(horizontal = 8.dp).padding(top = 6.dp, bottom = 2.dp),
    )

    // Kept and Invested are drawn quietly, as on the website.
    val rows = nodes.map { node ->
        val color = when {
            node.paletteSlot != null -> colors.paletteColor(node.paletteSlot!!)
            node.kept -> colors.axisLine
            node.muted -> colors.faint
            else -> defaultColor
        }
        BarRow(label = node.label, value = node.value, color = color)
    }
    // The percentages are of the bigger side's total, so both sides read on one scale.
    CategoryBars(rows = rows, total = scaleTo)
}

/* -------------------------------------------------------------------------- */
/* Monthly spending, stacked by group                                         */
/* -------------------------------------------------------------------------- */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthlySpendingCard(months: List<MonthTotals>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Monthly spending", subtitle = "By group, last $MONTHS_SHOWN months") {
        if (months.isEmpty()) {
            EmptyState(title = "No months yet", message = "Spending shows up here once there's some history.")
            return@Card
        }

        val tallest = months.maxOf { month -> month.spent }.coerceAtLeast(0.01)
        val groupsPresent = GROUP_ORDER.filter { group -> months.any { month -> (month.spentByGroup[group] ?: 0.0) > 0.004 } }

        // The columns: one per month, each stacked from its groups in the legend's order.
        val description = months.joinToString(", ") { month -> "${formatShortMonthName(month.month)} ${formatMoney(month.spent)}" }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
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

        // Each month's name and total under its column.
        Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for (month in months) {
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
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

/* -------------------------------------------------------------------------- */
/* Between your accounts                                                      */
/* -------------------------------------------------------------------------- */

@Composable
private fun MovesCard(database: Database, moves: List<me.parjanya.fintrack.core.finance.AccountMove>, periodName: String) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Between your accounts", subtitle = "$periodName · each transfer counted once") {
        if (moves.isEmpty()) {
            EmptyState(title = "No moves", message = "No transfers between accounts in this period.")
            return@Card
        }
        moves.forEachIndexed { index, move ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${database.accountName(move.from)} → ${database.accountName(move.to)}",
                        style = type.rowTitle,
                        color = colors.text,
                    )
                    Text(
                        text = "${countOf(move.count, "time")} · last ${formatShortDate(move.lastDate)}",
                        style = type.secondary,
                        color = colors.muted,
                    )
                }
                AmountText(text = formatMoney(move.total))
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Money in vs spending                                                       */
/* -------------------------------------------------------------------------- */

@Composable
private fun MoneyInVsSpendingCard(months: List<MonthTotals>) {
    val colors = FinTrackTheme.colors

    Card(title = "Money in vs spending", subtitle = "Per month, newest first") {
        months.asReversed().forEachIndexed { index, month ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 6.dp))
            val net = month.moneyIn - month.spent
            LabelValueRow(label = formatMonthAndYear(month.month), value = "", isStrong = true)
            LabelValueRow(label = "Money in", value = formatMoney(month.moneyIn), isAmount = true, valueColor = colors.positive)
            LabelValueRow(label = "Spent", value = formatMoney(month.spent), isAmount = true)
            LabelValueRow(
                label = if (net >= 0) "Kept" else "Ran over",
                value = formatMoney(kotlin.math.abs(net)),
                isAmount = true,
                valueColor = if (net >= 0) colors.text else colors.negative,
            )
        }
    }
}
