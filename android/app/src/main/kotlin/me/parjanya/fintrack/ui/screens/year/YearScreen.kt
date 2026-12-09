// Year in review: a calendar year of spending on one page. The totals, month by month, where the
// money went, the places you went to most, a few highlights, your subscriptions and, when there is
// data for it, how the year compares with the one before. The same page as the website's
// (public/js/views/year.js); the numbers come from core finance/Year.kt.
//
// The data may start partway through a year, and the current year is still under way, so the page
// always says which days it covers ("so far", "since Jul 3"), and averages are per day covered.
//
// The website's "Export" button is the Download button in the top bar: it opens the export
// sheet (export/ExportSheet.kt) set to the year on screen.

package me.parjanya.fintrack.ui.screens.year

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.DEFAULT_COMPARISONS
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
import me.parjanya.fintrack.core.finance.netNote
import me.parjanya.fintrack.core.finance.PreviousYear
import me.parjanya.fintrack.core.finance.YearReview
import me.parjanya.fintrack.core.finance.YearSubscription
import me.parjanya.fintrack.core.finance.comparisonFor
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.yearInReview
import me.parjanya.fintrack.core.finance.yearsWithData
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.splitMoney
import me.parjanya.fintrack.export.ExportSheet
import me.parjanya.fintrack.ui.charts.BarRow
import me.parjanya.fintrack.ui.charts.CategoryBars
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.BarIconButton
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.FlagPill
import me.parjanya.fintrack.ui.components.SetApartLines
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.screens.activity.ActivityFilters
import me.parjanya.fintrack.ui.screens.activity.filtersAsQuery
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import java.time.LocalDate
import java.time.Year
import kotlin.math.abs

/** A change of less than this many percent reads as "about the same". */
private const val ABOUT_THE_SAME_PERCENT = 2

/**
 * The year to show: the one asked for if there is data for it, otherwise this year, or the newest
 * year with data when this year has none. Null when there is no data at all.
 *
 * @param years the years with data, newest first
 */
private fun chosenYear(years: List<Year>, requestedYear: Int?, today: LocalDate): Year? {
    val requested = years.firstOrNull { year -> year.value == requestedYear }
    if (requested != null) return requested

    val thisYear = years.firstOrNull { year -> year.value == today.year }
    if (thisYear != null) return thisYear

    return years.firstOrNull()
}

/**
 * The year in review.
 *
 * @param year the year to show, e.g. 2025; null (or a year with no data) shows this year, or the
 *   newest one that has data
 */
@Composable
fun YearScreen(page: PageContext, year: Int?) {
    val database = page.database
    val today = page.today

    // The year chips switch the year in place, so Back leaves the page rather than stepping through years.
    var pickedYear by rememberSaveable { mutableStateOf(year) }
    var isExporting by rememberSaveable { mutableStateOf(false) }

    val years = remember(database) { yearsWithData(database) }
    val shownYear = chosenYear(years, pickedYear, today)
    val review = remember(database, shownYear, today) { shownYear?.let { chosen -> yearInReview(database, chosen, today) } }

    if (shownYear == null || review == null) {
        FinTrackScreen(
            title = "Year in review",
            subtitle = if (years.isEmpty()) "No data yet" else null,
            onBack = page.actions.goBack,
            actions = { StandardBarActions(page) },
        ) {
            item(key = "empty") {
                Card {
                    EmptyState(title = "Nothing to look back on yet", message = "Once FinTrack has some spending, the year shows up here.")
                }
            }
        }
        return
    }

    // "Your 2026 so far came to about 27 movie tickets." Nothing when no comparison fits.
    val comparisons = page.settings.comparisons ?: DEFAULT_COMPARISONS
    val comparisonSentence = remember(review, comparisons, today) { yearComparisonSentence(review, comparisons, today) }

    FinTrackScreen(
        title = "Year in review",
        subtitle = formatDateRange(review.coveredFrom, review.coveredTo),
        onBack = page.actions.goBack,
        actions = {
            BarIconButton(icon = FinTrackIcons.Download, label = "Export ${shownYear.value}", onClick = { isExporting = true })
            // Hide amounts and Review stay in reach: this page is full of big figures.
            StandardBarActions(page, showExport = false)
        },
    ) {
        if (years.size > 1) {
            item(key = "year-picker") { YearPicker(years, shownYear, onPick = { picked -> pickedYear = picked.value }) }
        }
        item(key = "hero") { HeroCard(review) }
        item(key = "stats") { StatTiles(review) }
        item(key = "months") { MonthsCard(review) }
        item(key = "categories") { CategoriesCard(page, review) }
        item(key = "merchants") { MerchantsCard(page, review) }
        if (review.oneTimePurchases.isNotEmpty()) item(key = "one-time") { OneTimeCard(page, review) }
        if (comparisonSentence != null) {
            item(key = "comparison") {
                Card {
                    Text(text = comparisonSentence, style = FinTrackTheme.type.body, color = FinTrackTheme.colors.text, modifier = Modifier.hiddenWhenPrivate())
                }
            }
        }
        item(key = "highlights") { HighlightsCard(review) }
        item(key = "subscriptions") { SubscriptionsCard(page, review) }
        val previous = review.previousYear
        if (previous != null) {
            item(key = "previous-year") { ComparedWithPreviousYearCard(review, previous) }
        }
    }

    if (isExporting) {
        ExportSheet(page = page, startYear = shownYear.value, onDismiss = { isExporting = false })
    }
}

/* -------------------------------------------------------------------------- */
/* Top of the page                                                            */
/* -------------------------------------------------------------------------- */

/** The years with data, as chips you can slide through. Tapping one shows that year. */
@Composable
private fun YearPicker(years: List<Year>, shownYear: Year, onPick: (Year) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Metrics.textMargin - Metrics.screenMargin),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (year in years) {
            Chip(
                text = year.value.toString(),
                isSelected = year == shownYear,
                onClick = { if (year != shownYear) onPick(year) },
            )
        }
    }
}

/** The big number: what you spent, with the daily average and where the data starts underneath. */
@Composable
private fun HeroCard(review: YearReview) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val amount = splitMoney(review.spent)

    Card(contentPadding = PaddingValues(24.dp)) {
        Text(
            text = if (review.isComplete) "Spent in ${review.year.value}" else "Spent in ${review.year.value} so far",
            style = type.secondary.copy(fontWeight = FontWeight.Medium),
            color = colors.muted,
        )

        // "$12,345" large with ".67" smaller beside it, sharing a baseline.
        Row(modifier = Modifier.padding(top = 4.dp).hiddenWhenPrivate()) {
            Text(text = amount.whole, style = type.heroNumber, color = colors.text, modifier = Modifier.alignByBaseline())
            Text(text = amount.cents, style = type.heroCents, color = colors.muted, modifier = Modifier.alignByBaseline())
        }

        // One-time purchases and housing are left out of the number above, so this says they exist.
        SetApartLines(oneTime = review.oneTime, housing = review.housing, modifier = Modifier.padding(top = 4.dp))

        Spacer(Modifier.height(16.dp))

        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                AmountText(text = formatMoney(review.averagePerDay), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.text)
                Text(text = " a day", style = type.secondary, color = colors.muted)
            }
            if (review.startsMidYear) {
                Text(text = "Your data starts ${formatShortDate(review.coveredFrom)}", style = type.secondary, color = colors.muted)
            }
        }
    }
}

/** Money in, Left over, Purchases and Regular charges, two to a row. */
@Composable
private fun StatTiles(review: YearReview) {
    val colors = FinTrackTheme.colors

    val quietDays = if (review.quietDayCount > 0) "${countOf(review.quietDayCount, "day")} with no spending" else "You spent every day"

    val stillGoing = review.subscriptions.active.count { item -> !item.isLapsed }

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
        // IntrinsicSize.Max: both tiles in a row are as tall as the taller one.
        Row(modifier = Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
            StatTile(
                label = "Money in",
                value = formatMoney(review.moneyIn),
                isAmount = true,
                note = "Income and family support",
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            StatTile(
                label = "Left over",
                value = formatSignedMoney(review.net),
                isAmount = true,
                note = netNote(review.oneTime, review.housing),
                valueColor = if (review.net > 0) colors.positive else colors.text,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(modifier = Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
            StatTile(
                label = "Purchases",
                value = review.purchaseCount.toString(),
                isAmount = false,
                note = quietDays,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            if (stillGoing == 0) {
                StatTile(
                    label = "Regular charges",
                    value = "—",
                    isAmount = false,
                    note = "None found",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            } else {
                StatTile(
                    label = "Regular charges",
                    value = formatMoney(review.subscriptions.yearlyCost),
                    isAmount = true,
                    note = "a year, from ${countOf(stillGoing, "charge")}",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

/** A small figure card: label, number, note. */
@Composable
private fun StatTile(
    label: String,
    value: String,
    isAmount: Boolean,
    note: String,
    modifier: Modifier = Modifier,
    valueColor: Color = FinTrackTheme.colors.text,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(modifier = modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)) {
        Text(text = label, style = type.secondary.copy(fontWeight = FontWeight.Medium), color = colors.muted)
        if (isAmount) {
            AmountText(text = value, style = type.statNumber, color = valueColor, modifier = Modifier.padding(top = 2.dp))
        } else {
            Text(text = value, style = type.statNumber, color = valueColor, modifier = Modifier.padding(top = 2.dp))
        }
        Text(text = note, style = type.caption, color = colors.faint, modifier = Modifier.padding(top = 2.dp))
    }
}

/* -------------------------------------------------------------------------- */
/* Month by month                                                             */
/* -------------------------------------------------------------------------- */

/** Money in next to spending, a pair of columns for each month. */
@Composable
private fun MonthsCard(review: YearReview) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val hasPartMonth = review.months.any { month -> !month.isFull }

    Card(title = "Month by month", subtitle = "Money in next to spending") {
        MonthColumns(months = review.months)

        Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendEntry(color = colors.paletteColor(3), name = "Money in")
            LegendEntry(color = colors.paletteColor(2), name = "Spending")
        }

        if (hasPartMonth) {
            Text(
                text = "A month that isn’t over yet, or that starts before your data does, only shows part of a month.",
                style = type.caption,
                color = colors.faint,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** A colored dot and a name, for the chart's key. */
@Composable
private fun LegendEntry(color: Color, name: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        me.parjanya.fintrack.ui.components.ColorDot(color)
        Text(text = name, style = FinTrackTheme.type.secondary, color = FinTrackTheme.colors.muted)
    }
}

/* -------------------------------------------------------------------------- */
/* Where it went                                                              */
/* -------------------------------------------------------------------------- */

/** The biggest categories of the year. Each bar opens that category in Activity. */
@Composable
private fun CategoriesCard(page: PageContext, review: YearReview) {
    val colors = FinTrackTheme.colors

    Card(
        title = "Where it went",
        subtitle = "Your biggest categories",
        // The rows bring their own side padding, so they can light up edge to edge when pressed.
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
    ) {
        CategoryBars(
            rows = review.topCategories.map { entry ->
                BarRow(
                    label = entry.category,
                    value = entry.amount,
                    color = colors.paletteColor(groupPaletteSlot(entry.group)),
                    // The from: and to: dates make Activity look through the whole year, as on the website.
                    onClick = {
                        val dateSearch = "from:${review.coveredFrom} to:${review.coveredTo}"
                        page.actions.open(Route.Activity(query = filtersAsQuery(ActivityFilters(category = entry.category, search = dateSearch))))
                    },
                )
            },
            total = review.spent,
        )
    }
}

/** The places you spent the most at. Tapping one shows every visit. */
@Composable
private fun MerchantsCard(page: PageContext, review: YearReview) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Your top places", subtitle = "Where you spent the most. Tap one to see every visit.") {
        if (review.topMerchants.isEmpty()) {
            EmptyState(title = "No spending yet", message = "Nothing to rank.")
            return@Card
        }

        review.topMerchants.forEachIndexed { index, place ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 2.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressable(onClick = { page.actions.open(Route.Merchant(place.merchant)) })
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = place.merchant, style = type.rowTitle, color = colors.text, maxLines = 1)
                    Text(
                        text = "${countOf(place.visits, "visit")} · ${place.category}",
                        style = type.secondary,
                        color = colors.faint,
                        maxLines = 1,
                    )
                }
                AmountText(text = formatMoney(place.total))
            }
        }
    }
}

/**
 * The year's one-time purchases, listed apart because they are not in the numbers above: the merchant, the
 * day and the category each came from, and the amount. Tapping one opens it.
 */
@Composable
private fun OneTimeCard(page: PageContext, review: YearReview) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = ONE_TIME_CATEGORY, subtitle = "Not in the totals above") {
        review.oneTimePurchases.forEachIndexed { index, purchase ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 2.dp))
            val transaction = page.database.transactionsById[purchase.id]
            val wasText = if (purchase.wasCategory.isNotEmpty()) " · was ${purchase.wasCategory}" else ""
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (transaction != null) Modifier.pressable(onClick = { page.actions.openTransaction(transaction) }) else Modifier)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = purchase.merchant, style = type.rowTitle, color = colors.text, maxLines = 1)
                    Text(text = "${formatShortDate(purchase.date)}$wasText", style = type.secondary, color = colors.faint, maxLines = 1)
                }
                AmountText(text = formatMoney(purchase.amount))
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* What the year came to, in everyday things                                  */
/* -------------------------------------------------------------------------- */

/**
 * "Your 2026 so far came to about 27 movie tickets." "So far" is only said for the year still under
 * way. Null when the year has no spending or no comparison fits.
 */
private fun yearComparisonSentence(review: YearReview, comparisons: List<me.parjanya.fintrack.core.data.Comparison>, today: LocalDate): String? {
    val comparison = comparisonFor(review.spent, comparisons, seed = "year:${review.year.value}") ?: return null

    val stillUnderWay = review.year.value >= today.year
    return "Your ${review.year.value}${if (stillUnderWay) " so far" else ""} came to about ${comparison.count} ${comparison.name}."
}

/* -------------------------------------------------------------------------- */
/* Highlights                                                                 */
/* -------------------------------------------------------------------------- */

/** A few plain sentences about the year. */
@Composable
private fun HighlightsCard(review: YearReview) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Highlights", subtitle = "A few things that stand out") {
        if (review.funFacts.isEmpty()) {
            EmptyState(title = "Not enough yet", message = "Highlights appear once there are some purchases.")
            return@Card
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (fact in review.funFacts) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = "•", style = type.body, color = colors.accent)
                    // The sentences have amounts written into them, so they hide with Hide amounts.
                    Text(text = fact, style = type.body, color = colors.text, modifier = Modifier.weight(1f).hiddenWhenPrivate())
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Subscriptions                                                              */
/* -------------------------------------------------------------------------- */

/** Regular charges during the year, with what each cost. */
@Composable
private fun SubscriptionsCard(page: PageContext, review: YearReview) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val subscriptions = review.subscriptions

    Card(title = "Subscriptions and bills", subtitle = "Regular charges during the year") {
        if (subscriptions.active.isEmpty()) {
            EmptyState(
                title = "Nothing regular found",
                message = "Bills and subscriptions show up once they’ve charged on a schedule a couple of times.",
            )
            return@Card
        }

        Text(
            text = "They charged ${formatMoney(subscriptions.paidInYear)} ${if (review.isComplete) "this year" else "so far this year"}.",
            style = type.bodyStrong,
            color = colors.text,
            modifier = Modifier.hiddenWhenPrivate(),
        )

        val startedNote = if (subscriptions.startedInYear.isNotEmpty()) " ${countOf(subscriptions.startedInYear.size, "charge")} started this year." else ""
        val lapsedNote = if (subscriptions.lapsed.isNotEmpty()) " ${countOf(subscriptions.lapsed.size, "charge")} seem to have stopped." else ""
        val note = (startedNote + lapsedNote).trim()
        if (note.isNotEmpty()) {
            Text(text = note, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 2.dp))
        }

        Spacer(Modifier.height(6.dp))
        subscriptions.active.forEachIndexed { index, item ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 2.dp))
            SubscriptionRow(page, item)
        }
    }
}

/** One regular charge: its name and pills, how often and what it charged this year, and its yearly cost. */
@Composable
private fun SubscriptionRow(page: PageContext, item: YearSubscription) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val cadence = item.cadence.replaceFirstChar { letter -> letter.uppercase() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = { page.actions.open(Route.Merchant(item.merchant)) })
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.merchant,
                    style = type.rowTitle,
                    color = if (item.isLapsed) colors.muted else colors.text,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.startedInYear) FlagPill("New this year")
                if (item.isLapsed) FlagPill("Probably cancelled")
            }
            // Only the amount hides under Hide amounts, as on the website.
            SentenceWithAmounts(
                parts = listOf(SentencePart("$cadence · "), SentencePart(formatMoney(item.paidInYear), isAmount = true), SentencePart(" charged")),
                style = type.secondary,
                color = colors.faint,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            AmountText(text = formatMoney(item.yearlyCost), color = if (item.isLapsed) colors.muted else colors.text)
            Text(text = "a year", style = type.caption, color = colors.faint)
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Against last year                                                          */
/* -------------------------------------------------------------------------- */

/** The comparison with the year before: a sentence, then the figures side by side. */
@Composable
private fun ComparedWithPreviousYearCard(review: YearReview, previous: PreviousYear) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val spanNote = if (previous.isSameSpan) {
        "The same days of ${previous.year.value} (${formatDateRange(previous.from, previous.to)})."
    } else {
        "Only the days ${previous.year.value} has data for (${formatDateRange(previous.from, previous.to)}), so only the daily average is compared."
    }

    Card(title = "Compared with ${previous.year.value}", subtitle = spanNote) {
        Text(text = changeSentence(previous), style = type.bodyStrong, color = colors.text)
        Spacer(Modifier.height(12.dp))

        // The totals are only a fair comparison over the same days. When last year's data covers fewer
        // days than this year's, the totals would differ just because of that, so only the per-day row shows.
        ComparisonHeadings(thisYear = review.year, lastYear = previous.year)
        if (previous.isSameSpan) {
            ComparisonRow("Spending", review.spent, previous.spent)
            ComparisonRow("Money in", review.moneyIn, previous.moneyIn)
        }
        ComparisonRow("Spending a day", review.averagePerDay, previous.averagePerDay)
    }
}

/** The two year names over the columns of figures. */
@Composable
private fun ComparisonHeadings(thisYear: Year, lastYear: Year) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val headingStyle = type.secondary.copy(fontWeight = FontWeight.Medium)

    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Spacer(Modifier.weight(1.2f))
        Text(text = thisYear.value.toString(), style = headingStyle, color = colors.muted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        Text(text = lastYear.value.toString(), style = headingStyle, color = colors.muted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** One line of the comparison: a label and the two years' amounts. */
@Composable
private fun ComparisonRow(label: String, thisYearAmount: Double, lastYearAmount: Double) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    RowDivider()
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text = label, style = type.body, color = colors.muted, modifier = Modifier.weight(1.2f))
        AmountText(text = formatMoney(thisYearAmount), textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        AmountText(text = formatMoney(lastYearAmount), textAlign = TextAlign.End, color = colors.muted, modifier = Modifier.weight(1f))
    }
}

/** "You’re spending 8% less each day than in 2025." */
private fun changeSentence(previous: PreviousYear): String {
    val percent = previous.spentChangePercent
    val lastYear = previous.year.value
    if (percent == null) return "You didn’t spend anything in $lastYear to compare with."
    if (abs(percent) < ABOUT_THE_SAME_PERCENT) return "You’re spending about the same each day as in $lastYear."
    return "You’re spending ${abs(percent)}% ${if (percent < 0) "less" else "more"} each day than in $lastYear."
}
