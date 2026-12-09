// The weekly digest: the last 7 days in a few plain sentences. The Insights screen shows it, and it's also
// the body of the weekly notification. The same as public/js/finance/digest.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate

private const val DAYS_IN_A_WEEK = 7
private const val WEEKS_FOR_USUAL = 4 // a "usual week" is the average of the 4 weeks before this one
private const val ABOUT_THE_SAME_PERCENT = 5 // within 5% of a usual week reads as "about the same as usual"
private const val TOP_CATEGORY_COUNT = 3
private const val UPCOMING_NAMED = 3 // "Coming up: A, B and C" names three at most, then "and 2 more"

/** One of the categories the week's money went to most. */
data class TopCategory(
    val category: String,
    val group: String,
    val amount: Double,
)

/**
 * The 7 days ending `to` (`to` included), in numbers and in words.
 *
 * `headline` and `lines` are plain text with the amounts written in, for notifications. On screen, build
 * the layout from the numbers instead, so each amount can be styled (and blurred in privacy mode) on its own.
 */
data class WeeklyDigest(
    val from: LocalDate,
    val to: LocalDate,
    val spent: Double,
    /** One-time purchases of the week (refunds taken off): money out that isn't in `spent`. */
    val oneTime: Double,
    /** Housing set apart from spending, the same way. */
    val housing: Double,
    val purchaseCount: Int,
    /** Average spending of the 4 weeks before, or null with no history to compare. */
    val usualWeek: Double?,
    /** This week against usualWeek, e.g. −12 for 12% less; null without a usualWeek. */
    val changePercent: Int?,
    /** Up to 3, biggest first. */
    val topCategories: List<TopCategory>,
    /** The biggest purchase of the week, or null. */
    val biggestPurchase: Transaction?,
    /** Recurring charges due in the next 7 days (see upcomingCharges). */
    val upcoming: List<UpcomingCharge>,
    /** Unusual items from these 7 days, leaving out the ones `isDismissed` says you marked as fine. */
    val anomalies: List<Anomaly>,
    /** "You spent $142.10 this week, 12% less than usual." */
    val headline: String,
    /** 2 to 5 short sentences for a notification or a card. */
    val lines: List<String>,
)

/**
 * The 7 days ending `today` (today included).
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 * @param isDismissed says whether you've marked an unusual item as fine; build it with dismissalChecker
 * (Dismissals.kt) from the dismissed list in the settings. By default nothing is dismissed.
 */
fun weeklyDigest(database: Database, today: LocalDate, isDismissed: (Anomaly) -> Boolean = { false }): WeeklyDigest {
    val from = today.minusDays((DAYS_IN_A_WEEK - 1).toLong())
    val to = today

    val thisWeek = transactionsBetween(database, from, to)
    val totals = summarizeTransactions(database, thisWeek)
    val purchases = thisWeek.filter { transaction -> spendingIn(transaction) > 0 } // refunds aren't purchases

    val usualWeek = averageOfEarlierWeeks(database, from)
    // Math.round rounds halves up, like JavaScript's.
    val changePercent = if (usualWeek != null && usualWeek > 0) {
        Math.round(((totals.spent - usualWeek) / usualWeek) * 100).toInt()
    } else {
        null
    }

    val topCategories = topCategoriesIn(database, totals)
    val biggest = biggestPurchase(purchases)
    val upcoming = upcomingCharges(findRecurring(database, today), today, DAYS_IN_A_WEEK)
    val anomalies = mutableListOf<Anomaly>()
    for (anomaly in findAnomalies(database, today)) {
        if (anomaly.date >= from && anomaly.date <= to && !isDismissed(anomaly)) anomalies.add(anomaly)
    }

    val headline = headlineFor(totals.spent, totals.oneTime, totals.housing, purchases.size, usualWeek, changePercent)
    val lines = linesFor(topCategories, biggest, totals.oneTime, totals.housing, upcoming, anomalies)
    return WeeklyDigest(
        from = from,
        to = to,
        spent = totals.spent,
        oneTime = totals.oneTime,
        housing = totals.housing,
        purchaseCount = purchases.size,
        usualWeek = usualWeek,
        changePercent = changePercent,
        topCategories = topCategories,
        biggestPurchase = biggest,
        upcoming = upcoming,
        anomalies = anomalies,
        headline = headline,
        lines = lines,
    )
}

/* -------------------------------------------------------------------------- */
/* The numbers                                                                */
/* -------------------------------------------------------------------------- */

/** Transactions dated from `from` to `to`, both included. */
private fun transactionsBetween(database: Database, from: LocalDate, to: LocalDate): List<Transaction> {
    return database.transactions.filter { transaction -> transaction.date >= from && transaction.date <= to }
}

/**
 * Average spending per week over the 4 weeks before `from`, or null when the history doesn't reach back
 * a full week. Weeks the history only partly covers are skipped, so a half-empty first week of data
 * doesn't drag the average down.
 */
private fun averageOfEarlierWeeks(database: Database, from: LocalDate): Double? {
    val historyStart = firstTransactionDate(database) ?: return null

    val weekTotals = mutableListOf<Double>()
    for (weeksBack in 1..WEEKS_FOR_USUAL) {
        val weekStart = from.minusDays((DAYS_IN_A_WEEK * weeksBack).toLong())
        val weekEnd = weekStart.plusDays((DAYS_IN_A_WEEK - 1).toLong())
        if (weekStart < historyStart) continue
        weekTotals.add(summarizeTransactions(database, transactionsBetween(database, weekStart, weekEnd)).spent)
    }

    if (weekTotals.isEmpty()) return null
    var sum = 0.0
    for (weekTotal in weekTotals) sum += weekTotal
    return roundToCents(sum / weekTotals.size)
}

/** The categories with the most spending, biggest first. */
private fun topCategoriesIn(database: Database, totals: Totals): List<TopCategory> {
    val spending = totals.spentByCategory.entries
        .filter { (_, amount) -> amount > 0.004 } // a category where refunds cancelled the spending isn't "top"
        .sortedByDescending { (_, amount) -> amount } // stable, so equal amounts keep the order they were found in
        .take(TOP_CATEGORY_COUNT)

    return spending.map { (category, amount) ->
        TopCategory(category = category, group = database.groupOf(category), amount = roundToCents(amount))
    }
}

/* -------------------------------------------------------------------------- */
/* The words                                                                  */
/* -------------------------------------------------------------------------- */

/** "You spent $142.10 this week, 12% less than usual." */
private fun headlineFor(spent: Double, oneTime: Double, housing: Double, purchaseCount: Int, usualWeek: Double?, changePercent: Int?): String {
    // A week whose only purchases were one-time or housing still had purchases, just not regular ones.
    if (purchaseCount == 0) return if (oneTime > 0.004 || housing > 0.004) "No regular purchases this week." else "No purchases this week."

    val spentThisWeek = "You spent ${formatMoney(spent)} this week"
    if (changePercent == null || usualWeek == null) return "$spentThisWeek."
    if (Math.abs(changePercent) < ABOUT_THE_SAME_PERCENT) return "$spentThisWeek, about the same as usual."
    if (changePercent < 0) return "$spentThisWeek, ${-changePercent}% less than usual."

    // "223% more than usual" is hard to picture; "about 3× a usual week" isn't.
    if (changePercent >= 100) return "$spentThisWeek, about ${Math.round(spent / usualWeek)}× a usual week."
    return "$spentThisWeek, $changePercent% more than usual."
}

/**
 * "Plus $389.00 one-time and $1,200.00 housing, not counted." Only the parts above zero; empty when there is neither.
 * [formatAmount] is formatMoney for plain text, or a function that marks each amount for "Hide amounts" on screen.
 */
fun setApartSentence(oneTime: Double, housing: Double, formatAmount: (Double) -> String = ::formatMoney): String {
    val phrase = setApartPhrase(oneTime, housing, formatAmount)
    return if (phrase.isEmpty()) "" else "Plus $phrase, not counted."
}

/** Two to five short sentences: where it went, the biggest purchase, one-time and housing, what's coming up, and anything unusual. */
private fun linesFor(
    topCategories: List<TopCategory>,
    biggestPurchase: Transaction?,
    oneTime: Double,
    housing: Double,
    upcoming: List<UpcomingCharge>,
    anomalies: List<Anomaly>,
): List<String> {
    val lines = mutableListOf<String>()

    if (topCategories.isNotEmpty()) {
        val categories = topCategories.map { top -> "${top.category} ${formatMoney(top.amount)}" }
        lines.add("Top spending: ${categories.joinToString(", ")}.")
    }

    if (biggestPurchase != null) {
        lines.add("Biggest purchase: ${formatMoney(spendingIn(biggestPurchase))} at ${biggestPurchase.merchant} on ${formatShortDate(biggestPurchase.date)}.")
    }

    val setApart = setApartSentence(oneTime, housing)
    if (setApart.isNotEmpty()) lines.add(setApart)

    if (upcoming.isNotEmpty()) {
        lines.add("Coming up: ${upcomingText(upcoming)}.")
    }

    if (anomalies.isNotEmpty()) {
        lines.add("${countOf(anomalies.size, "unusual thing")} to look at on the Insights page.")
    }

    // A quiet week still gets two lines, so a notification never looks cut off.
    if (lines.size < 2 && anomalies.isEmpty()) lines.add("Nothing looks unusual.")
    if (lines.size < 2 && upcoming.isEmpty()) lines.add("No recurring charges due in the next 7 days.")
    return lines
}

/** "Laundry Card $6.00 on Oct 18, StreamBox $14.99 on Nov 5 and 2 more charges". A late one is "due Oct 3". */
private fun upcomingText(upcoming: List<UpcomingCharge>): String {
    // The latest charge is the best guess for the next one (it already has any new price).
    val named = upcoming.take(UPCOMING_NAMED).map { item ->
        val charge = item.charge
        val whenText = if (item.daysUntil < 0) "due ${formatShortDate(charge.nextDate)}" else "on ${formatShortDate(charge.nextDate)}"
        "${charge.merchant} ${formatMoney(charge.latestAmount)} $whenText"
    }
    val notNamed = upcoming.size - named.size
    if (notNamed > 0) return "${named.joinToString(", ")} and ${countOf(notNamed, "more charge")}"
    if (named.size == 1) return named[0]
    return "${named.dropLast(1).joinToString(", ")} and ${named.last()}"
}
