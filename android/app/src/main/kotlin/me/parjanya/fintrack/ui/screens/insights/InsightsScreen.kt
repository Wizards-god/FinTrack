// Insights: where the month is heading, recurring charges and subscriptions, top merchants, and which
// days of the week you spend on. The same cards as the website's (public/js/views/insights.js).
//
// Still to come from the website's Insights: "This week" in a few lines, unusual activity, the
// time-of-day grid and calendar, and "What could that have been?".

package me.parjanya.fintrack.ui.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.MonthProjection
import me.parjanya.fintrack.core.finance.RecurringCharge
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.projectMonthEnd
import me.parjanya.fintrack.core.finance.spendingByMerchant
import me.parjanya.fintrack.core.finance.spendingByWeekday
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatWholeDollars
import me.parjanya.fintrack.ui.charts.BarRow
import me.parjanya.fintrack.ui.charts.CategoryBars
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.FlagPill
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.Meter
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import java.time.YearMonth
import kotlin.math.abs

/** How many merchants the "Top merchants" card lists. */
private const val TOP_MERCHANT_COUNT = 8

/** Within this share of last month's total reads as "about the same as" (the website's ABOUT_THE_SAME_SHARE). */
private const val ABOUT_THE_SAME_SHARE = 0.05

@Composable
fun InsightsScreen(page: PageContext) {
    val colors = FinTrackTheme.colors
    val database = page.database
    val today = page.today
    val thisMonth = YearMonth.from(today)

    val projection = remember(database, today) { projectMonthEnd(database, thisMonth, today) }
    val recurring = remember(database, today) { findRecurring(database, today) }
    val monthTransactions = remember(database, thisMonth) { database.transactions.filter { transaction -> transaction.month == thisMonth } }
    val topMerchants = remember(database, monthTransactions) {
        spendingByMerchant(database, monthTransactions).filter { merchant -> merchant.total > 0 }.take(TOP_MERCHANT_COUNT)
    }
    val byWeekday = remember(database) { spendingByWeekday(database, database.transactions) }

    FinTrackScreen(
        title = "Insights",
        subtitle = "Patterns in your spending",
        actions = { StandardBarActions(page) },
    ) {
        item(key = "projection") { ProjectionCard(projection, thisMonth) }
        item(key = "recurring") { RecurringCard(recurring) }
        item(key = "merchants") {
            Card(
                title = "Top merchants",
                subtitle = "Where the most went in ${formatMonthName(thisMonth)}",
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
            ) {
                CategoryBars(
                    rows = topMerchants.map { merchant ->
                        BarRow(
                            label = merchant.merchant,
                            value = merchant.total,
                            color = colors.paletteColor(groupPaletteSlot(merchant.group)),
                            onClick = { page.actions.open(Route.Activity(category = merchant.category)) },
                        )
                    },
                )
            }
        }
        item(key = "weekdays") {
            Card(
                title = "By day of the week",
                subtitle = "What a typical one costs, across all your history",
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
            ) {
                if (byWeekday.all { day -> day.total <= 0 }) {
                    EmptyState(title = "No spending yet", message = "Patterns show up here once there's some history.")
                } else {
                    CategoryBars(
                        rows = byWeekday.map { day -> BarRow(label = day.weekday, value = day.averagePerDay, color = colors.paletteColor(1)) },
                    )
                }
            }
        }
    }
}

/**
 * Where this month is heading at the current pace: the forecast, the likely range, what it assumes
 * for each day left, and last month for comparison.
 */
@Composable
private fun ProjectionCard(projection: MonthProjection?, month: YearMonth) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val monthName = formatMonthName(month)

    Card(title = "Month-end projection", subtitle = "$monthName so far, and where it's heading at this pace") {
        when {
            projection == null || projection.projected < 0.5 -> {
                EmptyState(title = "Nothing to go on yet", message = "The forecast starts once there's some spending in $monthName.")
            }
            projection.daysLeft == 0 -> {
                Text(
                    text = "$monthName ends today, at ${formatMoney(projection.spentSoFar)}.",
                    style = type.bodyStrong,
                    color = colors.text,
                    modifier = Modifier.hiddenWhenPrivate(),
                )
                ComparedWithLastMonth(projection, projection.spentSoFar)
            }
            else -> {
                Text(
                    text = "At this pace you'll finish $monthName at about ${formatWholeDollars(projection.projected)}.",
                    style = type.bodyStrong,
                    color = colors.text,
                    modifier = Modifier.hiddenWhenPrivate(),
                )
                ComparedWithLastMonth(projection, projection.projected)

                // How far through the forecast you are: spent so far against where the month should end.
                Meter(
                    fraction = (projection.spentSoFar / projection.projected).toFloat(),
                    color = colors.paletteColor(1),
                    modifier = Modifier.padding(vertical = 12.dp),
                )

                LabelValueRow(
                    label = "Spent so far",
                    detail = "day ${projection.day} of ${projection.daysInMonth}",
                    value = formatMoney(projection.spentSoFar),
                    isAmount = true,
                )
                LabelValueRow(
                    label = "Likely range",
                    value = "${formatWholeDollars(projection.low)}–${formatWholeDollars(projection.high)}",
                    isAmount = true,
                )
                LabelValueRow(
                    label = "Assumed for each of the ${countOf(projection.daysLeft, "day")} left",
                    value = formatMoney(projection.dailyRate),
                    isAmount = true,
                )
            }
        }
    }
}

/**
 * "That's about $160 more than September, which came to $980." or "About the same as September, which
 * came to $980." Nothing when there's no last month to compare with.
 */
@Composable
private fun ComparedWithLastMonth(projection: MonthProjection, monthTotal: Double) {
    val lastMonthTotal = projection.lastMonthTotal ?: return

    val lastMonthName = formatMonthName(projection.month.minusMonths(1))
    val difference = monthTotal - lastMonthTotal
    val text = if (abs(difference) <= abs(lastMonthTotal) * ABOUT_THE_SAME_SHARE) {
        "About the same as $lastMonthName, which came to ${formatMoney(lastMonthTotal)}."
    } else {
        val moreOrLess = if (difference > 0) "more" else "less"
        "That's about ${formatWholeDollars(abs(difference))} $moreOrLess than $lastMonthName, which came to ${formatMoney(lastMonthTotal)}."
    }
    Text(
        text = text,
        style = FinTrackTheme.type.secondary,
        color = FinTrackTheme.colors.muted,
        modifier = Modifier.padding(top = 2.dp).hiddenWhenPrivate(),
    )
}

/** Every recurring charge, biggest monthly cost first, with what they add up to each month and year. */
@Composable
private fun RecurringCard(recurring: List<RecurringCharge>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Recurring and subscriptions", subtitle = "Charges that come back on a schedule, found across all your history") {
        if (recurring.isEmpty()) {
            EmptyState(
                title = "Nothing regular yet",
                message = "Bills and subscriptions show up here once they've charged on a schedule a couple of times.",
            )
            return@Card
        }

        // What you're still paying for. A charge that has probably been cancelled stays in the list, but not in the sums.
        val stillCharging = recurring.filter { item -> !item.isLapsed }
        val perMonth = stillCharging.sumOf { item -> item.monthlyCost }
        val perYear = stillCharging.sumOf { item -> item.yearlyCost }
        val lapsedCount = recurring.size - stillCharging.size

        Text(
            text = "About ${formatMoney(perMonth)} a month in regular charges, or ${formatMoney(perYear)} a year.",
            style = type.bodyStrong,
            color = colors.text,
            modifier = Modifier.hiddenWhenPrivate(),
        )
        val lapsedNote = if (lapsedCount > 0) {
            " Not counting ${countOf(lapsedCount, "charge")} that ${if (lapsedCount == 1) "has" else "have"} probably been cancelled."
        } else {
            ""
        }
        Text(
            text = "${countOf(recurring.size, "charge")} found.$lapsedNote",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
        )

        recurring.forEachIndexed { index, item ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 8.dp))
            RecurringRow(item)
        }
    }
}

/**
 * One recurring charge: "StreamBox [Price up 15%]" over "Monthly · was $12.99, now $14.99 · next Nov 5",
 * with what it costs a month on the right.
 */
@Composable
private fun RecurringRow(item: RecurringCharge) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val price = item.priceChange?.let { change -> "was ${formatMoney(change.from)}, now ${formatMoney(change.to)}" }
        ?: "usually ${formatMoney(item.typicalAmount)}"
    // Never print a date that has passed as "next": a late charge is "due", a lapsed one shows when it last came.
    val whenText = when {
        item.isLapsed -> "last charged ${formatShortDate(item.lastDate)}"
        item.isOverdue -> "due ${formatShortDate(item.nextDate)}, not charged yet"
        else -> "next ${formatShortDate(item.nextDate)}"
    }
    val cadence = item.cadence.replaceFirstChar { letter -> letter.uppercase() }

    Row {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = item.merchant, style = type.rowTitle, color = colors.text)
                item.priceChange?.let { change ->
                    FlagPill(if (change.percent >= 0) "Price up ${change.percent}%" else "Price down ${-change.percent}%")
                }
                if (item.isNew) FlagPill("New")
                if (item.isLapsed) FlagPill("Probably cancelled")
            }
            Text(text = "$cadence · $price · $whenText", style = type.secondary, color = colors.muted, modifier = Modifier.hiddenWhenPrivate())
        }
        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
            AmountText(text = formatMoney(item.monthlyCost))
            Text(text = "a month", style = type.caption, color = colors.faint)
        }
    }
}
