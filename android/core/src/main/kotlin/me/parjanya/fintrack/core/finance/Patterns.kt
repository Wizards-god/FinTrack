// When you spend: by day of the week, by time of day, and day by day across a calendar.
// The same as public/js/finance/patterns.js.
//
// Two kinds of sum live here, on purpose:
//   - The weekday and time-of-day patterns count purchases only. A refund says when a shop gave
//     money back, not when you chose to spend, so it would only blur the picture.
//   - dailySpending counts what each day added to spending, refunds included (a refund takes off),
//     so a month of days adds up to the month's total on Overview.
//
// Weeks start on Monday everywhere in this file.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate

/**
 * One part of the day the time-of-day pattern is split into, on a 24-hour clock.
 * `from` is included and `to` is not, so 17:00 is Evening and 16:59 is still Afternoon.
 */
data class TimeBand(
    val label: String,
    val from: Int,
    val to: Int,
)

/** The parts of the day the time-of-day pattern is split into, in order. */
val TIME_BANDS: List<TimeBand> = listOf(
    TimeBand("Night", from = 0, to = 5),
    TimeBand("Morning", from = 5, to = 11),
    TimeBand("Midday", from = 11, to = 14),
    TimeBand("Afternoon", from = 14, to = 17),
    TimeBand("Evening", from = 17, to = 21),
    TimeBand("Late", from = 21, to = 24),
)

/** Short weekday names, Monday first. */
val WEEKDAY_NAMES: List<String> = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/* -------------------------------------------------------------------------- */
/* Calendar days ("2026-10-16")                                               */
/* -------------------------------------------------------------------------- */

/** The day of the week, Monday first: 0 = Monday … 6 = Sunday. weekdayIndex(2026-10-16) → 4 (a Friday). */
fun weekdayIndex(date: LocalDate): Int {
    // java.time already counts Monday = 1 … Sunday = 7, so only the shift to start at 0 is needed.
    return date.dayOfWeek.value - 1
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** What a purchase cost, or 0 for anything that isn't a purchase (a refund, a transfer, money in…). */
private fun purchaseAmount(transaction: Transaction): Double {
    val spent = spendingIn(transaction)
    return if (spent > 0) spent else 0.0
}

/** The TIME_BANDS entry an hour falls in: hour 13 → Midday. Null for an hour outside 0–23. */
private fun timeBandFor(hour: Int): TimeBand? {
    return TIME_BANDS.firstOrNull { band -> hour >= band.from && hour < band.to }
}

/** The earliest and latest dates among some transactions. Both are null for an empty list. */
private data class DateSpan(
    val first: LocalDate?,
    val last: LocalDate?,
)

/** The earliest and latest dates among some transactions, in any order. */
private fun dateSpan(transactions: List<Transaction>): DateSpan {
    var first: LocalDate? = null
    var last: LocalDate? = null
    for (transaction in transactions) {
        if (first == null || transaction.date < first) first = transaction.date
        if (last == null || transaction.date > last) last = transaction.date
    }
    return DateSpan(first, last)
}

/* -------------------------------------------------------------------------- */
/* Patterns                                                                   */
/* -------------------------------------------------------------------------- */

/** What was spent in one weekday-and-time-of-day cell of the heatmap. */
data class TimeCell(
    /** The label of the TIME_BANDS entry: "Night", "Morning"… */
    val band: String,
    val total: Double,
    val count: Int,
)

/** One weekday's row of the heatmap: one cell for each TIME_BANDS entry, in order. */
data class WeekdayTimeRow(
    /** "Mon" … "Sun" */
    val weekday: String,
    val cells: List<TimeCell>,
)

/** Purchases on a grid of weekday × time of day, for the heatmap. */
data class WeekdayTimeGrid(
    /** Mon to Sun. */
    val rows: List<WeekdayTimeRow>,
    /** Purchases that had a time and are on the grid. */
    val timedCount: Int,
    /** Purchases with no time (only card rows carry one), left off the grid. */
    val untimedCount: Int,
    /** The biggest cell, so the heatmap knows what "darkest" means. */
    val maxTotal: Double,
)

/**
 * Purchases on a grid of weekday × time of day, for the heatmap.
 *
 * `database` isn't needed for the sums; it's taken so every insight is called the same way.
 */
fun spendingByWeekdayAndTime(database: Database, transactions: List<Transaction>): WeekdayTimeGrid {
    // The running totals of the grid: totals[weekday][band] and counts[weekday][band].
    val totals = Array(WEEKDAY_NAMES.size) { DoubleArray(TIME_BANDS.size) }
    val counts = Array(WEEKDAY_NAMES.size) { IntArray(TIME_BANDS.size) }
    var timedCount = 0
    var untimedCount = 0

    for (transaction in transactions) {
        val spent = purchaseAmount(transaction)
        if (spent == 0.0) continue

        val band = transaction.time?.let { time -> timeBandFor(time.hour) }
        if (band == null) {
            untimedCount++
            continue
        }

        val weekday = weekdayIndex(transaction.date)
        val bandIndex = TIME_BANDS.indexOf(band)
        totals[weekday][bandIndex] += spent
        counts[weekday][bandIndex]++
        timedCount++
    }

    var maxTotal = 0.0
    val rows = WEEKDAY_NAMES.mapIndexed { weekday, weekdayName ->
        val cells = TIME_BANDS.mapIndexed { bandIndex, band ->
            val cellTotal = roundToCents(totals[weekday][bandIndex])
            maxTotal = maxOf(maxTotal, cellTotal)
            TimeCell(band = band.label, total = cellTotal, count = counts[weekday][bandIndex])
        }
        WeekdayTimeRow(weekdayName, cells)
    }

    return WeekdayTimeGrid(rows, timedCount, untimedCount, maxTotal)
}

/** Purchases on one day of the week. */
data class WeekdaySpending(
    /** "Mon" … "Sun" */
    val weekday: String,
    val total: Double,
    val count: Int,
    /** How many of this weekday the range holds (quiet ones included). */
    val dayCount: Int,
    /** "An average Monday": total divided by dayCount, or 0 when the range holds none. */
    val averagePerDay: Double,
)

/**
 * Purchases by day of the week, with or without a time, Mon to Sun.
 *
 * `averagePerDay` is "an average Monday": the Mondays' total divided by how many Mondays the range
 * holds (`dayCount`), quiet Mondays included. The range is `from`–`to` when given, otherwise the
 * first to the last date among the transactions.
 */
fun spendingByWeekday(
    database: Database,
    transactions: List<Transaction>,
    from: LocalDate? = null,
    to: LocalDate? = null,
): List<WeekdaySpending> {
    val totals = DoubleArray(WEEKDAY_NAMES.size)
    val counts = IntArray(WEEKDAY_NAMES.size)
    val dayCounts = IntArray(WEEKDAY_NAMES.size)

    for (transaction in transactions) {
        val spent = purchaseAmount(transaction)
        if (spent == 0.0) continue

        val weekday = weekdayIndex(transaction.date)
        totals[weekday] += spent
        counts[weekday]++
    }

    // Count the Mondays, Tuesdays… in the range.
    val span = dateSpan(transactions)
    val firstDay = from ?: span.first
    val lastDay = to ?: span.last
    if (firstDay != null && lastDay != null) {
        var date: LocalDate = firstDay
        while (date <= lastDay) {
            dayCounts[weekdayIndex(date)]++
            date = date.plusDays(1)
        }
    }

    return WEEKDAY_NAMES.mapIndexed { weekday, weekdayName ->
        WeekdaySpending(
            weekday = weekdayName,
            total = roundToCents(totals[weekday]),
            count = counts[weekday],
            dayCount = dayCounts[weekday],
            averagePerDay = if (dayCounts[weekday] > 0) roundToCents(totals[weekday] / dayCounts[weekday]) else 0.0,
        )
    }
}

/** What one calendar day added to spending. */
data class DaySpending(
    val date: LocalDate,
    /** What the day added to spending (a refund takes off, so a day with only a refund can dip below zero). */
    val total: Double,
    /** The number of purchases that day. */
    val count: Int,
)

/** One day while dailySpending adds the transactions up. */
private class RunningDay(val date: LocalDate) {
    var total = 0.0
    var count = 0
}

/**
 * Spending on every calendar day from `from` to `to` (both included), oldest first, quiet days too.
 *
 * `total` is what the day added to spending (a refund takes off, so a day with only a refund can
 * dip below zero). `count` is the number of purchases that day.
 * Without `to` the range ends on `today` (callers pass referenceDate(database, realToday));
 * without `from` it starts at the oldest transaction.
 *
 * dailySpending(database, today, from = 2026-10-14, to = 2026-10-16)
 *   → [DaySpending(2026-10-14, 6.69, 1), DaySpending(2026-10-15, 0.0, 0), …]
 */
fun dailySpending(
    database: Database,
    today: LocalDate,
    from: LocalDate? = null,
    to: LocalDate = today,
): List<DaySpending> {
    val firstDay = from ?: firstTransactionDate(database) ?: to

    // One entry for every day up front, so days with no spending are there as zeros.
    val days = LinkedHashMap<LocalDate, RunningDay>()
    var date: LocalDate = firstDay
    while (date <= to) {
        days[date] = RunningDay(date)
        date = date.plusDays(1)
    }

    for (transaction in database.transactions) {
        val day = days[transaction.date]
        if (day == null || !countsAsSpending(transaction)) continue

        val spent = spendingIn(transaction)
        day.total += spent
        if (spent > 0) day.count++
    }

    return days.values.map { day -> DaySpending(day.date, roundToCents(day.total), day.count) }
}
