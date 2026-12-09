// The monthly recap: on the 1st, one notification with last month in one line.
//
//     October in one line
//     Spent $1,234.56, 8% less than September. Net +$420.00.
//
// The sums are the app's own (summarizeTransactions, the same as Overview and Compare): "Spent" is regular
// spending, one-time purchases are mentioned after it ("plus $389.00 one-time"), and Net is money in minus
// spending, one-time included, as the app's Net is. The comparison with the month before uses the morning
// summary's words and its 5% "about the same" band, so the two never describe a month differently.
//
// Like the morning summary it comes in two versions. Without amounts it only gives the percentage
// ("October came in 8% less than September."), which is safe to show on a lock screen.
//
// When it is due is decided here too (monthlyRecapDue), so the rule is tested: the first sync of a new month
// whose data reaches into that month, up to the 7th. Later than that it isn't news any more.

package me.parjanya.fintrack.core.notify

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.compareHref
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.setApartPhrase
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.parseTimestamp
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlin.math.abs

/** After the 7th, last month's recap is stale: it is skipped (and remembered as done) rather than sent late. */
const val LAST_DAY_TO_SEND_RECAP = 7

/**
 * The month before only counts as a fair comparison when the history covers most of it: it starts by this day
 * of that month at the latest. (The demo starts on Jul 20, so its August isn't said to be "62% more than July".)
 */
private const val HISTORY_MUST_START_BY_DAY = 7

/** Less than this is nothing (floating-point dust), so no "plus $0.00 one-time". */

/** The nightly run's dates are Central time, so "the data reaches into the new month" is judged by that clock. */
private val CHICAGO: ZoneId = ZoneId.of("America/Chicago")

/** What the recap for one month says. */
data class MonthlyRecap(
    /** The month it is about. */
    val month: YearMonth,
    /** "October in one line" */
    val title: String,
    /** "Spent $1,234.56, 8% less than September. Net +$420.00." or, without amounts, "October came in 8% less than September." */
    val body: String,
    /** Where tapping it goes: Compare, the month before against this month ("fintrack://compare?a=2026-09&b=2026-10"). */
    val link: String,
)

/**
 * The recap for [month], or null when the data has nothing for that month (no recap for an empty month).
 *
 * @param showAmounts name the amounts; without them it is only the percentage against the month before
 */
fun monthlyRecap(database: Database, month: YearMonth, showAmounts: Boolean): MonthlyRecap? {
    if (month !in database.months) return null

    val previousMonth = month.minusMonths(1)
    val totals = summarizeTransactions(database, database.transactions.filter { transaction -> transaction.month == month })
    val previousSpent = spentBeforeIfComparable(database, previousMonth)

    val monthName = formatMonthName(month)
    val previousName = formatMonthName(previousMonth)
    val comparison = previousSpent?.let { spentBefore -> comparisonWords(totals.spent, spentBefore, previousName) }

    val body = if (showAmounts) {
        val spent = "Spent ${formatMoney(totals.spent)}" + (comparison?.let { words -> ", $words" } ?: "")
        // One-time purchases and housing are kept out of "Spent", so say how much there was, as the digest does.
        val setApart = setApartPhrase(totals.oneTime, totals.housing, ::formatMoney).let { phrase -> if (phrase.isEmpty()) "" else ", plus $phrase" }
        "$spent$setApart. Net ${formatSignedMoney(totals.net)}."
    } else {
        // The same sentence the morning summary gives a finished month on the 1st.
        comparison?.let { words -> "$monthName came in $words." } ?: "Your $monthName recap is ready."
    }

    return MonthlyRecap(
        month = month,
        title = "$monthName in one line",
        body = body,
        link = "fintrack://" + compareHref(previousMonth.toString(), month.toString()).removePrefix("/"),
    )
}

/**
 * Regular spending in [previousMonth], or null when there is nothing fair to compare with: no spending that
 * month, or a history that only starts partway through it.
 */
private fun spentBeforeIfComparable(database: Database, previousMonth: YearMonth): Double? {
    if (previousMonth !in database.months) return null
    val historyStart = firstTransactionDate(database) ?: return null
    if (historyStart > previousMonth.atDay(HISTORY_MUST_START_BY_DAY)) return null

    val spent = summarizeTransactions(database, database.transactions.filter { transaction -> transaction.month == previousMonth }).spent
    return spent.takeIf { amount -> amount > 0 }
}

/** "8% less than September", "12% more than September", or "about the same as September" within 5%. */
private fun comparisonWords(spent: Double, spentBefore: Double, previousName: String): String {
    val percent = wholePercent((spent - spentBefore) / spentBefore)
    return when {
        abs(percent) < ABOUT_THE_SAME_PERCENT -> "about the same as $previousName"
        percent > 0 -> "$percent% more than $previousName"
        else -> "${-percent}% less than $previousName"
    }
}

/* -------------------------------------------------------------------------- */
/* When it is due                                                             */
/* -------------------------------------------------------------------------- */

/** What a sync should do about the monthly recap. */
sealed interface RecapDue {
    /** Send the recap for [month], and remember it once it was shown (or once it turns out to have no data). */
    data class Send(val month: YearMonth) : RecapDue

    /** Too late in the month for [month]'s recap to be news: remember it as done without sending it. */
    data class Skip(val month: YearMonth) : RecapDue

    /** Nothing now: it was already sent, or the data doesn't reach into the new month yet (the next sync asks again). */
    data object NotNow : RecapDue
}

/**
 * Whether the sync on [today] should send last month's recap.
 *
 * @param lastRecapMonth the month whose recap was last sent or skipped ("2026-10"), "" when none ever was
 * @param lastSyncAt meta.json's `updated`: when the nightly run last wrote the data. Until it has written on the
 *   1st or later, last month's final day isn't in the data yet, so the recap waits. An unreadable time doesn't
 *   hold it up.
 */
fun monthlyRecapDue(today: LocalDate, lastRecapMonth: String, lastSyncAt: String): RecapDue {
    val month = YearMonth.from(today).minusMonths(1)
    val lastDone = readMonth(lastRecapMonth)
    if (lastDone != null && lastDone >= month) return RecapDue.NotNow

    if (today.dayOfMonth > LAST_DAY_TO_SEND_RECAP) return RecapDue.Skip(month)

    val writtenOn = parseTimestamp(lastSyncAt, CHICAGO)?.atZone(CHICAGO)?.toLocalDate()
    if (writtenOn != null && writtenOn < today.withDayOfMonth(1)) return RecapDue.NotNow

    return RecapDue.Send(month)
}

/** "2026-10" as a month, or null for "" or anything else. */
private fun readMonth(text: String): YearMonth? {
    if (text.isEmpty()) return null
    return try {
        YearMonth.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }
}
