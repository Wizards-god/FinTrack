// Insights: the week in a few lines, where the month is heading, anything unusual, recurring charges
// and subscriptions, top merchants, which days of the week you spend on, "What could that have been?",
// no-spend streaks, "What could that have been?", spending by semester, the PDF report, and links to
// Compare and the Year in review. The same cards, in the same order, as the website's (public/js/views/insights.js).
//
// The time-of-day grid and calendar are the "More patterns" page (ui/screens/patterns); the streaks
// card comes from ui/screens/streaks and the report card from export/.

package me.parjanya.fintrack.ui.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import me.parjanya.fintrack.export.ExportSheet
import me.parjanya.fintrack.export.ReportCard
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.screens.streaks.StreaksInsightCard
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.MonthProjection
import me.parjanya.fintrack.core.finance.UNUSUAL_WINDOW_DAYS
import me.parjanya.fintrack.core.finance.RecurringCharge
import me.parjanya.fintrack.core.finance.SemesterSummary
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.yearsWithData
import me.parjanya.fintrack.core.finance.projectMonthEnd
import me.parjanya.fintrack.core.finance.semesterFromKey
import me.parjanya.fintrack.core.finance.semesterSummaries
import me.parjanya.fintrack.core.finance.spendingByMerchant
import me.parjanya.fintrack.core.finance.spendingByWeekday
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatWholeDollars
import me.parjanya.fintrack.ui.charts.BarRow
import me.parjanya.fintrack.ui.charts.CategoryBars
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.Meter
import me.parjanya.fintrack.ui.components.Pill
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

/** How many merchants the "Top merchants" card lists. */
private const val TOP_MERCHANT_COUNT = 10

/** Top merchants look at the last 90 days (the website's RECENT_DAYS). */
private const val RECENT_DAYS = 90

/** Within this share of last month's total reads as "about the same as" (the website's ABOUT_THE_SAME_SHARE). */
private const val ABOUT_THE_SAME_SHARE = 0.05

/** Amounts smaller than this are floating-point dust, not money. */
private const val DUST = 0.004

/** The weekday names the core code gives short, in full. */
private val WEEKDAY_FULL_NAMES = mapOf(
    "Mon" to "Monday",
    "Tue" to "Tuesday",
    "Wed" to "Wednesday",
    "Thu" to "Thursday",
    "Fri" to "Friday",
    "Sat" to "Saturday",
    "Sun" to "Sunday",
)

/** The days and transactions the "recent" cards look at. */
private data class RecentSpending(
    val from: LocalDate,
    val to: LocalDate,
    val transactions: List<Transaction>,
)

@Composable
fun InsightsScreen(page: PageContext) {
    val colors = FinTrackTheme.colors
    val database = page.database
    val today = page.today
    val thisMonth = YearMonth.from(today)

    val projection = remember(database, today) { projectMonthEnd(database, thisMonth, today) }
    val recurring = remember(database, today) { findRecurring(database, today) }
    val unusual = rememberUnusualActivity(page)
    val recent = remember(database, today) { recentSpending(database, today) }
    // The average for each day of the week over the same recent days as Top merchants.
    val byWeekday = remember(database, recent) { spendingByWeekday(database, recent.transactions, from = recent.from, to = recent.to) }
    val hasYearInReview = remember(database, today) { yearsWithData(database).any { year -> year.value == today.year } }
    val semesters = remember(database, today) { semesterSummaries(database, today) }

    val waitingCount = unusual.needsALook.size
    val subtitle = "As of ${formatShortDate(today)} · " +
        if (waitingCount > 0) "${countOf(waitingCount, "thing")} to look at" else "nothing unusual"

    // The Export sheet (PDF or CSV), open or not.
    var isExporting by rememberSaveable { mutableStateOf(false) }

    FinTrackScreen(
        title = "Insights",
        subtitle = subtitle,
        actions = { StandardBarActions(page) },
    ) {
        item(key = "this-week") { ThisWeekCard(page) }
        item(key = "projection") { ProjectionCard(projection, thisMonth) }
        item(key = "unusual") { UnusualActivityCard(page, unusual) }
        item(key = "recurring") { RecurringCard(page, recurring) }
        item(key = "merchants") { TopMerchantsCard(page, recent) }
        item(key = "weekdays") {
            Card(
                title = "By day of the week",
                subtitle = "What an average Monday, Tuesday… came to ${recentDaysPhrase(recent)}",
                action = { CardLink("More patterns", onClick = { page.actions.open(Route.Patterns) }) },
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
            ) {
                if (byWeekday.all { day -> day.total <= 0 }) {
                    EmptyState(title = "No spending yet", message = "Patterns show up here once there's some history.")
                } else {
                    CategoryBars(
                        rows = byWeekday.map { day ->
                            BarRow(label = WEEKDAY_FULL_NAMES[day.weekday] ?: day.weekday, value = day.averagePerDay, color = colors.paletteColor(1))
                        },
                        // An average a day is not a slice of a whole, so no percentages.
                        showShare = false,
                    )
                }
            }
        }
        item(key = "streaks") { StreaksInsightCard(page) }
        item(key = "comparisons") { ComparisonsCard(page) }
        // Nothing to show by semester until there are transactions.
        if (semesters.isNotEmpty()) {
            item(key = "semesters") { SemesterCard(page, semesters) }
        }
        item(key = "compare") { CompareCard(page) }
        item(key = "report") { ReportCard(page, onExport = { isExporting = true }) }
        if (hasYearInReview) {
            item(key = "year") { YearCard(page, today.year) }
        }
    }

    if (isExporting) {
        ExportSheet(page = page, onDismiss = { isExporting = false })
    }
}

/**
 * The days and transactions the "recent" cards look at: the last 90 days up to today, or less when
 * the history is shorter (days before the first transaction aren't quiet days, they're days with no data).
 */
private fun recentSpending(database: Database, today: LocalDate): RecentSpending {
    val windowStart = today.minusDays((RECENT_DAYS - 1).toLong())
    val firstDay = firstTransactionDate(database) ?: today
    val from = if (windowStart > firstDay) windowStart else firstDay
    val transactions = database.transactions.filter { transaction -> transaction.date >= from && transaction.date <= today }
    return RecentSpending(from = from, to = today, transactions = transactions)
}

/** "Last 90 days", or "Since Jul 20" when the history doesn't reach back that far. */
private fun recentDaysLabel(recent: RecentSpending): String {
    val isFullWindow = recent.from == recent.to.minusDays((RECENT_DAYS - 1).toLong())
    return if (isFullWindow) "Last $RECENT_DAYS days" else "Since ${formatShortDate(recent.from)}"
}

/** "over the last 90 days", or "since Jul 20" when the history doesn't reach back that far. */
private fun recentDaysPhrase(recent: RecentSpending): String {
    val isFullWindow = recent.from == recent.to.minusDays((RECENT_DAYS - 1).toLong())
    return if (isFullWindow) "over the last $RECENT_DAYS days" else "since ${formatShortDate(recent.from)}"
}

/** The places you spent the most at lately, as bars that open each merchant's page. */
@Composable
private fun TopMerchantsCard(page: PageContext, recent: RecentSpending) {
    val colors = FinTrackTheme.colors
    val database = page.database

    val allSpending = remember(database, recent) { summarizeTransactions(database, recent.transactions).spent }
    val topMerchants = remember(database, recent) {
        // A place where refunds cancelled out the spending isn't a "top" place.
        spendingByMerchant(database, recent.transactions).filter { merchant -> merchant.total > DUST }.take(TOP_MERCHANT_COUNT)
    }

    Card(
        title = "Top merchants",
        // The percentages are each place's share of all spending in those days, not just of the ones shown.
        subtitle = "${recentDaysLabel(recent)} · share of all spending",
        action = { CardLink("Compare", onClick = { page.actions.open(Route.Compare()) }) },
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
    ) {
        CategoryBars(
            rows = topMerchants.map { merchant ->
                BarRow(
                    label = merchant.merchant,
                    value = merchant.total,
                    color = colors.paletteColor(groupPaletteSlot(merchant.group)),
                    onClick = { page.actions.open(Route.Merchant(merchant.merchant)) },
                )
            },
            total = allSpending,
        )
    }
}

/**
 * Each unusual item with its buttons. Marked-as-fine ones are only counted here; Review lists them
 * for restoring.
 */
@Composable
private fun UnusualActivityCard(page: PageContext, unusual: UnusualActivity) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(
        title = "Unusual activity",
        subtitle = "Spending from the last $UNUSUAL_WINDOW_DAYS days that stands out · these wait on Review too",
        action = { CardLink("Review", onClick = { page.actions.open(Route.Review) }) },
    ) {
        if (unusual.needsALook.isEmpty()) {
            EmptyState(
                title = "Nothing unusual",
                message = "No surprise charges, doubles or categories running high in the last $UNUSUAL_WINDOW_DAYS days.",
            )
        }
        unusual.needsALook.forEachIndexed { index, anomaly ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 12.dp))
            UnusualItem(page = page, anomaly = anomaly)
        }

        if (unusual.markedFine.isNotEmpty()) {
            val itOrThem = if (unusual.markedFine.size == 1) "it" else "them"
            Text(
                text = "${countOf(unusual.markedFine.size, "item")} marked as fine. You can bring $itOrThem back on Review.",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

/**
 * Regular spending semester by semester, newest first (core's Semesters.kt has where each one starts and
 * ends): what it came to, per day (so far, for the one under way), and any one-time purchases on their
 * own. A semester with one before it that has data opens Compare, that one against this one.
 */
@Composable
private fun SemesterCard(page: PageContext, semesters: List<SemesterSummary>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val canCompare = semesters.any { row -> row.previousKey != null }
    val tapNote = if (canCompare) " Tap one to compare it with the one before it." else ""

    Card(title = "By semester", subtitle = "Regular spending each semester and summer · one-time purchases and housing apart") {
        semesters.forEachIndexed { index, row ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 8.dp))
            SemesterRow(page, row)
        }
        Text(
            text = "Spring is January to May, Summer June and July, Fall August to December.$tapNote",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/**
 * One semester: "Fall 2026 [So far]" over "$24.10 a day over 116 days · + $389.00 one-time · + $1,200.00 housing ·
 * compare with Spring 2026", with its regular spending on the right. Only the amounts hide under Hide amounts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SemesterRow(page: PageContext, row: SemesterSummary) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val previous = semesterFromKey(row.previousKey)

    val details = mutableListOf<SentencePart>()
    if (row.dayCount > 0) {
        details.add(SentencePart(formatMoney(row.spentPerDay), isAmount = true))
        details.add(SentencePart(" a day over ${countOf(row.dayCount, "day")}"))
    }
    if (row.totals.oneTime > DUST) {
        if (details.isNotEmpty()) details.add(SentencePart(" · "))
        details.add(SentencePart("+ "))
        details.add(SentencePart(formatMoney(row.totals.oneTime), isAmount = true))
        details.add(SentencePart(" one-time"))
    }
    if (row.totals.housing > DUST) {
        if (details.isNotEmpty()) details.add(SentencePart(" · "))
        details.add(SentencePart("+ "))
        details.add(SentencePart(formatMoney(row.totals.housing), isAmount = true))
        details.add(SentencePart(" housing"))
    }
    if (previous != null) {
        if (details.isNotEmpty()) details.add(SentencePart(" · "))
        details.add(SentencePart("compare with ${previous.label}"))
    }

    // Only a semester with one before it to compare with can be tapped; the rest are plain rows.
    val tappable = if (previous != null) {
        Modifier.pressable(
            onClickLabel = "Compare with ${previous.label}",
            onClick = { page.actions.open(Route.Compare(first = previous.key, second = row.key)) },
        )
    } else {
        Modifier
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .then(tappable)
            .padding(vertical = 4.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = row.label,
                    style = type.rowTitle,
                    color = colors.text,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                if (row.isCurrent) Pill("So far", colors.muted)
            }
            if (details.isNotEmpty()) {
                SentenceWithAmounts(parts = details, style = type.secondary, color = colors.muted)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            AmountText(text = formatMoney(row.totals.spent))
            Text(text = if (row.isCurrent) "spent so far" else "spent", style = type.caption, color = colors.faint)
        }
    }
}

/** A link to the Compare page. The page lets you pick any two months, two semesters, or any two ranges of days. */
@Composable
private fun CompareCard(page: PageContext) {
    val colors = FinTrackTheme.colors
    val months = page.database.months

    // With one month of data, Compare starts on its first half against its second half.
    val sentence: String
    val buttonText: String
    if (months.size < 2) {
        sentence = "Pick any two stretches of days and see the totals, every category, and the places that changed the most."
        buttonText = "Compare"
    } else {
        val newestName = formatMonthName(months.last())
        val beforeName = formatMonthName(months[months.size - 2])
        sentence = "See how $newestName compares with $beforeName: the totals, every category, and the places that changed the most."
        buttonText = "Compare $beforeName and $newestName"
    }

    Card(title = "Compare", subtitle = "Any two months, semesters or ranges of days, side by side") {
        Text(text = sentence, style = FinTrackTheme.type.body, color = colors.muted)
        FinTrackButton(
            text = buttonText,
            style = ButtonStyle.TONAL,
            // The newest month against the one before it, as the website's link does; with one month of data,
            // Compare starts on its two halves by itself.
            onClick = {
                val route = if (months.size >= 2) Route.Compare(first = months[months.size - 2].toString(), second = months.last().toString()) else Route.Compare()
                page.actions.open(route)
            },
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/** A link to the Year in review page, for the year it is now. */
@Composable
private fun YearCard(page: PageContext, year: Int) {
    Card(title = "Year in review", subtitle = "Your year in numbers") {
        Text(
            text = "The whole year on one page: month by month, where the money went, your top places and subscriptions, and how it compares with last year.",
            style = FinTrackTheme.type.body,
            color = FinTrackTheme.colors.muted,
        )
        FinTrackButton(
            text = "Your $year so far",
            style = ButtonStyle.TONAL,
            onClick = { page.actions.open(Route.Year(year)) },
            modifier = Modifier.padding(top = 12.dp),
        )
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

                // A sentence or two on what the forecast is based on, so it reads as a pace rather than a promise.
                Text(
                    text = projectionMethodText(projection),
                    style = type.secondary,
                    color = colors.faint,
                    modifier = Modifier.padding(top = 8.dp).hiddenWhenPrivate(),
                )
            }
        }
    }
}

/** How the forecast was worked out, in plain words. */
private fun projectionMethodText(projection: MonthProjection): String {
    val monthName = formatMonthName(projection.month)
    if (!projection.usedHistory) {
        return "There isn't much history yet, so this carries $monthName's own pace forward."
    }
    return "Each day left is assumed to cost about what a typical day did lately (${formatMoney(projection.typicalDay)}), " +
        "blended with $monthName's own pace, which counts for more as the month goes on. " +
        "About 4 months in 5 should end inside the likely range."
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
private fun RecurringCard(page: PageContext, recurring: List<RecurringCharge>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(
        title = "Recurring and subscriptions",
        subtitle = "Charges that come back on a schedule, found across all your history",
        action = { CardLink("Subscription watch", onClick = { page.actions.open(Route.Subscriptions) }) },
    ) {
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
            text = "${countOf(recurring.size, "charge")} found.$lapsedNote Tap one to see every payment.",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
        )

        recurring.forEachIndexed { index, item ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 8.dp))
            RecurringRow(page, item)
        }
    }
}

/**
 * One recurring charge: "StreamBox [Price up 15%]" over "Monthly · was $12.99, now $14.99 · next Nov 5",
 * with what it costs a month on the right.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecurringRow(page: PageContext, item: RecurringCharge) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // Only the amounts hide under Hide amounts; the schedule and the dates stay readable.
    val price = item.priceChange?.let { change ->
        listOf(SentencePart("was "), SentencePart(formatMoney(change.from), isAmount = true), SentencePart(", now "), SentencePart(formatMoney(change.to), isAmount = true))
    } ?: listOf(SentencePart("usually "), SentencePart(formatMoney(item.typicalAmount), isAmount = true))
    // Never print a date that has passed as "next": a late charge is "due", a lapsed one shows when it last came.
    val whenText = when {
        item.isLapsed -> "last charged ${formatShortDate(item.lastDate)}"
        item.isOverdue -> "due ${formatShortDate(item.nextDate)}, not charged yet"
        else -> "next ${formatShortDate(item.nextDate)}"
    }
    val cadence = item.cadence.replaceFirstChar { letter -> letter.uppercase() }

    // Both costs are shown. The one that matches the schedule is the big figure (a month for most
    // charges, a year for a yearly bill), and the other sits under it in small print.
    val isYearly = item.cadence == "yearly"
    val mainCost = if (isYearly) item.yearlyCost else item.monthlyCost
    val mainUnit = if (isYearly) "a year" else "a month"
    val otherCost = if (isYearly) item.monthlyCost else item.yearlyCost
    val otherUnit = if (isYearly) "a month" else "a year"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClickLabel = "See every payment", onClick = { page.actions.open(Route.Merchant(item.merchant)) })
            .padding(vertical = 4.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // The pills wrap onto a second line when a long name leaves them no room beside it.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.merchant,
                    style = type.rowTitle,
                    color = colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                // Colours as the website: price up warns, price down is good news, New stands out, Probably cancelled is quiet.
                item.priceChange?.let { change ->
                    if (change.percent < 0) {
                        Pill("Price down ${-change.percent}%", colors.positive)
                    } else {
                        Pill("Price up ${change.percent}%", colors.warning)
                    }
                }
                if (item.isNew) Pill("New", colors.accent)
                if (item.isLapsed) Pill("Probably cancelled", colors.muted)
            }
            SentenceWithAmounts(
                parts = listOf(SentencePart("$cadence · ")) + price + SentencePart(" · $whenText"),
                style = type.secondary,
                color = colors.muted,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            // A charge that has probably stopped is quieter, as on the website.
            AmountText(text = formatMoney(mainCost), color = if (item.isLapsed) colors.muted else colors.text)
            Text(text = mainUnit, style = type.caption, color = colors.faint)
            SentenceWithAmounts(
                parts = listOf(SentencePart(formatMoney(otherCost), isAmount = true), SentencePart(" $otherUnit")),
                style = type.caption,
                color = colors.faint,
            )
        }
    }
}
