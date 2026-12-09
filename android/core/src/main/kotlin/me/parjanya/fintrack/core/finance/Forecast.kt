// "Will I make it?": where your spendable money is heading over the next 30 days.
// The same as public/js/finance/forecast.js.
//
// Spendable (see Spendable.kt) is the cash in your bank accounts minus what you owe on your card. This file
// walks that number forward one day at a time, using only things the app can see in your history:
//
//   1. Everyday spending. A typical day's spending over the last 90 days, leaving out the recurring charges
//      (those are handled separately, below). Like projection.js, the few biggest days are trimmed down to the
//      95th-percentile day first, so one laptop doesn't make every future day look expensive.
//
//   2. Recurring charges (rent, phone, subscriptions: whatever findRecurring spots; rent is also guessed from your
//      latest Housing payment when it is set apart from spending and not spotted: see Rent.kt). Each one comes out of
//      the balance on the day it's expected, again and again if it comes weekly or monthly within the window.
//
//   3. Income that arrives on a schedule: the same merchant paying a steady amount at a steady rhythm
//      (a monthly transfer from family, a paycheck). If nothing like that is found, no income is assumed.
//      Money that is merely late is not counted until it shows up: a forecast should lean cautious.
//
// Card spending already counts against spendable the moment you swipe (the card balance goes up), so card
// payments are ignored here. Counting them would take the same money out twice.
//
// The likely range ("80% band") works like the one in projection.js: if days keep behaving like the last 90,
// the balance should land within 1.28 × spread × √(days ahead) of the middle line about 4 days in 5. The
// range grows with the square root of the days ahead, not the days themselves, because a pricey day and a
// cheap day partly cancel out.
//
// What it can't know: a one-off bill (a flight, a repair), a pay raise, a payment that moves to another day.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.median
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

private const val DEFAULT_DAYS = 30 // how far ahead the forecast looks
private const val HISTORY_DAYS = 90 // "everyday spending" means the 90 days before today
private const val BIG_DAY_PERCENTILE = 0.95 // days bigger than the 95th-percentile day are trimmed down to it
private const val EIGHTY_PERCENT_SPREADS = 1.28 // 80% of a bell curve lies within 1.28 standard deviations of the middle

// "Tight" means spendable dips under a cushion: the larger of $100 and a week of everyday spending.
private const val CUSHION_MINIMUM = 100.0
private const val CUSHION_DAYS_OF_SPENDING = 7

// An alert about a squeeze is only worth sending when it is close enough to act on.
private const val ALERT_WITHIN_DAYS = 14

/** The most steps nthOccurrence is asked for in one window; it only guards against a cadence we don't know. */
private const val MOST_OCCURRENCE_STEPS = 400

private const val CADENCE_WEEKLY = "weekly"
private const val CADENCE_EVERY_TWO_WEEKS = "every 2 weeks"
private const val CADENCE_MONTHLY = "monthly"
private const val CADENCE_YEARLY = "yearly"

/**
 * One income rhythm we look for, like recurring.js does for charges: the gaps between deposits must all
 * fall inside the range. Weekly and every-2-weeks need three deposits (two a week apart can be chance);
 * monthly needs two, in different months. The "semi-monthly" pay (1st and 15th) isn't covered: its gaps
 * wobble between 14 and 17 days, so it is treated as no schedule and no income is assumed.
 */
private data class IncomeSchedule(
    val cadence: String,
    val cadenceDays: Int,
    val shortestGap: Int,
    val longestGap: Int,
    val fewestDeposits: Int,
)

private val INCOME_SCHEDULES = listOf(
    IncomeSchedule(cadence = CADENCE_WEEKLY, cadenceDays = 7, shortestGap = 6, longestGap = 8, fewestDeposits = 3),
    IncomeSchedule(cadence = CADENCE_EVERY_TWO_WEEKS, cadenceDays = 14, shortestGap = 12, longestGap = 16, fewestDeposits = 3),
    IncomeSchedule(cadence = CADENCE_MONTHLY, cadenceDays = 30, shortestGap = 26, longestGap = 35, fewestDeposits = 2),
)

private const val INCOME_AMOUNT_TOLERANCE = 0.25 // recent deposits must be within 25% of their median
private const val INCOME_AMOUNTS_CHECKED = 3 // ...looking at the latest three, so a raise a while ago doesn't hide the income
private const val SMALLEST_INCOME = 10.0 // bank interest of a dollar or two isn't a paycheck; leave it out
private const val LAPSED_GRACE_DAYS = 3 // income is "lapsed" (stopped) when overdue by more than half a cycle plus 3 days

/** What happens on one day of the forecast: a bill (negative amount) or a deposit (positive amount). */
data class ForecastEvent(
    val label: String,
    val amount: Double,
)

/** One day of the forecast. Day 0 has low = value = high = start; the band fans out from there. */
data class ForecastPoint(
    val date: LocalDate,
    /** The middle line. */
    val value: Double,
    /** The low end of the likely range. */
    val low: Double,
    /** The high end of the likely range. */
    val high: Double,
    /** What that day's bills (negative amounts) and income (positive amounts) are. */
    val events: List<ForecastEvent>,
)

/** The day the middle line is lowest. */
data class LowestPoint(
    val date: LocalDate,
    val value: Double,
)

/** A recurring charge expected on `date`. The amount is in positive dollars. */
data class ExpectedBill(
    val date: LocalDate,
    val merchant: String,
    val amount: Double,
)

/** A deposit expected on `date`. */
data class ExpectedDeposit(
    val date: LocalDate,
    val label: String,
    val amount: Double,
)

/** How bad the first trouble spot is. */
enum class WarningLevel(
    /** The word the website uses for it ('below-zero' or 'tight'); it is part of a notification's id. */
    val wireName: String,
) {
    /** The middle line drops under $0, i.e. you'd have to carry a balance on the card. */
    BELOW_ZERO("below-zero"),

    /** It stays above $0 but dips under the cushion, or the low end of the likely range goes under $0. */
    TIGHT("tight"),
}

/** The first trouble spot of a forecast. */
data class ForecastWarning(
    val level: WarningLevel,
    val date: LocalDate,
    val value: Double,
    val message: String,
    /** True when just the low end of the range dips, not the middle line. */
    val onlyIfSpendingRunsHigh: Boolean,
)

/** The forecast of spendable money, day by day. */
data class SpendableForecast(
    /** Today's spendable (see spendableMoney). */
    val start: Double,
    val today: LocalDate,
    val days: Int,
    /** Day 0 (today) through day `days`. */
    val path: List<ForecastPoint>,
    /** The lowest the middle line gets. */
    val lowest: LowestPoint,
    /** Where the middle line ends. */
    val endValue: Double,
    /** A typical day of everyday spending (recurring charges left out). */
    val dailySpend: Double,
    /** How many days of history dailySpend is based on (0 to 90). */
    val historyDays: Int,
    /** Every expected recurring charge in the window. */
    val bills: List<ExpectedBill>,
    /** Every expected deposit in the window. */
    val income: List<ExpectedDeposit>,
    val warning: ForecastWarning?,
)

/**
 * The forecast of spendable money, day by day (see [SpendableForecast]).
 *
 * @param today the day the forecast starts from; callers pass referenceDate(database, realToday)
 */
fun forecastSpendable(database: Database, today: LocalDate, days: Int = DEFAULT_DAYS): SpendableForecast {
    val lastDay = today.plusDays(days.toLong())
    val start = spendableMoney(database).spendable

    val recurringCharges = findRecurring(database, today)
    val everyday = everydaySpending(database, today, recurringCharges)
    val bills = (expectedBills(recurringCharges, today, lastDay) + guessedRentBills(database, recurringCharges, today, lastDay))
        .sortedBy { bill -> bill.date }
    val income = expectedIncome(database, today, lastDay)

    val path = buildPath(start, today, days, everyday, bills, income)
    val lowest = lowestPoint(path)
    val cushion = maxOf(CUSHION_MINIMUM, CUSHION_DAYS_OF_SPENDING * everyday.typicalDay)

    // With no history, no bills and no income there is nothing to base a forecast on, so there is nothing to warn about
    // (an empty account would otherwise always look "tight").
    val hasNothingToGoOn = everyday.historyDays == 0 && bills.isEmpty() && income.isEmpty()

    return SpendableForecast(
        start = start,
        today = today,
        days = days,
        path = path,
        lowest = lowest,
        endValue = path.last().value,
        dailySpend = roundToCents(everyday.typicalDay),
        historyDays = everyday.historyDays,
        bills = bills,
        income = income,
        warning = if (hasNothingToGoOn) null else findWarning(path, cushion, today),
    )
}

/** A notification ready to send. The discreet text names no amounts and no dates. */
data class ForecastAlert(
    val id: String,
    val title: String,
    val message: String,
    val discreetTitle: String,
    val discreetMessage: String,
)

/**
 * A notification-ready version of the forecast's warning, or null when there is nothing to warn about
 * (or the squeeze is still more than two weeks away). The id is the level plus the month the trouble starts,
 * so one stretch of trouble is sent once, even while its first day slides forward from one sync to the next
 * (a date in the id would change daily and send it again every time).
 *
 * Discreet text names no amounts and no dates, like the other notifications.
 */
fun forecastAlert(database: Database, today: LocalDate): ForecastAlert? {
    val warning = forecastSpendable(database, today).warning ?: return null
    if (daysBetween(today, warning.date) > ALERT_WITHIN_DAYS) return null

    val isRunOut = warning.level == WarningLevel.BELOW_ZERO

    // The amount is left out when only the edge of the range dips: the middle line is comfortably higher.
    val leavesAmountOut = warning.date == today || warning.onlyIfSpendingRunsHigh
    val message = if (leavesAmountOut) warning.message else "${warning.message} Spendable would be about ${formatBalance(warning.value)}."

    return ForecastAlert(
        id = "forecast:${warning.level.wireName}:${YearMonth.from(warning.date)}",
        title = if (isRunOut) "Spendable money may run out" else "Money may get tight",
        message = message,
        discreetTitle = "A heads-up about your money",
        discreetMessage = "Open FinTrack to take a look.",
    )
}

/* -------------------------------------------------------------------------- */
/* Everyday spending                                                          */
/* -------------------------------------------------------------------------- */

/** A typical day's spending plus how much days usually stray from it. */
private data class EverydaySpending(
    val typicalDay: Double,
    val spread: Double,
    val historyDays: Int,
)

/**
 * A typical day's spending, with the recurring charges left out, plus how much days usually stray from it.
 *
 * Days before the very first transaction are not counted: they weren't quiet days, there just wasn't any
 * data yet. A day where refunds outweighed purchases counts as $0.
 */
private fun everydaySpending(database: Database, today: LocalDate, recurringCharges: List<RecurringCharge>): EverydaySpending {
    val nothingToGoOn = EverydaySpending(typicalDay = 0.0, spread = 0.0, historyDays = 0)

    val historyStart = firstTransactionDate(database) ?: return nothingToGoOn

    // Recurring charges are forecast on their own dates, so they must not also sit inside the daily average.
    val recurringIds = HashSet<String>()
    for (charge in recurringCharges) recurringIds.addAll(charge.transactionIds)

    val earliestDay = today.minusDays(HISTORY_DAYS.toLong())
    val firstDay = if (historyStart > earliestDay) historyStart else earliestDay
    val lastDay = today.minusDays(1) // today is still under way, so it is not history yet
    if (firstDay > lastDay) return nothingToGoOn

    // One total per day, in date order.
    val totalsByDate = LinkedHashMap<LocalDate, Double>()
    var date = firstDay
    while (date <= lastDay) {
        totalsByDate[date] = 0.0
        date = date.plusDays(1)
    }

    for (transaction in database.transactions) {
        val dayTotal = totalsByDate[transaction.date]
        if (dayTotal == null || transaction.id in recurringIds) continue
        totalsByDate[transaction.date] = dayTotal + spendingIn(transaction)
    }

    val dailyTotals = totalsByDate.values.toList()
    val bigDayLimit = percentile(dailyTotals, BIG_DAY_PERCENTILE)
    val trimmedTotals = dailyTotals.map { total -> minOf(maxOf(total, 0.0), bigDayLimit) }

    return EverydaySpending(
        typicalDay = average(trimmedTotals),
        spread = standardDeviation(trimmedTotals),
        historyDays = trimmedTotals.size,
    )
}

/* -------------------------------------------------------------------------- */
/* Bills: recurring charges                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Every recurring charge expected from tomorrow through `lastDay`, soonest first.
 *
 * A charge that is a few days late but not lapsed is still expected any day, so it is placed tomorrow:
 * the cautious guess for money going out.
 */
private fun expectedBills(recurringCharges: List<RecurringCharge>, today: LocalDate, lastDay: LocalDate): List<ExpectedBill> {
    val dueSoon = upcomingCharges(recurringCharges, today, days = daysBetween(today, lastDay))

    val bills = mutableListOf<ExpectedBill>()
    for (upcoming in dueSoon) {
        val charge = upcoming.charge
        val amount = if (charge.priceChange != null) charge.latestAmount else charge.typicalAmount // what it costs now
        val dates = occurrencesInWindow(charge.nextDate, charge.cadence, today, lastDay, moveLateOnesToTomorrow = true)
        for (date in dates) bills.add(ExpectedBill(date, charge.merchant, amount))
    }
    return bills.sortedBy { bill -> bill.date }
}

/**
 * Rent as a bill when housing is set apart but findRecurring found no Housing charge: the newest Housing payment,
 * repeated monthly (see Rent.kt). When findRecurring did find it, it is already one of the bills above, so
 * nothing is added here. Always empty when housing counts as regular spending: then rent is in everyday spending.
 */
private fun guessedRentBills(database: Database, recurringCharges: List<RecurringCharge>, today: LocalDate, lastDay: LocalDate): List<ExpectedBill> {
    val bills = mutableListOf<ExpectedBill>()
    for (payment in housingPayments(database, today, recurringCharges).filter { found -> found.isGuess }) {
        for (date in housingPaymentDates(payment, today, lastDay)) bills.add(ExpectedBill(date, payment.merchant, payment.amount))
    }
    return bills
}

/**
 * The dates a charge or deposit lands on inside the window (tomorrow through `lastDay`), starting from
 * its next expected date. Weekly and every-2-weeks repeat by days; monthly and yearly keep their day of the
 * month (a bill due on the 31st lands on the last day of a shorter month).
 *
 * `moveLateOnesToTomorrow`: when the first expected date has already passed (it is late), put it tomorrow
 * instead of dropping it. Later occurrences that have passed are dropped either way.
 *
 * `dueDay`: the day of the month a monthly or yearly one is really due, when that is later than the day of
 * `nextDate` (see nthOccurrence).
 */
private fun occurrencesInWindow(
    nextDate: LocalDate,
    cadence: String,
    today: LocalDate,
    lastDay: LocalDate,
    moveLateOnesToTomorrow: Boolean = false,
    dueDay: Int? = null,
): List<LocalDate> {
    val tomorrow = today.plusDays(1)
    val dates = mutableListOf<LocalDate>()

    for (step in 0 until MOST_OCCURRENCE_STEPS) {
        val date = nthOccurrence(nextDate, cadence, step, dueDay)
        if (date > lastDay) break
        if (date >= tomorrow) {
            if (date != dates.lastOrNull()) dates.add(date) // a late weekly one moved to tomorrow must not land twice
        } else if (step == 0 && moveLateOnesToTomorrow) {
            dates.add(tomorrow)
        }
        if (cadence == CADENCE_YEARLY && dates.isNotEmpty()) break // a yearly bill comes once in a 30-day window
    }
    return dates
}

/**
 * The date of the `step`-th occurrence after `firstDate` (step 0 is `firstDate` itself).
 * `dueDay` (monthly and yearly only) is the day of the month to aim for; it defaults to `firstDate`'s own day.
 * It matters when `firstDate` was pushed back by a short month: a pay day on the 31st that landed on Feb 28
 * should come back to the 31st in March, not stay on the 28th.
 */
private fun nthOccurrence(firstDate: LocalDate, cadence: String, step: Int, dueDay: Int?): LocalDate {
    if (cadence == CADENCE_WEEKLY) return firstDate.plusDays(7L * step)
    if (cadence == CADENCE_EVERY_TWO_WEEKS) return firstDate.plusDays(14L * step)
    if (cadence == CADENCE_MONTHLY) return addCalendarMonths(firstDate, step, dueDay)
    return addCalendarMonths(firstDate, 12 * step, dueDay) // yearly
}

/**
 * The same day of the month, `count` months later; a day the target month doesn't have moves back to
 * its last day. addCalendarMonths(2026-01-31, 1) → 2026-02-28.
 * `dueDay` replaces the day taken from `date`: addCalendarMonths(2026-02-28, 1, 31) → 2026-03-31.
 */
private fun addCalendarMonths(date: LocalDate, count: Int, dueDay: Int?): LocalDate {
    val day = if (dueDay == null || dueDay == 0) date.dayOfMonth else dueDay
    val targetMonth = YearMonth.from(date).plusMonths(count.toLong())
    return targetMonth.atDay(minOf(day, targetMonth.lengthOfMonth()))
}

/* -------------------------------------------------------------------------- */
/* Income that arrives on a schedule                                          */
/* -------------------------------------------------------------------------- */

/** A money-in source that keeps to a schedule. */
private data class IncomeSource(
    val label: String,
    val amount: Double,
    val cadence: String,
    val nextDate: LocalDate,
    /** The day of the month a monthly deposit keeps; null for weekly and every-2-weeks ones. */
    val dueDay: Int?,
)

/** One deposit of income or family money. */
private data class Deposit(
    val date: LocalDate,
    val merchant: String,
    val amount: Double,
)

/**
 * Every deposit expected from tomorrow through `lastDay`, soonest first.
 * Only deposits from a source that has paid at a steady rhythm and a steady amount count.
 */
private fun expectedIncome(database: Database, today: LocalDate, lastDay: LocalDate): List<ExpectedDeposit> {
    val expected = mutableListOf<ExpectedDeposit>()
    for (source in findIncomeSources(database, today)) {
        val dates = occurrencesInWindow(source.nextDate, source.cadence, today, lastDay, dueDay = source.dueDay)
        for (date in dates) expected.add(ExpectedDeposit(date, source.label, source.amount))
    }
    return expected.sortedBy { deposit -> deposit.date }
}

/**
 * The money-in sources that keep to a schedule.
 * The idea is recurring.js's, applied to deposits: the same source, a steady amount, steady gaps, and
 * still active (not overdue by more than half a cycle).
 */
private fun findIncomeSources(database: Database, today: LocalDate): List<IncomeSource> {
    // Oldest first, because depositsUpTo is.
    val depositsBySource = depositsUpTo(database, today).groupBy { deposit -> merchantKey(deposit.merchant) }

    val sources = mutableListOf<IncomeSource>()
    for (deposits in depositsBySource.values) {
        val source = incomeSourceFrom(deposits, today)
        if (source != null) sources.add(source)
    }
    return sources
}

/** Every deposit of income or family money up to `today`, oldest first. */
private fun depositsUpTo(database: Database, today: LocalDate): List<Deposit> {
    val deposits = mutableListOf<Deposit>()
    // database.transactions is newest first; walk it backwards so the list comes out oldest first.
    for (transaction in database.transactions.asReversed()) {
        if (transaction.date > today || transaction.status == TransactionStatus.REVERSED) continue

        var moneyIn = 0.0
        for (part in transaction.parts) {
            val isMoneyIn = part.kind == Kind.INCOME || part.kind == Kind.FAMILY
            if (isMoneyIn && part.amount > 0) moneyIn += part.amount
        }
        if (moneyIn >= SMALLEST_INCOME) deposits.add(Deposit(transaction.date, transaction.merchant, moneyIn))
    }
    return deposits
}

/** The income source one merchant's deposits (oldest first) add up to, or null when they are not a schedule. */
private fun incomeSourceFrom(deposits: List<Deposit>, today: LocalDate): IncomeSource? {
    val dates = deposits.map { deposit -> deposit.date }

    for (schedule in INCOME_SCHEDULES) {
        val runStart = startOfRunOnSchedule(dates, schedule)
        val runDates = dates.drop(runStart)
        if (runDates.size < schedule.fewestDeposits) continue

        // Two deposits 26 days apart can still land in the same month (Oct 1 and Oct 27).
        if (schedule.cadence == CADENCE_MONTHLY && runDates.map { date -> YearMonth.from(date) }.toSet().size < 2) continue

        // The amount to expect is the middle of the latest few; all of them should be close to it.
        val latestAmounts = deposits.takeLast(INCOME_AMOUNTS_CHECKED).map { deposit -> deposit.amount }
        val usualAmount = median(latestAmounts)
        val amountsAreSteady = latestAmounts.all { amount -> abs(amount - usualAmount) <= usualAmount * INCOME_AMOUNT_TOLERANCE }
        if (!amountsAreSteady) continue

        // A monthly deposit keeps its pay day: the latest day of the month seen in the run (a month-end paycheck
        // that landed on Feb 28 is still due on the 31st), like recurring.js does for bills.
        val dueDay: Int? = if (schedule.cadence == CADENCE_MONTHLY) runDates.maxOf { date -> date.dayOfMonth } else null
        val nextDate = nthOccurrence(runDates.last(), schedule.cadence, 1, dueDay)
        val daysOverdue = daysBetween(nextDate, today)
        if (daysOverdue > schedule.cadenceDays / 2.0 + LAPSED_GRACE_DAYS) continue // it stopped coming

        return IncomeSource(
            label = deposits.last().merchant,
            amount = roundToCents(usualAmount),
            cadence = schedule.cadence,
            nextDate = nextDate,
            dueDay = dueDay,
        )
    }
    return null
}

/**
 * Where the latest unbroken run of deposits starts (an index into `dates`, oldest first): walking back
 * from the newest, the run goes on while each gap fits the schedule.
 */
private fun startOfRunOnSchedule(dates: List<LocalDate>, schedule: IncomeSchedule): Int {
    var start = dates.size - 1
    while (start > 0) {
        val gap = daysBetween(dates[start - 1], dates[start])
        if (gap < schedule.shortestGap || gap > schedule.longestGap) break
        start--
    }
    return start
}

/* -------------------------------------------------------------------------- */
/* The path, the lowest point and the warning                                 */
/* -------------------------------------------------------------------------- */

/** Walks spendable forward day by day: everyday spending out, bills out, income in, with the widening band. */
private fun buildPath(
    start: Double,
    today: LocalDate,
    days: Int,
    everyday: EverydaySpending,
    bills: List<ExpectedBill>,
    income: List<ExpectedDeposit>,
): List<ForecastPoint> {
    // What happens on each date, bills first and then deposits.
    val eventsByDate = HashMap<LocalDate, MutableList<ForecastEvent>>()
    for (bill in bills) {
        eventsByDate.getOrPut(bill.date) { mutableListOf() }.add(ForecastEvent(bill.merchant, -bill.amount))
    }
    for (deposit in income) {
        eventsByDate.getOrPut(deposit.date) { mutableListOf() }.add(ForecastEvent(deposit.label, deposit.amount))
    }

    val path = mutableListOf<ForecastPoint>()
    var value = start
    for (daysAhead in 0..days) {
        val date = today.plusDays(daysAhead.toLong())
        val events: List<ForecastEvent> = eventsByDate[date] ?: emptyList()

        if (daysAhead > 0) value += -everyday.typicalDay + events.sumOf { event -> event.amount }
        val halfWidth = EIGHTY_PERCENT_SPREADS * everyday.spread * sqrt(daysAhead.toDouble())
        path.add(
            ForecastPoint(
                date = date,
                value = roundToCents(value),
                low = roundToCents(value - halfWidth),
                high = roundToCents(value + halfWidth),
                events = events,
            ),
        )
    }
    return path
}

/** The day the middle line is lowest (the earliest such day). */
private fun lowestPoint(path: List<ForecastPoint>): LowestPoint {
    var lowest = path[0]
    for (point in path) {
        if (point.value < lowest.value) lowest = point
    }
    return LowestPoint(lowest.date, lowest.value)
}

/**
 * null when spendable stays comfortable, otherwise the first trouble spot:
 *   below-zero: the middle line drops under $0, i.e. you'd have to carry a balance on the card.
 *   tight: it stays above $0 but dips under the cushion, or the low end of the likely range goes under $0.
 *          `onlyIfSpendingRunsHigh` is true when it is just the range's low end: the middle line is above the cushion.
 */
private fun findWarning(path: List<ForecastPoint>, cushion: Double, today: LocalDate): ForecastWarning? {
    val belowZero = path.firstOrNull { point -> point.value < 0 }
    if (belowZero != null) return warningAt(WarningLevel.BELOW_ZERO, belowZero, today, onlyIfSpendingRunsHigh = false)

    val tight = path.firstOrNull { point -> point.value < cushion || point.low < 0 }
    if (tight != null) return warningAt(WarningLevel.TIGHT, tight, today, onlyIfSpendingRunsHigh = tight.value >= cushion)

    return null
}

private fun warningAt(level: WarningLevel, point: ForecastPoint, today: LocalDate, onlyIfSpendingRunsHigh: Boolean): ForecastWarning {
    return ForecastWarning(
        level = level,
        date = point.date,
        value = point.value,
        message = warningMessage(level, point.date, today, onlyIfSpendingRunsHigh),
        onlyIfSpendingRunsHigh = onlyIfSpendingRunsHigh,
    )
}

/**
 * Plain words: "At your usual pace, money gets tight around Nov 28."
 * When only the likely range dips, that is a "what if", not what the usual pace gives.
 */
private fun warningMessage(level: WarningLevel, date: LocalDate, today: LocalDate, onlyIfSpendingRunsHigh: Boolean): String {
    if (date == today) {
        return if (level == WarningLevel.BELOW_ZERO) "Spendable is already below zero." else "Spendable is already running low."
    }
    val around = "around ${formatShortDate(date)}"
    if (onlyIfSpendingRunsHigh) return "If spending runs higher than usual, money could get tight $around."
    return if (level == WarningLevel.BELOW_ZERO) {
        "At your usual pace, you run out of spendable money $around."
    } else {
        "At your usual pace, money gets tight $around."
    }
}

/* -------------------------------------------------------------------------- */
/* Statistics, kept small (the same ones projection.js uses)                  */
/* -------------------------------------------------------------------------- */

/** Whole days from one calendar day to another. Negative if `to` comes first. */
private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

private fun average(values: List<Double>): Double {
    return if (values.isNotEmpty()) values.sum() / values.size else 0.0
}

/** How far values usually sit from their average: the square root of the average squared distance. */
private fun standardDeviation(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val mean = average(values)
    val squaredDistances = values.map { value -> (value - mean) * (value - mean) }
    return sqrt(average(squaredDistances))
}

/**
 * The value that `fraction` of the values sit at or below. percentile([10, 20, 30, 40, 50], 0.5) → 30.
 * Between two values it takes the point that far between them: percentile([10, 20], 0.95) → 19.5.
 */
private fun percentile(values: List<Double>, fraction: Double): Double {
    val sorted = values.sorted()
    val position = (sorted.size - 1) * fraction
    val below = floor(position).toInt()
    val above = ceil(position).toInt()
    return sorted[below] + (sorted[above] - sorted[below]) * (position - below)
}
