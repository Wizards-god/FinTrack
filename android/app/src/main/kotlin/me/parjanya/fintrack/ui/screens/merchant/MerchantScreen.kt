// One merchant's page: how much you've spent there, how often you go, how that changed month by month,
// and every purchase. Opened from Insights, Compare and the detail sheet.
// The same page as the website's (public/js/views/merchant.js), laid out for a phone: the big number
// on top, four small figure tiles, the "What could that have been?" strip, what the page knows about it
// recurring, a column per month, and the purchases newest first under a card for each month.

package me.parjanya.fintrack.ui.screens.merchant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.DEFAULT_COMPARISONS
import me.parjanya.fintrack.core.finance.MerchantDetail
import me.parjanya.fintrack.core.finance.MerchantMonth
import me.parjanya.fintrack.core.finance.RecurringCharge
import me.parjanya.fintrack.core.finance.comparisonFor
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.isCompareCategory
import me.parjanya.fintrack.core.finance.merchantDetail
import me.parjanya.fintrack.core.finance.merchantKey
import me.parjanya.fintrack.core.finance.spendingIn
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.core.format.splitMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardHeader
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.SetApartLines
import me.parjanya.fintrack.ui.components.SectionHeader
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.screens.activity.ActivityFilters
import me.parjanya.fintrack.ui.screens.activity.filtersAsQuery
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import java.time.LocalDate
import java.time.YearMonth

/** The chart shows up to a year; the purchases underneath have everything. */
private const val MONTHS_IN_CHART = 12

/** 365.25 days divided by 12 months. */
private const val AVERAGE_DAYS_IN_MONTH = 30.44

// How the "How often" tile words the visits per month (see visitsPerMonthText).
/** 1.5 or more a month reads as "About 2× a month", "About 5× a month"... */
private const val FEW_TIMES_A_MONTH_FROM = 1.5

/** 0.75 up to 1.5 reads as "About once a month"; below that it's counted per year. */
private const val ONCE_A_MONTH_FROM = 0.75

/** Several visits a day: keeps the visits-per-month sum away from dividing by zero. */
private const val SHORTEST_GAP_DAYS = 0.1

/** How tall the month-by-month columns are. */
private val CHART_HEIGHT = 150.dp

/** What the website shows when a day's spending is under half a cent: nothing. */
private const val LESS_THAN_HALF_A_CENT = 0.004

/**
 * One merchant's page.
 *
 * @param merchant the merchant's name or key; the page looks it up by key, so any spelling of the place works
 */
@Composable
fun MerchantScreen(page: PageContext, merchant: String) {
    val database = page.database
    val today = page.today

    val detail = remember(database, merchant) { merchantDetail(database, merchantKey(merchant)) }
    val recurring = remember(database, today, detail) {
        if (detail == null) null else findRecurring(database, today).firstOrNull { charge -> charge.key == detail.key }
    }

    // A link to a place that isn't in your spending (an old link, or a name that changed).
    if (detail == null) {
        FinTrackScreen(
            title = "Merchant",
            subtitle = "Nothing to show",
            onBack = page.actions.goBack,
            actions = { StandardBarActions(page) },
        ) {
            item(key = "unknown") {
                Card {
                    EmptyState(
                        title = "No purchases here",
                        message = "Nothing in your spending matches this place. Its name may have changed since this link was made.",
                    )
                }
            }
        }
        return
    }

    val colors = FinTrackTheme.colors
    val groupColor = colors.paletteColor(groupPaletteSlot(detail.group))

    // The strip is only for places that are a choice (not rent or groceries), and only when something fits.
    val comparison = remember(detail, page.settings) {
        if (!isCompareCategory(detail.category, detail.group)) {
            null
        } else {
            comparisonFor(detail.total, page.settings.comparisons ?: DEFAULT_COMPARISONS, seed = "merchant:${detail.key}")
        }
    }

    // Every transaction, newest first, split into one list per month (the detail's list is already newest first).
    val transactionsByMonth = remember(detail) { detail.transactions.groupBy { transaction -> transaction.month } }

    FinTrackScreen(
        title = detail.merchant,
        subtitle = subtitleText(detail, today),
        onBack = page.actions.goBack,
        actions = { StandardBarActions(page) },
    ) {
        item(key = "spent") { SpentCard(detail, today, onOpenTransaction = page.actions.openTransaction) }
        item(key = "tiles") { FigureTiles(detail) }

        if (comparison != null) {
            item(key = "comparison") {
                Card {
                    Text(
                        text = "All time here: about ${comparison.count} ${comparison.name}.",
                        style = FinTrackTheme.type.body,
                        color = colors.text,
                        modifier = Modifier.hiddenWhenPrivate(),
                    )
                }
            }
        }

        if (recurring != null) item(key = "recurring") { RecurringCard(recurring) }

        item(key = "months") { MonthByMonthCard(detail.byMonth.takeLast(MONTHS_IN_CHART), detail.category, groupColor) }

        item(key = "purchases-heading") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SectionHeader("Every purchase")
                Text(
                    text = "Newest first · refunds, one-time, housing and cancelled charges included",
                    style = FinTrackTheme.type.secondary,
                    color = colors.faint,
                    modifier = Modifier.padding(horizontal = Metrics.textMargin - Metrics.screenMargin),
                )
            }
        }

        // One card per month keeps a long history scrolling smoothly: only the cards on screen are built.
        for ((month, transactionsThatMonth) in transactionsByMonth) {
            item(key = "month-$month") {
                MonthPurchasesCard(page, month, transactionsThatMonth)
            }
        }

        item(key = "activity-link") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                // The same search as the website's link: every purchase here since the first one.
                val search = "merchant:\"${detail.merchant}\" from:${detail.firstDate}"
                CardLink(
                    text = "Search in Activity",
                    onClick = { page.actions.open(Route.Activity(query = filtersAsQuery(ActivityFilters(search = search)))) },
                )
            }
        }
    }
}

/** What a place with no regular purchases has instead: "one-time purchases", "housing payments" or both. */
private fun onlySetApartWords(detail: MerchantDetail): String {
    if (detail.oneTime != 0.0 && detail.housing != 0.0) return "one-time and housing purchases"
    return if (detail.housing != 0.0) "housing payments" else "one-time purchases"
}

/** "Dining Out · 14 visits since Jul 22", "Dining Out · refunds only" or "Travel · one-time purchases only". */
private fun subtitleText(detail: MerchantDetail, today: LocalDate): String {
    if (detail.count == 0 && (detail.oneTime != 0.0 || detail.housing != 0.0)) return "${detail.category} · ${onlySetApartWords(detail)} only"
    if (detail.count == 0) return "${detail.category} · refunds only"
    return "${detail.category} · ${countOf(detail.count, "visit")} since ${shortDateWithYear(detail.firstDate, today)}"
}

/** "Jul 22", or "Jul 22, 2025" when the day isn't in the current year. */
private fun shortDateWithYear(date: LocalDate, today: LocalDate): String {
    return if (date.year == today.year) formatShortDate(date) else "${formatShortDate(date)}, ${date.year}"
}

/* -------------------------------------------------------------------------- */
/* The big number and the four tiles                                          */
/* -------------------------------------------------------------------------- */

/** The big number: everything spent here, with this month's part and the biggest purchase underneath. */
@Composable
private fun SpentCard(detail: MerchantDetail, today: LocalDate, onOpenTransaction: (Transaction) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val amount = splitMoney(detail.total)

    val thisMonth = detail.byMonth.firstOrNull { entry -> entry.month == YearMonth.from(today) }
    val largest = detail.largest

    Card {
        Text(text = "Spent here, all time", style = type.secondary.copy(fontWeight = FontWeight.Medium), color = colors.muted)

        // "$757" large with ".73" smaller beside it, sharing a baseline.
        Row(modifier = Modifier.padding(top = 4.dp).hiddenWhenPrivate()) {
            Text(text = amount.whole, style = type.heroNumber, color = colors.text, modifier = Modifier.alignByBaseline())
            Text(text = amount.cents, style = type.heroCents, color = colors.muted, modifier = Modifier.alignByBaseline())
        }

        // One-time purchases and housing are not in "Spent here"; they are named under it when there are any.
        SetApartLines(oneTime = detail.oneTime, housing = detail.housing, modifier = Modifier.padding(top = 4.dp))

        if (thisMonth != null) {
            Text(
                text = "${formatMoney(thisMonth.total)} in ${formatMonthName(thisMonth.month)}",
                style = type.secondary,
                color = colors.muted,
                modifier = Modifier.padding(top = 8.dp).hiddenWhenPrivate(),
            )
        }

        // The biggest purchase opens in the detail sheet.
        if (largest != null) {
            Text(
                text = "Biggest ${formatMoney(spendingIn(largest))} on ${formatShortDate(largest.date)} ›",
                style = type.secondary,
                color = colors.accent,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .pressable(onClickLabel = "Open the biggest purchase", onClick = { onOpenTransaction(largest) })
                    .padding(vertical = 4.dp)
                    .hiddenWhenPrivate(),
            )
        }
    }
}

/** The four small figures, two to a row: Visits, Average, How often, Share of spending. */
@Composable
private fun FigureTiles(detail: MerchantDetail) {
    val visits = visitsTile(detail)
    val average = averageTile(detail)
    val howOften = howOftenTile(detail)
    val share = shareTile(detail)

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap),
        ) {
            FigureTile(visits, Modifier.weight(1f).fillMaxHeight())
            FigureTile(average, Modifier.weight(1f).fillMaxHeight())
        }
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap),
        ) {
            FigureTile(howOften, Modifier.weight(1f).fillMaxHeight())
            FigureTile(share, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/**
 * What one tile says. [valueIsAmount] and [noteHasAmount] mark the lines that would give away money,
 * so Hide amounts blurs them.
 */
private data class Figure(
    val label: String,
    val value: String,
    val note: String,
    val valueIsAmount: Boolean = false,
    val noteHasAmount: Boolean = false,
)

/** A small figure card: label, number, note. */
@Composable
private fun FigureTile(figure: Figure, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(modifier = modifier, contentPadding = PaddingValues(Metrics.cardPadding - 4.dp)) {
        Text(text = figure.label, style = type.secondary, color = colors.muted)
        if (figure.valueIsAmount) {
            AmountText(text = figure.value, style = type.statNumber, modifier = Modifier.padding(top = 4.dp))
        } else {
            Text(text = figure.value, style = type.statNumber, color = colors.text, modifier = Modifier.padding(top = 4.dp))
        }
        Text(
            text = figure.note,
            style = type.caption,
            color = colors.faint,
            modifier = Modifier.padding(top = 2.dp).then(if (figure.noteHasAmount) Modifier.hiddenWhenPrivate() else Modifier),
        )
    }
}

/** Why a place has no regular purchases to average: only one-time or housing ones, or just a refund. */
private fun noPurchasesNote(detail: MerchantDetail): String {
    return if (detail.oneTime != 0.0 || detail.housing != 0.0) "Only ${onlySetApartWords(detail)}" else "No purchases yet"
}

private fun visitsTile(detail: MerchantDetail): Figure {
    // A place with only a refund on record has no visits; its date is the refund's.
    // A place with only one-time or housing purchases has none either.
    if (detail.count == 0 && (detail.oneTime != 0.0 || detail.housing != 0.0)) {
        val what = if (detail.oneTime != 0.0) "One-time purchase" else "Housing payment"
        return Figure("Visits", "0", "$what on ${formatShortDate(detail.lastDate)}")
    }
    if (detail.count == 0) return Figure("Visits", "0", "Refund on ${formatShortDate(detail.lastDate)}")
    return Figure("Visits", detail.count.toString(), "Latest on ${formatShortDate(detail.lastDate)}")
}

private fun averageTile(detail: MerchantDetail): Figure {
    if (detail.count == 0) return Figure("Average", "—", noPurchasesNote(detail))
    return Figure(
        label = "Average",
        value = formatMoney(detail.averageTicket),
        note = "Median ${formatMoney(detail.medianTicket)}",
        valueIsAmount = true,
        noteHasAmount = true,
    )
}

/**
 * How often you go: "Every 6 days", with "About 5× a month" underneath.
 * Both lines come from the average gap between visits, so they always agree.
 */
private fun howOftenTile(detail: MerchantDetail): Figure {
    if (detail.count == 0) return Figure("How often", "—", noPurchasesNote(detail))
    val averageDaysBetween = detail.averageDaysBetween
    if (averageDaysBetween == null) return Figure("How often", "Once so far", "On ${formatShortDate(detail.firstDate)}")

    // Every visit on the same day: there's no rhythm to describe yet.
    if (detail.firstDate == detail.lastDate) {
        return Figure("How often", "All on one day", "${countOf(detail.count, "visit")} on ${formatShortDate(detail.firstDate)}")
    }

    // Math.round rounds halves up, like JavaScript's.
    val days = Math.round(averageDaysBetween).toInt()
    val value = if (days <= 1) "Every day or so" else "Every $days days"
    val visitsPerMonth = AVERAGE_DAYS_IN_MONTH / maxOf(averageDaysBetween, SHORTEST_GAP_DAYS)
    return Figure("How often", value, visitsPerMonthText(visitsPerMonth))
}

/** 5.2 → "About 5× a month", 1.1 → "About once a month", 0.3 → "About 4× a year". */
private fun visitsPerMonthText(visitsPerMonth: Double): String {
    if (visitsPerMonth >= FEW_TIMES_A_MONTH_FROM) return "About ${Math.round(visitsPerMonth)}× a month"
    if (visitsPerMonth >= ONCE_A_MONTH_FROM) return "About once a month"

    val visitsPerYear = maxOf(Math.round(visitsPerMonth * 12), 1L)
    return if (visitsPerYear == 1L) "About once a year" else "About $visitsPerYear× a year"
}

/** This merchant's part of all your spending, and where it ranks: "12%", "#2 of 23 places". */
private fun shareTile(detail: MerchantDetail): Figure {
    // A place with only one-time or housing purchases isn't in regular spending at all, so it has no share or rank.
    if (detail.rank == 0) return Figure("Share of spending", "—", "Not in regular spending")
    return Figure(
        label = "Share of spending",
        value = formatShare(detail.shareOfSpending),
        note = "#${detail.rank} of ${countOf(detail.merchantCount, "place")}",
        valueIsAmount = true,
    )
}

/** 0.123 → "12%". Anything above zero but under half a percent shows as "<1%" rather than a misleading "0%". */
private fun formatShare(share: Double): String {
    val percent = share * 100
    if (percent > 0 && percent < 0.5) return "<1%"
    return "${Math.round(percent)}%"
}

/* -------------------------------------------------------------------------- */
/* Recurring                                                                  */
/* -------------------------------------------------------------------------- */

/** What the app knows about this place charging you on a schedule: how often, how much, and when next. */
@Composable
private fun RecurringCard(item: RecurringCharge) {
    // The price, with what changed when it did.
    val priceChange = item.priceChange
    val priceText = if (priceChange != null) {
        "was ${formatMoney(priceChange.from)}, now ${formatMoney(priceChange.to)}"
    } else {
        "usually ${formatMoney(item.typicalAmount)}"
    }
    // Never print a date that has passed as "next": a late charge is "due", a lapsed one shows when it last came.
    val whenLabel: String
    val whenValue: String
    when {
        item.isLapsed -> {
            whenLabel = "Last charged"
            whenValue = formatShortDate(item.lastDate)
        }
        item.isOverdue -> {
            whenLabel = "Due"
            whenValue = "${formatShortDate(item.nextDate)}, not charged yet"
        }
        else -> {
            whenLabel = "Next charge"
            whenValue = formatShortDate(item.nextDate)
        }
    }

    Card(
        title = "Comes back on a schedule",
        subtitle = if (item.isLapsed) "Probably cancelled" else "Found across all your history",
    ) {
        LabelValueRow(label = "How often", value = item.cadence.replaceFirstChar { letter -> letter.uppercase() })
        LabelValueRow(label = "Price", value = priceText, isAmount = true)
        LabelValueRow(label = "Costs about", value = "${formatMoney(item.monthlyCost)} a month", isAmount = true)
        LabelValueRow(label = whenLabel, value = whenValue)
    }
}

/* -------------------------------------------------------------------------- */
/* Month by month                                                             */
/* -------------------------------------------------------------------------- */

/** One column per month in the merchant's group color, with the month's name under it. */
@Composable
private fun MonthByMonthCard(months: List<MerchantMonth>, categoryName: String, color: Color) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // Columns are as tall as the month's spending compared with the biggest month. A month where
    // refunds outweighed purchases would be negative; it's drawn as zero.
    val biggestMonth = months.maxOfOrNull { entry -> entry.total } ?: 0.0
    val scale = maxOf(biggestMonth, 0.01)

    Card(title = "Month by month", subtitle = "Spending here each month, refunds taken off") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(CHART_HEIGHT)
                .hiddenWhenPrivate(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (entry in months) {
                val fraction = (maxOf(entry.total, 0.0) / scale).toFloat().coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            contentDescription = "${formatMonthAndYear(entry.month)}: ${formatMoney(entry.total)}, ${countOf(entry.count, "visit")}"
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(fraction)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(color),
                    )
                }
            }
        }

        // The month's short name under each column.
        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (entry in months) {
                Text(
                    text = formatShortMonthName(entry.month),
                    style = type.caption,
                    color = colors.faint,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // The tallest month, in words, since a phone has no hover to read a column's amount from.
        val busiest = months.maxByOrNull { entry -> entry.total }
        if (busiest != null && busiest.total > LESS_THAN_HALF_A_CENT) {
            Text(
                text = "Most in ${formatMonthAndYear(busiest.month)}: ${formatMoney(busiest.total)} over ${countOf(busiest.count, "visit")}",
                style = type.secondary,
                color = colors.muted,
                modifier = Modifier.padding(top = 12.dp).hiddenWhenPrivate(),
            )
        }

        // The legend: the color is the category's group.
        Row(
            modifier = Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ColorDot(color)
            Text(text = categoryName, style = type.caption, color = colors.muted)
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Every purchase                                                             */
/* -------------------------------------------------------------------------- */

/** One month's purchases here, with what you spent that month on its heading. */
@Composable
private fun MonthPurchasesCard(page: PageContext, month: YearMonth, transactionsThatMonth: List<Transaction>) {
    val spentThatMonth = remember(transactionsThatMonth) { transactionsThatMonth.sumOf { transaction -> spendingIn(transaction) } }
    val spentText = if (spentThatMonth > LESS_THAN_HALF_A_CENT) "${formatMoney(spentThatMonth)} spent" else ""

    Card(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 8.dp)) {
        // The heading is set in to line up with the rows' text, which sits 8dp inside the card's padding.
        CardHeader(
            title = formatMonthAndYear(month),
            action = if (spentText.isNotEmpty()) {
                { MonthSpentLabel(spentText) }
            } else {
                null
            },
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
        )
        for (transaction in transactionsThatMonth) {
            TransactionRow(
                database = page.database,
                transaction = transaction,
                onClick = { page.actions.openTransaction(transaction) },
                showDate = true,
            )
        }
    }
}

/** "$212.40 spent", gray, at the right of a month's heading. */
@Composable
private fun MonthSpentLabel(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.secondary,
        color = FinTrackTheme.colors.muted,
        modifier = Modifier.hiddenWhenPrivate(),
    )
}
