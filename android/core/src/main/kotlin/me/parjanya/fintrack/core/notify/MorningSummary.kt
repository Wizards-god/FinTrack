// The words of the morning summary: a short account of where the month stands, sent as a
// notification after the daily sync.
// The same message as sync/morning_notification.py writes for the ntfy app, line for line.
//
//     FinTrack · Friday, Oct 17
//     October is running 15% ahead of September · 2 things need a look
//
// It comes in two versions. Without amounts it only gives percentages and counts, which is safe to
// show on a lock screen. With amounts it adds the figures ("Spent $23.40 yesterday · $745.74 so far
// in October…"), for once the phone is unlocked.

package me.parjanya.fintrack.core.notify

import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.finance.isHousing
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.format.HOURS_BEFORE_SYNC_COUNTS_AS_LATE
import me.parjanya.fintrack.core.format.parseTimestamp
import me.parjanya.fintrack.core.roundToCents
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Within 5% of last month reads as "about the same as". The monthly recap (MonthlyRecap.kt) uses the same band. */
internal const val ABOUT_THE_SAME_PERCENT = 5

/** Before this many days, one big purchase would make every budget look like it is on pace to go over. */
private const val MIN_DAYS_TO_PREDICT = 7

/** The name the whole-month budget goes by in the message. */
private const val TOTAL_BUDGET_NAME = "Total spending"

/** The script works in Chicago time, and says "from Tue" by that clock. */
private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")

/** When the script delivers the message, and so the moment it judges the data's age at when it is not told. */
private val DELIVER_AT: LocalTime = LocalTime.of(6, 0)

private val MONTH_NAME = DateTimeFormatter.ofPattern("MMMM", Locale.US)
private val WEEKDAY_NAME = DateTimeFormatter.ofPattern("EEE", Locale.US)
private val TITLE_DATE = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.US)

data class MorningMessage(
    /** "FinTrack · Friday, Oct 17" */
    val title: String,
    /** The lines, joined with " · " so it reads as one short sentence. */
    val body: String,
)

/**
 * The message for the morning of [today].
 *
 * @param showAmounts name the amounts, not just percentages and counts
 * @param now only used to tell whether the data is old; without it the message is judged as of 6 am on
 *   [today] in Chicago, when the script delivers it (what the parity tests and the demo's sample use)
 */
fun morningMessage(database: Database, budgets: Budgets, today: LocalDate, showAmounts: Boolean, now: Instant? = null): MorningMessage {
    val yesterday = today.minusDays(1)
    val transactions = database.transactions
    val lines = mutableListOf<String>()

    // A missed nightly sync comes first, in place of "Nothing spent yesterday": that line would be a claim about stale data.
    val judgedAt = now ?: today.atTime(DELIVER_AT).atZone(CHICAGO).toInstant()
    val staleLine = staleDataLine(database.lastSyncAt, judgedAt)
    if (staleLine != null) {
        lines.add(staleLine)
    } else if (showAmounts) {
        val spentYesterday = spentBetween(transactions, yesterday, yesterday)
        lines.add(if (spentYesterday > 0.004) "Spent ${money(spentYesterday)} yesterday" else "Nothing spent yesterday")
    }

    lines.add(paceLine(transactions, yesterday, showAmounts))
    if (today.dayOfWeek == DayOfWeek.MONDAY) {
        lines.add(lastWeekLine(transactions, yesterday, showAmounts))
    }

    lines.add(budgetLine(transactions, budgets, yesterday, showAmounts))

    val waiting = thingsWaiting(database)
    if (waiting > 0) {
        lines.add("$waiting ${if (waiting == 1) "thing needs" else "things need"} a look")
    }
    if (database.alerts.any { alert -> alert.isNotEmpty() }) {
        lines.add("The sync needs your help: open FinTrack")
    }

    val body = lines.filter { line -> line.isNotEmpty() }.joinToString(" · ").ifEmpty { "All quiet. Nothing new needs you today." }
    return MorningMessage(title = "FinTrack · ${today.format(TITLE_DATE)}", body = body)
}

/**
 * "FinTrack's data is from Tue and may be out of date." when the data was last written more than 27 hours
 * before [now], else null. Null too when the time can't be read: better to say nothing than to cry wolf.
 */
private fun staleDataLine(lastSyncAt: String, now: Instant): String? {
    val updated = parseTimestamp(lastSyncAt, CHICAGO) ?: return null
    if (Duration.between(updated, now) <= Duration.ofHours(HOURS_BEFORE_SYNC_COUNTS_AS_LATE.toLong())) return null
    return "FinTrack's data is from ${WEEKDAY_NAME.format(updated.atZone(CHICAGO))} and may be out of date."
}

/* -------------------------------------------------------------------------- */
/* Sums                                                                       */
/* -------------------------------------------------------------------------- */

/**
 * What one transaction added to spending, as (category, amount) pairs: a $12 charge gives one pair
 * worth 12, a $5 refund gives one worth −5, a transfer gives none. A cancelled (reversed) charge
 * gives none either. Housing set apart from spending (it has its own kind while the database says so) gives none,
 * unless [includeHousing]: a budget on the Housing category itself still tracks it.
 */
private fun spendingParts(transaction: Transaction, includeHousing: Boolean = false): List<Pair<String, Double>> {
    if (transaction.status == TransactionStatus.REVERSED) return emptyList()
    return transaction.parts
        .filter { part -> part.kind.isSpending || (includeHousing && part.kind.isHousing) }
        .map { part -> part.category to -part.amount } // a charge is negative in its account, so flip it
}

/** Total spending from [firstDay] to [lastDay], both included. */
private fun spentBetween(transactions: List<Transaction>, firstDay: LocalDate, lastDay: LocalDate): Double {
    var total = 0.0
    for (transaction in transactions) {
        if (transaction.date < firstDay || transaction.date > lastDay) continue
        for ((_, spent) in spendingParts(transaction)) total += spent
    }
    return roundToCents(total)
}

/** Spending per category from [firstDay] to [lastDay], both included (see [spendingParts] for [includeHousing]). */
private fun spentByCategory(
    transactions: List<Transaction>,
    firstDay: LocalDate,
    lastDay: LocalDate,
    includeHousing: Boolean = false,
): MutableMap<String, Double> {
    val totals = LinkedHashMap<String, Double>()
    for (transaction in transactions) {
        if (transaction.date < firstDay || transaction.date > lastDay) continue
        for ((category, spent) in spendingParts(transaction, includeHousing)) {
            totals[category] = (totals[category] ?: 0.0) + spent
        }
    }
    return totals
}

/**
 * What the Review page counts from the data itself: flagged transactions, receipts unmatched for
 * 30 days, and card stretches no screenshot covers.
 */
private fun thingsWaiting(database: Database): Int {
    val flagged = database.transactions.count { transaction -> transaction.flag != null }
    val staleReceipts = database.pendingReceipts.count { receipt -> receipt.isStale }
    val cardGaps = database.card?.gaps?.size ?: 0
    return flagged + staleReceipts + cardGaps
}

/** A budget that needs a look, and by how much it is (or is heading) over. */
private data class BudgetOverage(
    val name: String,
    val amount: Double,
)

/**
 * Budgets for yesterday's month that are over, or on course to go over, biggest first.
 * "On pace to go over" assumes the rest of the month goes at the pace so far, and waits for a week of
 * data. It is a simpler estimate than the app's budget bars (which blend in your usual spending), so
 * the two can disagree about a budget that is close to its limit.
 *
 * @return the budgets already over, and the ones heading over
 */
private fun budgetsNeedingALook(
    transactions: List<Transaction>,
    budgets: Budgets,
    yesterday: LocalDate,
): Pair<List<BudgetOverage>, List<BudgetOverage>> {
    val monthStart = yesterday.withDayOfMonth(1)
    val daysInMonth = yesterday.lengthOfMonth()
    val monthIsOver = yesterday.dayOfMonth == daysInMonth

    val spent = spentByCategory(transactions, monthStart, yesterday, includeHousing = true) // a Housing budget tracks housing
    val limits = LinkedHashMap(budgets.categories)
    val totalLimit = budgets.total
    if (totalLimit != null) {
        limits[TOTAL_BUDGET_NAME] = totalLimit
        spent[TOTAL_BUDGET_NAME] = spentByCategory(transactions, monthStart, yesterday).values.sum() // housing set apart is not in it
    }

    val over = mutableListOf<BudgetOverage>()
    val headingOver = mutableListOf<BudgetOverage>()
    for ((name, limit) in limits) {
        val spentSoFar = roundToCents(spent[name] ?: 0.0)
        if (spentSoFar > limit) {
            over.add(BudgetOverage(name, roundToCents(spentSoFar - limit)))
            continue
        }
        if (monthIsOver || yesterday.dayOfMonth < MIN_DAYS_TO_PREDICT) continue

        val projected = spentSoFar / yesterday.dayOfMonth * daysInMonth
        if (projected > limit) headingOver.add(BudgetOverage(name, roundToCents(projected - limit)))
    }

    return over.sortedByDescending { it.amount } to headingOver.sortedByDescending { it.amount }
}

/* -------------------------------------------------------------------------- */
/* The words                                                                  */
/* -------------------------------------------------------------------------- */

/** 1234.5 → "$1,234.50" */
private fun money(amount: Double): String = "$" + String.format(Locale.US, "%,.2f", amount)

/** A percentage as a whole number. Exact halves go to the even neighbour, as the Python script rounds. */
internal fun wholePercent(fraction: Double): Int = Math.rint(fraction * 100).toInt()

/** The same day number in the month before, or that month's last day when it's shorter (Mar 31 → Feb 28). */
private fun sameDayLastMonth(day: LocalDate): LocalDate {
    val lastDayOfPreviousMonth = day.withDayOfMonth(1).minusDays(1)
    return lastDayOfPreviousMonth.withDayOfMonth(minOf(day.dayOfMonth, lastDayOfPreviousMonth.dayOfMonth))
}

/**
 * This month so far against last month by the same day: "October is running 15% ahead of September".
 * On the 1st there's nothing of the new month yet, so it sums up the month that just ended instead.
 */
private fun paceLine(transactions: List<Transaction>, yesterday: LocalDate, showAmounts: Boolean): String {
    val monthName = yesterday.format(MONTH_NAME)
    val previousMonthDay = sameDayLastMonth(yesterday)
    val previousMonthName = previousMonthDay.format(MONTH_NAME)

    val spentSoFar = spentBetween(transactions, yesterday.withDayOfMonth(1), yesterday)
    val isWholeMonth = yesterday.plusDays(1).dayOfMonth == 1 // yesterday was the month's last day
    // A finished month is compared with the whole month before it (not just up to the same day number:
    // February's 28th would otherwise leave out the end of January).
    val previousEnd = if (isWholeMonth) yesterday.withDayOfMonth(1).minusDays(1) else previousMonthDay
    val previousByThen = spentBetween(transactions, previousMonthDay.withDayOfMonth(1), previousEnd)

    val soFar = if (isWholeMonth) "$monthName came to ${money(spentSoFar)}" else "${money(spentSoFar)} so far in $monthName"
    if (previousByThen <= 0) return if (showAmounts) soFar else ""

    val percent = wholePercent((spentSoFar - previousByThen) / previousByThen)
    val comparison = when {
        abs(percent) < ABOUT_THE_SAME_PERCENT -> "about the same as $previousMonthName"
        percent > 0 -> if (isWholeMonth) "$percent% more than $previousMonthName" else "$percent% ahead of $previousMonthName"
        else -> if (isWholeMonth) "${-percent}% less than $previousMonthName" else "${-percent}% behind $previousMonthName"
    }

    if (showAmounts) return "$soFar, $comparison" + if (isWholeMonth) "" else " by day ${yesterday.dayOfMonth}"
    if (isWholeMonth) return "$monthName came in $comparison"
    return "$monthName is running $comparison"
}

/** On Mondays, the week just gone (Monday to Sunday) against the one before: "Last week: 8% less than the week before". */
private fun lastWeekLine(transactions: List<Transaction>, yesterday: LocalDate, showAmounts: Boolean): String {
    val weekStart = yesterday.minusDays(6)
    val lastWeek = spentBetween(transactions, weekStart, yesterday)
    val weekBefore = spentBetween(transactions, weekStart.minusDays(7), weekStart.minusDays(1))

    val amount = if (showAmounts) "${money(lastWeek)}, " else ""
    if (weekBefore <= 0) return if (showAmounts) "Last week: ${money(lastWeek)}" else ""

    val percent = wholePercent((lastWeek - weekBefore) / weekBefore)
    if (abs(percent) < ABOUT_THE_SAME_PERCENT) return "Last week: ${amount}about the same as the week before"
    val moreOrLess = if (percent > 0) "more" else "less"
    return "Last week: $amount${abs(percent)}% $moreOrLess than the week before"
}

/** (1, "over") → "1 budget is over"; (2, "on pace to go over") → "2 budgets are on pace to go over" */
private fun countPhrase(count: Int, state: String): String {
    return if (count == 1) "$count budget is $state" else "$count budgets are $state"
}

/**
 * One short line about budgets, or "" when none needs a look.
 * Without amounts it only counts ("1 budget is over · 2 on pace to go over").
 * With amounts it names the budget furthest over ("Dining Out is $12.00 over budget").
 */
private fun budgetLine(transactions: List<Transaction>, budgets: Budgets, yesterday: LocalDate, showAmounts: Boolean): String {
    val (over, headingOver) = budgetsNeedingALook(transactions, budgets, yesterday)
    if (over.isEmpty() && headingOver.isEmpty()) return ""

    if (showAmounts) {
        val line = if (over.isNotEmpty()) {
            "${over[0].name} is ${money(over[0].amount)} over budget"
        } else {
            "${headingOver[0].name} is on pace to go over budget"
        }
        val others = over.size + headingOver.size - 1
        return line + if (others > 0) " (+$others more)" else ""
    }

    if (over.isNotEmpty() && headingOver.isNotEmpty()) return "${countPhrase(over.size, "over")} · ${headingOver.size} on pace to go over"
    if (over.isNotEmpty()) return countPhrase(over.size, "over")
    return countPhrase(headingOver.size, "on pace to go over")
}
