// Overview: what you spent this month, how it compares with last month, where it went, and what
// needs a look. The same page as the website's (public/js/views/overview.js), with one line of the
// app's own at the top: "12 new since you last looked" (ui/components/NewMarks.kt).

package me.parjanya.fintrack.ui.screens.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import me.parjanya.fintrack.core.data.setBudgetsChange
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.Anomaly
import me.parjanya.fintrack.core.finance.HOUSING_CATEGORY
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
import me.parjanya.fintrack.core.finance.ONE_TIME_GROUP
import me.parjanya.fintrack.core.finance.Pace
import me.parjanya.fintrack.core.finance.SubscriptionAlert
import me.parjanya.fintrack.core.finance.SubscriptionAlertType
import me.parjanya.fintrack.core.finance.monthlyTotals
import me.parjanya.fintrack.core.finance.netNote
import me.parjanya.fintrack.core.finance.subscriptionWatch
import me.parjanya.fintrack.core.finance.Period
import me.parjanya.fintrack.core.finance.Totals
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.isInPeriod
import me.parjanya.fintrack.core.finance.paceAgainstLastMonth
import me.parjanya.fintrack.core.finance.runningSpendingByDay
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.splitMoney
import me.parjanya.fintrack.core.finance.MonthProjection
import me.parjanya.fintrack.core.finance.projectMonthEnd
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatWholeDollars
import me.parjanya.fintrack.ui.charts.BarRow
import me.parjanya.fintrack.ui.charts.ChartBandPoint
import me.parjanya.fintrack.ui.charts.CategoryBars
import me.parjanya.fintrack.ui.charts.ChartLine
import me.parjanya.fintrack.ui.charts.ChartPoint
import me.parjanya.fintrack.ui.charts.LineChart
import me.parjanya.fintrack.ui.charts.MonthlySpendingCard
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.BannerStack
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.FlaggedRow
import me.parjanya.fintrack.ui.components.LocalNewTransactionIds
import me.parjanya.fintrack.ui.components.NewSinceYouLastLookedLine
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.SetApartLines
import me.parjanya.fintrack.ui.components.PeriodPicker
import me.parjanya.fintrack.ui.components.PeriodSelection
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.components.rememberWaitingOnPhoneBanner
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.screens.ask.AskBox
import me.parjanya.fintrack.ui.screens.streaks.StreakStrip
import me.parjanya.fintrack.ui.screens.insights.rememberUnusualActivity
import me.parjanya.fintrack.ui.screens.insights.unusualSummaryText
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/** How many transactions the Recent card shows. */
private const val RECENT_COUNT = 7

/** How many months the All time view's monthly chart covers (the website's is six too). */
private const val MONTHS_SHOWN = 6

/** How many flagged transactions "Needs a look" previews before sending you to Review. */
private const val FLAGGED_PREVIEW_COUNT = 3

/** How strongly the warning color washes the unusual-activity badge (the same wash as a transaction badge). */
private const val UNUSUAL_BADGE_TINT_ALPHA = 0.16f

/** Amounts smaller than this are floating-point dust, not money. */
private const val DUST = 0.004

@Composable
fun OverviewScreen(page: PageContext) {
    val database = page.database
    val period = page.periodSelection.period
    val today = page.today

    // The sums for the period on screen. Worked out again only when the data or the period changes.
    val transactions = remember(database, period) { database.transactions.filter { transaction -> isInPeriod(transaction, period) } }
    val totals = remember(database, transactions) { summarizeTransactions(database, transactions) }

    // Where the month is heading. Only the month that contains "today" has one.
    val projection = remember(database, period, today) {
        (period as? Period.Month)?.let { monthPeriod -> projectMonthEnd(database, monthPeriod.month, today) }
    }

    val greeting = if (database.ownerName.isNotEmpty()) "Hi ${database.ownerName}, here's" else "Here's"
    val what = when (period) {
        is Period.Month -> formatMonthAndYear(period.month)
        is Period.AllTime -> "everything so far"
    }

    // The budgets sheet, open or not.
    var isEditingBudgets by rememberSaveable { mutableStateOf(false) }

    val waitingOnPhoneNotice = rememberWaitingOnPhoneBanner(page)
    val newCount = LocalNewTransactionIds.current.size

    FinTrackScreen(
        title = "Overview",
        subtitle = "$greeting $what.",
        actions = { StandardBarActions(page) },
    ) {
        if (waitingOnPhoneNotice != null) {
            item(key = "waiting-on-phone") { BannerStack(listOf(waitingOnPhoneNotice)) }
        }
        // Nothing new: no line.
        if (newCount > 0) {
            item(key = "new-since") {
                NewSinceYouLastLookedLine(count = newCount, onOpen = { page.actions.open(Route.Activity(onlyNew = true)) })
            }
        }
        item(key = "period") {
            PeriodPicker(page.periodSelection, database, page.realToday, page.actions.selectPeriod)
        }
        item(key = "spent") {
            SpentHero(
                database, period, totals, today, projection,
                onOpenOneTime = { page.actions.open(Route.Activity(category = ONE_TIME_CATEGORY)) },
                onOpenHousing = { page.actions.open(Route.Activity(category = HOUSING_CATEGORY)) },
            )
        }
        item(key = "stats") { StatTiles(page, totals) }
        // As on the website: a question box, then the no-spend streak, under the figures.
        item(key = "ask") { AskBox(page) }
        item(key = "streak") { StreakStrip(page) }
        item(key = "where-it-went") { WhereItWentCard(page, period, totals) }
        if (period is Period.Month) {
            item(key = "pace") { SpendingPaceCard(database, period.month, today, projection) }
            item(key = "budgets") {
                BudgetsCard(
                    database = database,
                    budgets = page.settings.budgets,
                    month = period.month,
                    today = today,
                    onOpenCategory = { category -> page.actions.open(Route.Activity(category = category)) },
                    onEdit = { isEditingBudgets = true },
                )
            }
        }
        if (period is Period.AllTime) {
            // As on the website, All time has no pace to show, so the last months by group stand in its place.
            item(key = "monthly-spending") {
                MonthlySpendingCard(
                    months = remember(database) { monthlyTotals(database, MONTHS_SHOWN) },
                    subtitle = "By group, last $MONTHS_SHOWN months",
                    onOpenMonth = { month -> page.actions.selectPeriod(PeriodSelection(month)) },
                )
            }
        }
        item(key = "recent") { RecentCard(page, transactions) }
        item(key = "needs-a-look") { NeedsALookCard(page, transactions, totals) }
    }

    if (isEditingBudgets) {
        BudgetSheet(
            database = database,
            budgets = page.settings.budgets,
            today = today,
            onSave = { budgets ->
                page.actions.changeSettings(setBudgetsChange(budgets))
                isEditingBudgets = false
            },
            onDismiss = { isEditingBudgets = false },
        )
    }
}

/* -------------------------------------------------------------------------- */
/* The big number                                                             */
/* -------------------------------------------------------------------------- */

/**
 * Spent this month, how that compares with last month at the same point, how many purchases, and
 * the average per day.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpentHero(
    database: Database,
    period: Period,
    totals: Totals,
    today: LocalDate,
    projection: MonthProjection?,
    onOpenOneTime: () -> Unit,
    onOpenHousing: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val month = (period as? Period.Month)?.month
    val pace = remember(database, month, today) { month?.let { paceAgainstLastMonth(database, it, today) } }
    val daysSoFar = month?.let { if (YearMonth.from(today) == it) today.dayOfMonth else it.lengthOfMonth() }
    val amount = splitMoney(totals.spent)

    Card(contentPadding = androidx.compose.foundation.layout.PaddingValues(24.dp)) {
        Text(
            text = if (month != null) "Spent in ${formatMonthName(month)}" else "Spent all time",
            style = type.secondary.copy(fontWeight = FontWeight.Medium),
            color = colors.muted,
        )

        // "$757" large with ".73" smaller beside it, sharing a baseline.
        Row(modifier = Modifier.padding(top = 4.dp).hiddenWhenPrivate()) {
            Text(text = amount.whole, style = type.heroNumber, color = colors.text, modifier = Modifier.alignByBaseline())
            Text(text = amount.cents, style = type.heroCents, color = colors.muted, modifier = Modifier.alignByBaseline())
        }

        // One-time purchases and housing are left out of the number above, so this says they exist (and opens them).
        SetApartLines(
            oneTime = totals.oneTime,
            housing = totals.housing,
            modifier = Modifier.padding(top = 4.dp),
            onOpenOneTime = onOpenOneTime,
            onOpenHousing = onOpenHousing,
        )

        Spacer(Modifier.height(16.dp))

        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pace != null) PaceComparison(pace)
            Text(text = countOf(totals.purchaseCount, "purchase"), style = type.secondary, color = colors.muted)
            if (daysSoFar != null) {
                Row {
                    AmountText(text = formatMoney(totals.spent / maxOf(daysSoFar, 1)), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.muted)
                    Text(text = "/day", style = type.secondary, color = colors.muted)
                }
            }
            // "On pace for about $1,166 by Oct 31": not for a month that's over, on its last day, or with nothing to go on.
            if (projection != null && projection.daysLeft > 0 && projection.projected >= 0.5) {
                Text(
                    text = "On pace for about ${formatWholeDollars(projection.projected)} by ${formatShortDate(projection.month.atEndOfMonth())}",
                    style = type.secondary,
                    color = colors.muted,
                    modifier = Modifier.hiddenWhenPrivate(),
                )
            }
        }
    }
}

/** "↓ $42.10 (18%) vs September by day 16": green when you've spent less than last month had by now. */
@Composable
private fun PaceComparison(pace: Pace) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val difference = pace.spentSoFar - pace.lastMonthByThen
    val spentLess = difference <= 0
    val percent = if (pace.lastMonthByThen > 0) (abs(difference) / pace.lastMonthByThen * 100).roundToInt() else null
    val size = formatMoney(abs(difference)) + if (percent != null) " ($percent%)" else ""
    val color = if (spentLess) colors.positive else colors.text

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            imageVector = if (spentLess) FinTrackIcons.ArrowDown else FinTrackIcons.ArrowUp,
            contentDescription = if (spentLess) "Less" else "More",
            tint = color,
            modifier = Modifier.size(14.dp),
        )
        AmountText(text = size, style = type.secondary.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = color)
        Text(text = "vs ${formatMonthName(pace.previousMonth)} by day ${pace.day}", style = type.secondary, color = colors.muted)
    }
}

/* -------------------------------------------------------------------------- */
/* Four small figures                                                         */
/* -------------------------------------------------------------------------- */

/** Money in, Net, Spendable and Invested, two to a row. */
@Composable
private fun StatTiles(page: PageContext, totals: Totals) {
    val colors = FinTrackTheme.colors
    val money = remember(page.database) { spendableMoney(page.database) }

    val otherMoneyIn = totals.moneyIn - totals.familySupport
    val familyPart = if (totals.familySupport > 0) "Family Support ${formatMoney(totals.familySupport)}" else "No Family Support"
    val otherPart = if (otherMoneyIn > DUST) " · other ${formatMoney(otherMoneyIn)}" else ""

    val tuitionLeftOut = if (totals.tuitionOut != 0.0) totals.tuitionOut else totals.tuitionIn
    val investedNote = if (tuitionLeftOut != 0.0) "Tuition ${formatMoney(tuitionLeftOut)} left out" else "Not counted as spending"

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
        // IntrinsicSize.Max: both tiles in a row are as tall as the taller one.
        Row(modifier = Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
            StatTile(label = "Money in", value = formatMoney(totals.moneyIn), note = familyPart + otherPart, modifier = Modifier.weight(1f).fillMaxHeight())
            StatTile(
                label = "Net",
                value = formatSignedMoney(totals.net),
                note = netNote(totals.oneTime, totals.housing),
                valueColor = if (totals.net > 0) colors.positive else colors.text,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(modifier = Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
            StatTile(
                label = "Spendable",
                value = formatBalance(money.spendable),
                note = if (money.creditCards.isNotEmpty()) "After ${formatMoney(money.owed)} owed on the card" else "Cash across your accounts",
                valueColor = if (money.spendable > 0) colors.positive else colors.text,
                onClick = { page.actions.open(Route.Spendable) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StatTile(label = "Invested", value = formatMoney(totals.invested), note = investedNote, modifier = Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** A small figure card: label, number, note. */
@Composable
private fun StatTile(
    label: String,
    value: String,
    note: String,
    modifier: Modifier = Modifier,
    valueColor: Color = FinTrackTheme.colors.text,
    onClick: (() -> Unit)? = null,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(modifier = modifier, onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Text(text = label, style = type.secondary.copy(fontWeight = FontWeight.Medium), color = colors.muted)
        AmountText(text = value, style = type.statNumber, color = valueColor, modifier = Modifier.padding(top = 2.dp))
        // The note names amounts too ("Family Support $800.00"), so it hides with them.
        Text(text = note, style = type.caption, color = colors.faint, modifier = Modifier.padding(top = 2.dp).hiddenWhenPrivate())
    }
}

/* -------------------------------------------------------------------------- */
/* Where it went                                                              */
/* -------------------------------------------------------------------------- */

/** One bar per category, biggest first; each opens that category in Activity. */
@Composable
private fun WhereItWentCard(page: PageContext, period: Period, totals: Totals) {
    val colors = FinTrackTheme.colors
    val rows = totals.spentByCategory.entries
        .filter { (_, amount) -> amount > DUST }
        .sortedByDescending { (_, amount) -> amount }
        .map { (category, amount) ->
            BarRow(
                label = category,
                value = amount,
                color = colors.paletteColor(groupPaletteSlot(page.database.groupOf(category))),
                onClick = { page.actions.open(Route.Activity(category = category)) },
            )
        }

    Card(
        title = "Where it went",
        subtitle = if (period is Period.Month) "Spending by category" else "Spending by category, all time",
        action = { CardLink("All activity", onClick = { page.actions.open(Route.Activity()) }) },
        // The rows bring their own side padding, so they can light up edge to edge when pressed.
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
    ) {
        // One-time purchases and housing get a row of their own after the regular categories, apart from their shares.
        val apartRows = listOf(
            Triple(ONE_TIME_CATEGORY, totals.oneTime, ONE_TIME_GROUP),
            Triple(HOUSING_CATEGORY, totals.housing, HOUSING_CATEGORY),
        ).filter { (_, amount, _) -> amount > DUST }.map { (category, amount, group) ->
            BarRow(
                label = category,
                value = amount,
                color = colors.paletteColor(groupPaletteSlot(group)),
                onClick = { page.actions.open(Route.Activity(category = category)) },
                hatched = true,
            )
        }
        CategoryBars(rows = rows, total = totals.spent, apart = apartRows)
    }
}

/* -------------------------------------------------------------------------- */
/* Spending pace                                                              */
/* -------------------------------------------------------------------------- */

/** Running totals through the month, this month against last month. */
@Composable
private fun SpendingPaceCard(database: Database, month: YearMonth, today: LocalDate, projection: MonthProjection?) {
    val colors = FinTrackTheme.colors
    val previousMonth = month.minusMonths(1)

    val thisMonth = remember(database, month, today) { runningSpendingByDay(database, month, today) }
    val lastMonth = remember(database, month, today) {
        if (previousMonth in database.months) runningSpendingByDay(database, previousMonth, today) else emptyList()
    }

    val subtitle = if (projection != null) "Running total through the month, and where it's heading" else "Running total through the month"
    Card(title = "Spending pace", subtitle = subtitle) {
        if (thisMonth.isEmpty()) {
            EmptyState(title = "Nothing yet", message = "This month hasn't started.")
            return@Card
        }

        // Last month in neutral gray underneath, this month in blue on top.
        val lines = buildList {
            if (lastMonth.isNotEmpty()) {
                add(ChartLine(formatMonthName(previousMonth), colors.paletteColor(0), lastMonth.map { ChartPoint(it.day, it.value) }, isMuted = true))
            }
            add(ChartLine(formatMonthName(month), colors.paletteColor(1), thisMonth.map { ChartPoint(it.day, it.value) }))
            if (projection != null) {
                add(ChartLine("Projected", colors.paletteColor(1), projection.path.map { ChartPoint(it.day, it.value) }, isDashed = true))
            }
        }

        LineChart(
            lines = lines,
            band = projection?.path?.map { point -> ChartBandPoint(point.day, point.low, point.high) },
            dayCount = month.lengthOfMonth(),
            dayLabel = { day -> "${formatShortMonthName(month)} $day" },
        )
    }
}

/* -------------------------------------------------------------------------- */
/* Recent, and what needs a look                                              */
/* -------------------------------------------------------------------------- */

@Composable
private fun RecentCard(page: PageContext, transactions: List<Transaction>) {
    val recent = transactions.filter { transaction -> !transaction.isExcluded }.take(RECENT_COUNT)

    Card(
        title = "Recent",
        subtitle = "Spending and money in · transfers are on the Activity tab",
        action = { CardLink("See all", onClick = { page.actions.open(Route.Activity()) }) },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 10.dp),
    ) {
        if (recent.isEmpty()) {
            EmptyState(title = "Quiet period", message = "No transactions here.")
        }
        for (transaction in recent) {
            TransactionRow(page.database, transaction, onClick = { page.actions.openTransaction(transaction) }, showDate = true)
        }
    }
}

/**
 * One row standing for all the unusual activity, styled like a transaction row and opening Review,
 * where each item is listed: "5 unusual things" over "1 possible duplicate, 1 large purchase...".
 */
@Composable
private fun UnusualActivityRow(unusual: List<Anomaly>, onClick: () -> Unit) {
    AlertSummaryRow(
        count = unusual.size,
        title = countOf(unusual.size, "unusual thing"),
        summary = unusualSummaryText(unusual),
        clickLabel = "Review",
        onClick = onClick,
    )
}

/**
 * One row standing for all the subscription alerts, opening Subscription watch: "2 subscription alerts"
 * over "1 price rise and 1 trial ended".
 */
@Composable
private fun SubscriptionAlertRow(alerts: List<SubscriptionAlert>, onClick: () -> Unit) {
    AlertSummaryRow(
        count = alerts.size,
        title = countOf(alerts.size, "subscription alert"),
        summary = subscriptionAlertSummaryText(alerts),
        clickLabel = "Subscription watch",
        onClick = onClick,
    )
}

/**
 * How each kind of subscription alert is named in the one-line summary: one, then several.
 * The order here is the order the summary lists them in (the same as the website's).
 */
private val ALERT_TYPE_NAMES = listOf(
    SubscriptionAlertType.PRICE_UP to ("price rise" to "price rises"),
    SubscriptionAlertType.TRIAL_ENDED to ("trial ended" to "trials ended"),
    SubscriptionAlertType.NEW to ("new subscription" to "new subscriptions"),
    SubscriptionAlertType.STILL_CHARGING to ("charge after cancelling" to "charges after cancelling"),
)

/** "1 price rise and 1 trial ended", "2 new subscriptions", "1 price rise, 1 trial ended and 1 new subscription". */
private fun subscriptionAlertSummaryText(alerts: List<SubscriptionAlert>): String {
    val parts = mutableListOf<String>()
    for ((type, names) in ALERT_TYPE_NAMES) {
        val count = alerts.count { alert -> alert.type == type }
        if (count > 0) parts.add("$count ${if (count == 1) names.first else names.second}")
    }
    if (parts.size < 2) return parts.joinToString("")
    return "${parts.dropLast(1).joinToString(", ")} and ${parts.last()}"
}

/**
 * A row styled like a transaction row: a round warning badge holding a number, a title over a
 * one-line summary, and an arrow. Used for the unusual-activity and subscription-alert rows.
 */
@Composable
private fun AlertSummaryRow(count: Int, title: String, summary: String, clickLabel: String, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClickLabel = clickLabel, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The round badge, washed in the warning color, with how many there are.
        Box(
            modifier = Modifier
                .size(Metrics.rowIcon)
                .clip(CircleShape)
                .background(colors.warning.copy(alpha = UNUSUAL_BADGE_TINT_ALPHA)),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = count.toString(), style = type.secondary.copy(fontWeight = FontWeight.SemiBold), color = colors.warning)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = type.rowTitle, color = colors.text)
            Text(text = summary, style = type.secondary, color = colors.muted)
        }
        Icon(imageVector = FinTrackIcons.Next, contentDescription = null, tint = colors.faint, modifier = Modifier.size(18.dp))
    }
}

/**
 * Unusual activity (one row for all of it), subscription alerts (one row), flagged items (from any month),
 * money in by source, and the tuition note when there's a tuition wire.
 */
@Composable
private fun NeedsALookCard(page: PageContext, transactions: List<Transaction>, totals: Totals) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val database = page.database

    val flagged = remember(database) { database.transactions.filter { transaction -> transaction.flag != null } }
    val unusual = rememberUnusualActivity(page).needsALook
    val refused = page.failedEdits // changes and notes the nightly sync couldn't apply (shown on Review)

    // The alerts Subscription watch is showing, worked out the same way it does.
    val subscriptionAlerts = remember(database, page.today, page.settings) {
        subscriptionWatch(
            database = database,
            today = page.today,
            marks = page.settings.subscriptionMarks,
            dismissed = page.settings.dismissed,
        ).alerts
    }

    // "1 change couldn't be applied · 2 items Claude couldn't settle alone · 5 unusual things to check · 1 subscription alert"
    val waiting = mutableListOf<String>()
    if (refused.isNotEmpty()) waiting.add("${countOf(refused.size, "change")} couldn't be applied")
    if (flagged.isNotEmpty()) waiting.add("${countOf(flagged.size, "item")} Claude couldn't settle alone")
    if (unusual.isNotEmpty()) waiting.add("${countOf(unusual.size, "unusual thing")} to check")
    // The Review link is only for things that are in Review, so this is decided before the alerts are added.
    val hasReviewItems = waiting.isNotEmpty()
    if (subscriptionAlerts.isNotEmpty()) waiting.add(countOf(subscriptionAlerts.size, "subscription alert"))
    val subtitle = if (waiting.isNotEmpty()) waiting.joinToString(" · ") else "Nothing waiting on you"

    Card(
        title = "Needs a look",
        subtitle = subtitle,
        // The Review link is only for things that are in Review.
        action = if (hasReviewItems) {
            { CardLink("Review", onClick = { page.actions.open(Route.Review) }) }
        } else {
            null
        },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 14.dp),
    ) {
        // One row stands for all the unusual activity; Review lists each item.
        if (unusual.isNotEmpty()) UnusualActivityRow(unusual, onClick = { page.actions.open(Route.Review) })
        if (subscriptionAlerts.isNotEmpty()) SubscriptionAlertRow(subscriptionAlerts, onClick = { page.actions.open(Route.Subscriptions) })

        for (transaction in flagged.take(FLAGGED_PREVIEW_COUNT)) {
            FlaggedRow(page, transaction)
        }

        val moneyInSources = totals.moneyInByCategory.entries.sortedByDescending { (_, amount) -> amount }
        if (moneyInSources.isNotEmpty()) {
            Column(modifier = Modifier.padding(horizontal = 8.dp).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "Money in, by source", style = type.secondary.copy(fontWeight = FontWeight.SemiBold), color = colors.muted)
                for ((category, amount) in moneyInSources) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(text = category, style = type.body, color = colors.text, modifier = Modifier.weight(1f))
                        AmountText(text = formatMoney(amount))
                    }
                }
            }
        }

        // A wire that was split into tuition and Family Support carries a note explaining the split.
        val tuitionWire = transactions.firstOrNull { transaction ->
            transaction.amount > 0 && transaction.split?.any { part -> part.kind == Kind.TUITION } == true
        }
        if (tuitionWire != null && tuitionWire.note.isNotEmpty()) {
            NoteBox(modifier = Modifier.padding(horizontal = 8.dp).padding(top = 14.dp)) {
                Text(text = "Tuition pass-through", style = type.secondary.copy(fontWeight = FontWeight.SemiBold), color = colors.text)
                Text(text = tuitionWire.note, style = type.secondary, color = colors.muted, modifier = Modifier.hiddenWhenPrivate())
            }
        }
    }
}
