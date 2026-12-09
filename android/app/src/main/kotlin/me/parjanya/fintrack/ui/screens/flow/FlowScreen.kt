// Flow: where money came from and where it went, monthly spending by group, moves between your own
// accounts, and money in against spending. The same page as the website's (public/js/views/flow.js).
//
// The website draws the first card as a Sankey diagram. On a phone's width that becomes two stacked
// columns of bars, "came from" and "went to", drawn to the same scale so the two sides can be compared.

package me.parjanya.fintrack.ui.screens.flow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.FlowNode
import me.parjanya.fintrack.core.finance.MoneyFlow
import me.parjanya.fintrack.core.finance.MonthTotals
import me.parjanya.fintrack.core.finance.Period
import me.parjanya.fintrack.core.finance.isInPeriod
import me.parjanya.fintrack.core.finance.moneyFlow
import me.parjanya.fintrack.core.finance.monthlyTotals
import me.parjanya.fintrack.core.finance.movesBetweenAccounts
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.ui.charts.BarRow
import me.parjanya.fintrack.ui.charts.CategoryBars
import me.parjanya.fintrack.ui.charts.MonthlySpendingCard
import me.parjanya.fintrack.ui.components.PeriodSelection
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.PeriodPicker
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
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
        item(key = "monthly") {
            // Tapping a month opens it, as double-clicking one does on the website.
            MonthlySpendingCard(
                months = months,
                subtitle = "By group · tap a month to open it",
                onOpenMonth = { month -> page.actions.selectPeriod(PeriodSelection(month)) },
            )
        }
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

        // One-time purchases and housing have their own striped bars; this line says how they sit beside regular spending.
        if (flow.oneTime > 0.004 || flow.housing > 0.004) {
            val setApartParts = mutableListOf(SentencePart("Spending "), SentencePart(formatMoney(flow.spent), isAmount = true))
            if (flow.oneTime > 0.004) {
                setApartParts.add(SentencePart(" + "))
                setApartParts.add(SentencePart(formatMoney(flow.oneTime), isAmount = true))
                setApartParts.add(SentencePart(" one-time"))
            }
            if (flow.housing > 0.004) {
                setApartParts.add(SentencePart(" + "))
                setApartParts.add(SentencePart(formatMoney(flow.housing), isAmount = true))
                setApartParts.add(SentencePart(" housing"))
            }
            setApartParts.add(SentencePart("."))
            SentenceWithAmounts(
                parts = setApartParts,
                style = type.secondary,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 8.dp).padding(top = 6.dp),
            )
        }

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
        BarRow(label = node.label, value = node.value, color = color, hatched = node.hatched)
    }
    // The percentages are of the bigger side's total, so both sides read on one scale.
    CategoryBars(rows = rows, total = scaleTo)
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
            // The spending line is everything that went out, so what's kept agrees with the Net tile.
            val wentOut = month.spent + month.oneTime + month.housing
            val net = month.moneyIn - wentOut
            LabelValueRow(label = formatMonthAndYear(month.month), value = "", isStrong = true)
            LabelValueRow(label = "Money in", value = formatMoney(month.moneyIn), isAmount = true, valueColor = colors.positive)
            LabelValueRow(label = "Spent", value = formatMoney(wentOut), isAmount = true)
            if (month.oneTime > 0.004 || month.housing > 0.004) {
                val setApart = listOf(month.oneTime to "one-time", month.housing to "housing").filter { (amount, _) -> amount > 0.004 }
                val includedParts = mutableListOf(SentencePart("incl. "))
                setApart.forEachIndexed { index, (amount, word) ->
                    if (index > 0) includedParts.add(SentencePart(" and "))
                    includedParts.add(SentencePart(formatMoney(amount), isAmount = true))
                    includedParts.add(SentencePart(" $word"))
                }
                SentenceWithAmounts(parts = includedParts, style = FinTrackTheme.type.caption, color = colors.faint)
            }
            LabelValueRow(
                label = if (net >= 0) "Kept" else "Ran over",
                value = formatMoney(kotlin.math.abs(net)),
                isAmount = true,
                valueColor = if (net >= 0) colors.text else colors.negative,
            )
        }
    }
}
