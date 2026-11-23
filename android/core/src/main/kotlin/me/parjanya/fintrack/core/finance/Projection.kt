// Where this month's spending is heading: a best guess for the month's total, and a likely range
// around it, worked out from how you've been spending lately.
// The same as public/js/finance/projection.js.
//
// How the forecast works, in plain words:
//
// 1. A typical day. Take each of the last 90 days (days with no spending count as $0). Trim the few
//    biggest days down to the size of the 95th-percentile day, so one laptop or one rent payment
//    doesn't make every future day look expensive. The average of those days is `typicalDay`, and
//    how far a day usually strays from that average is the "spread" (the standard deviation).
//
// 2. The daily rate for the rest of the month blends that typical day with this month's own pace
//    (its days trimmed the same way). Early in the month there's little of this month to go on, so
//    the typical day counts for more; later, this month's pace takes over. On the 6th of a 30-day
//    month this month's pace counts for 6/30 = 20%; on the 24th, for 80%.
//
// 3. The forecast is what's been spent so far plus the daily rate for every day still to come.
//    Big purchases already made are in "spent so far" in full; only the trimmed, everyday rate is
//    carried forward.
//
// 4. The likely range (the "80% band"). If the days ahead behave like the past 90, the month's
//    total should land between `low` and `high` about 4 months in 5. That's the forecast plus or
//    minus 1.28 × spread × √(days left): on a bell curve, 80% of outcomes fall within 1.28 spreads
//    of the middle. It grows with the square root of the days left, not the days themselves,
//    because a pricey day and a cheap day partly cancel out. So the range is wide early in the
//    month and closes to nothing on the last day. `low` never drops below what's already spent.
//
// With under 14 days of history there's no "typical day" worth the name, so the forecast simply
// carries this month's pace forward and allows ±25% on the part still to come.
//
// What it can't know: a bill that hasn't arrived yet this month (rent due on the 28th) is only
// covered as far as it's part of an ordinary day.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

private const val HISTORY_DAYS = 90 // "lately" means the 90 days before today
private const val MINIMUM_HISTORY_DAYS = 14 // with less than two weeks of history, fall back to this month's pace alone
private const val BIG_DAY_PERCENTILE = 0.95 // days bigger than the 95th-percentile day are trimmed down to it
private const val EIGHTY_PERCENT_SPREADS = 1.28 // 80% of a bell curve lies within 1.28 standard deviations of the middle
private const val FALLBACK_RANGE_SHARE = 0.25 // with too little history: ±25% of the spending still to come

/** One day of the forecast path. */
data class ProjectionPoint(
    /** The day of the month, 1-based. */
    val day: Int,
    /** The forecast total at the end of that day. */
    val value: Double,
    val low: Double,
    val high: Double,
)

/**
 * The month-end forecast for a month, from [projectMonthEnd].
 *
 * The path starts at today with low = value = high = spentSoFar, so on a chart it joins the
 * "spent so far" line and fans out from there.
 */
data class MonthProjection(
    val month: YearMonth,
    /** Today's day of the month. */
    val day: Int,
    val daysInMonth: Int,
    val daysLeft: Int,
    /** Spending from the 1st through today (today counts as spent so far). */
    val spentSoFar: Double,
    /** The best guess for the month's total. */
    val projected: Double,
    /** The 80% range around it: 4 months in 5 should end up in here. */
    val low: Double,
    val high: Double,
    /** Spending per day assumed for the days left. */
    val dailyRate: Double,
    /** An ordinary day lately, after trimming the biggest days. */
    val typicalDay: Double,
    /** What last month came to, or null when there's no last month. */
    val lastMonthTotal: Double?,
    /** How many days of history the typical day is based on (0–90). */
    val historyDays: Int,
    /** False with under 14 days of history: the forecast then carries this month's own pace forward. */
    val usedHistory: Boolean,
    /** The forecast day by day, from today to the month's last day. */
    val path: List<ProjectionPoint>,
)

/**
 * The month-end forecast for `month`. Null unless `month` is the month containing `today`:
 * past months are already known, and future ones haven't started.
 *
 * @param today the day the forecast is made on (callers pass referenceDate(database, realToday))
 */
fun projectMonthEnd(database: Database, month: YearMonth, today: LocalDate): MonthProjection? {
    if (YearMonth.from(today) != month) return null

    val day = today.dayOfMonth
    val dayCount = month.lengthOfMonth()
    val daysLeft = dayCount - day

    // This month's days, from the 1st or from the first day there's any data, whichever is later. Like
    // recentDailyTotals: days before the very first transaction weren't quiet days, there just wasn't any data yet.
    val monthStart = month.atDay(1)
    val historyStart = firstTransactionDate(database)
    val firstDayWithData = if (historyStart != null && historyStart > monthStart) historyStart else monthStart
    val thisMonthDays = dailySpending(database, today, from = firstDayWithData, to = today).map { entry -> entry.total }
    val spentSoFar = roundToCents(addUp(thisMonthDays))

    val history = recentDailyTotals(database, today)
    val usedHistory = history.size >= MINIMUM_HISTORY_DAYS
    val estimate = if (usedHistory) {
        estimateFromHistory(history, thisMonthDays, day, dayCount)
    } else {
        estimateFromThisMonthAlone(spentSoFar, thisMonthDays.size)
    }

    // The forecast for every day from today to the end of the month.
    val path = mutableListOf<ProjectionPoint>()
    for (pathDay in day..dayCount) {
        val daysAhead = pathDay - day
        val value = spentSoFar + estimate.dailyRate * daysAhead
        val halfWidth = estimate.rangeHalfWidth(daysAhead)
        path.add(
            ProjectionPoint(
                day = pathDay,
                value = roundToCents(value),
                low = roundToCents(maxOf(spentSoFar, value - halfWidth)),
                high = roundToCents(value + halfWidth),
            ),
        )
    }
    val monthEnd = path.last()

    return MonthProjection(
        month = month,
        day = day,
        daysInMonth = dayCount,
        daysLeft = daysLeft,
        spentSoFar = spentSoFar,
        projected = monthEnd.value,
        low = monthEnd.low,
        high = monthEnd.high,
        dailyRate = roundToCents(estimate.dailyRate),
        typicalDay = roundToCents(estimate.typicalDay),
        lastMonthTotal = totalForMonth(database, month.minusMonths(1)),
        historyDays = history.size,
        usedHistory = usedHistory,
        path = path,
    )
}

/* -------------------------------------------------------------------------- */
/* The two ways of estimating the days ahead                                  */
/* -------------------------------------------------------------------------- */

/** What the forecast needs to know about the days ahead. */
private class Estimate(
    val typicalDay: Double,
    val dailyRate: Double,
    /** Half the width of the likely range, this many days ahead of today. */
    val rangeHalfWidth: (daysAhead: Int) -> Double,
)

/** The normal case, steps 1, 2 and 4 from the top of this file. */
private fun estimateFromHistory(history: List<Double>, thisMonthDays: List<Double>, day: Int, dayCount: Int): Estimate {
    val bigDayLimit = percentile(history, BIG_DAY_PERCENTILE)
    val trimmedHistory = history.map { total -> trimDay(total, bigDayLimit) }
    val typicalDay = average(trimmedHistory)
    val spread = standardDeviation(trimmedHistory)

    val thisMonthPace = average(thisMonthDays.map { total -> trimDay(total, bigDayLimit) })
    val shareOfMonthGone = day.toDouble() / dayCount
    val dailyRate = shareOfMonthGone * thisMonthPace + (1 - shareOfMonthGone) * typicalDay

    return Estimate(
        typicalDay = typicalDay,
        dailyRate = dailyRate,
        rangeHalfWidth = { daysAhead -> EIGHTY_PERCENT_SPREADS * spread * sqrt(daysAhead.toDouble()) },
    )
}

/**
 * The fallback for a brand-new history: carry this month's pace (spending per day since the month or
 * the data began) forward, ±25% on what's still to come. A month where refunds outweigh purchases so
 * far is treated as a pace of zero, not a negative one.
 */
private fun estimateFromThisMonthAlone(spentSoFar: Double, daysWithData: Int): Estimate {
    val pace = if (daysWithData > 0) maxOf(0.0, spentSoFar / daysWithData) else 0.0
    return Estimate(
        typicalDay = pace,
        dailyRate = pace,
        rangeHalfWidth = { daysAhead -> FALLBACK_RANGE_SHARE * pace * daysAhead },
    )
}

/* -------------------------------------------------------------------------- */
/* Data helpers                                                               */
/* -------------------------------------------------------------------------- */

/**
 * Spending on each of the 90 days before today, oldest first (today is still under way, so it's not
 * history yet). Days before the very first transaction are left out: they weren't quiet days, they
 * were days before there was any data.
 */
private fun recentDailyTotals(database: Database, today: LocalDate): List<Double> {
    val historyStart = firstTransactionDate(database) ?: return emptyList()

    var from = today.minusDays(HISTORY_DAYS.toLong())
    if (from < historyStart) from = historyStart
    return dailySpending(database, today, from = from, to = today.minusDays(1)).map { entry -> entry.total }
}

/** A whole month's spending, or null when the database has nothing for that month. */
private fun totalForMonth(database: Database, month: YearMonth): Double? {
    if (month !in database.months) return null
    val transactions = database.transactions.filter { transaction -> transaction.month == month }
    return summarizeTransactions(database, transactions).spent
}

/* -------------------------------------------------------------------------- */
/* Statistics, kept small                                                     */
/* -------------------------------------------------------------------------- */

/** Adds the values up in order, like the website's sumBy (so the floating-point crumbs match). */
private fun addUp(values: List<Double>): Double {
    var total = 0.0
    for (value in values) total += value
    return total
}

/**
 * One day's total, ready for averaging: a big day is trimmed down to `limit`, and a day where
 * refunds outweighed purchases counts as 0. Either way, one unusual day can't drag the forecast around.
 */
private fun trimDay(total: Double, limit: Double): Double {
    return minOf(maxOf(total, 0.0), limit)
}

/** The average of the values, or 0 for none. */
private fun average(values: List<Double>): Double {
    return if (values.isNotEmpty()) addUp(values) / values.size else 0.0
}

/** How far values usually sit from their average: the square root of the average squared distance. */
private fun standardDeviation(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val mean = average(values)
    val squaredDistances = values.map { value -> (value - mean) * (value - mean) }
    val averageSquaredDistance = average(squaredDistances)
    return sqrt(averageSquaredDistance)
}

/**
 * The value that `fraction` of the values sit at or below. percentile([10, 20, 30, 40, 50], 0.5) → 30.
 * When the spot falls between two values it takes the point that far between them, so
 * percentile([10, 20], 0.95) → 19.5.
 */
private fun percentile(values: List<Double>, fraction: Double): Double {
    val sorted = values.sorted()
    val position = (sorted.size - 1) * fraction
    val below = floor(position).toInt()
    val above = ceil(position).toInt()
    val partWay = position - below
    return sorted[below] + (sorted[above] - sorted[below]) * partWay
}
