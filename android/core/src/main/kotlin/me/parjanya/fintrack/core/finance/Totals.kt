// The sums behind every screen: how much you spent, how much came in, by category and over time.
// The same as public/js/finance/totals.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth

/** What the screens are showing: one calendar month, or everything. */
sealed interface Period {
    data class Month(val month: YearMonth) : Period

    data object AllTime : Period
}

fun isInPeriod(transaction: Transaction, period: Period): Boolean = when (period) {
    is Period.AllTime -> true
    is Period.Month -> transaction.month == period.month
}

/**
 * Totals for a list of transactions. Spending is positive: a $12 charge adds 12, a $5 refund takes 5 off.
 * Tuition, transfers, card payments, investing and cancelled items stay out of spending and money in.
 * One-time purchases are added up apart, in `oneTime` (money out is positive, a refund takes off), and
 * `oneTimeCount` counts the purchases (not the refunds). They are never part of `spent`, but they are still money
 * out, so `net` (money in minus everything that went out) takes them off too.
 * Housing set apart (Kinds.kt) works the same way in `housing` and `housingCount`: never in `spent`, always in `net`.
 */
data class Totals(
    val spent: Double,
    val oneTime: Double,
    val oneTimeCount: Int,
    val housing: Double,
    val housingCount: Int,
    val moneyIn: Double,
    val familySupport: Double,
    val invested: Double,
    val tuitionIn: Double,
    val tuitionOut: Double,
    /** Money in minus spending, one-time purchases and housing. */
    val net: Double,
    val purchaseCount: Int,
    /** Each map keeps the order its keys were first seen in. */
    val spentByCategory: Map<String, Double>,
    val spentByGroup: Map<String, Double>,
    val moneyInByCategory: Map<String, Double>,
)

/** Adds an amount to a running total kept in a map. */
private fun addTo(totals: MutableMap<String, Double>, key: String, amount: Double) {
    totals[key] = (totals[key] ?: 0.0) + amount
}

fun summarizeTransactions(database: Database, transactions: List<Transaction>): Totals {
    var spent = 0.0
    var oneTime = 0.0
    var oneTimeCount = 0
    var housing = 0.0
    var housingCount = 0
    var moneyIn = 0.0
    var familySupport = 0.0
    var invested = 0.0
    var tuitionIn = 0.0
    var tuitionOut = 0.0
    var purchaseCount = 0
    val spentByCategory = LinkedHashMap<String, Double>()
    val spentByGroup = LinkedHashMap<String, Double>()
    val moneyInByCategory = LinkedHashMap<String, Double>()

    for (transaction in transactions) {
        for (part in transaction.parts) {
            when {
                part.kind.isSpending -> {
                    val partSpent = -part.amount // a charge is negative in its account, so flip it
                    spent += partSpent
                    addTo(spentByCategory, part.category, partSpent)
                    addTo(spentByGroup, database.groupOf(part.category), partSpent)
                    purchaseCount++
                }
                part.kind.isOneTime -> {
                    oneTime += -part.amount
                    if (part.amount < 0) oneTimeCount++
                }
                part.kind.isHousing -> {
                    housing += -part.amount
                    if (part.amount < 0) housingCount++
                }
                part.kind == Kind.FAMILY -> {
                    familySupport += part.amount
                    moneyIn += part.amount
                    addTo(moneyInByCategory, part.category, part.amount)
                }
                part.kind == Kind.INCOME -> {
                    moneyIn += part.amount
                    addTo(moneyInByCategory, part.category, part.amount)
                }
                part.kind == Kind.INVEST -> invested += -part.amount
                part.kind == Kind.TUITION -> {
                    if (part.amount > 0) tuitionIn += part.amount else tuitionOut += -part.amount
                }
            }
        }
    }

    val roundedSpent = roundToCents(spent)
    val roundedOneTime = roundToCents(oneTime)
    val roundedHousing = roundToCents(housing)
    val roundedMoneyIn = roundToCents(moneyIn)
    return Totals(
        spent = roundedSpent,
        oneTime = roundedOneTime,
        oneTimeCount = oneTimeCount,
        housing = roundedHousing,
        housingCount = housingCount,
        moneyIn = roundedMoneyIn,
        familySupport = roundToCents(familySupport),
        invested = roundToCents(invested),
        tuitionIn = roundToCents(tuitionIn),
        tuitionOut = roundToCents(tuitionOut),
        net = roundToCents(roundedMoneyIn - roundedSpent - roundedOneTime - roundedHousing),
        purchaseCount = purchaseCount,
        spentByCategory = spentByCategory,
        spentByGroup = spentByGroup,
        moneyInByCategory = moneyInByCategory,
    )
}

/**
 * The small note under a Net figure (Overview, Year in review, the PDF). One-time purchases and housing are in net
 * but not in "spent", so when the period has any, the note says so rather than leaving the sum a mystery.
 */
fun netNote(oneTime: Double, housing: Double = 0.0): String {
    val hasOneTime = oneTime > 0.004
    val hasHousing = housing > 0.004
    return when {
        hasOneTime && hasHousing -> "Money in minus spending, one-time and housing included"
        hasOneTime -> "Money in minus spending, one-time included"
        hasHousing -> "Money in minus spending, housing included"
        else -> "Money in minus spending"
    }
}

/** The running total of spending by the end of one day of a month. */
data class DayTotal(
    val day: Int,
    val value: Double,
)

/**
 * Spending added up day by day through one month: day 1 → 12.50, day 2 → 30.00, …
 * The current month stops at today, a past month runs to its last day, a future month is empty.
 *
 * @param today the day the numbers are worked out for (see [referenceDate])
 */
fun runningSpendingByDay(database: Database, month: YearMonth, today: LocalDate): List<DayTotal> {
    val dayCount = month.lengthOfMonth()
    val spentOnDay = DoubleArray(dayCount)

    for (transaction in database.transactions) {
        if (transaction.month != month) continue
        val dayIndex = transaction.date.dayOfMonth - 1
        for (part in transaction.parts) {
            if (part.kind.isSpending) spentOnDay[dayIndex] += -part.amount
        }
    }

    val thisMonth = YearMonth.from(today)
    val lastDay = when {
        thisMonth == month -> today.dayOfMonth
        thisMonth > month -> dayCount
        else -> 0
    }

    val runningTotals = mutableListOf<DayTotal>()
    var runningTotal = 0.0
    for (dayIndex in 0 until lastDay) {
        runningTotal += spentOnDay[dayIndex]
        runningTotals.add(DayTotal(day = dayIndex + 1, value = roundToCents(runningTotal)))
    }
    return runningTotals
}

/** This month so far against the same point last month. */
data class Pace(
    val spentSoFar: Double,
    val lastMonthByThen: Double,
    val previousMonth: YearMonth,
    /** How many days into the month the comparison is made. */
    val day: Int,
)

/**
 * This month so far against the same point last month: by day 16 you'd spent X, last month Y.
 * Null when there is no previous month to compare with.
 */
fun paceAgainstLastMonth(database: Database, month: YearMonth, today: LocalDate): Pace? {
    val previousMonth = month.minusMonths(1)
    val thisMonth = runningSpendingByDay(database, month, today)
    val lastMonth = runningSpendingByDay(database, previousMonth, today)
    if (thisMonth.isEmpty() || lastMonth.isEmpty() || previousMonth !in database.months) return null

    val day = thisMonth.size
    val lastMonthByThen = lastMonth[minOf(day, lastMonth.size) - 1].value
    return Pace(spentSoFar = thisMonth.last().value, lastMonthByThen = lastMonthByThen, previousMonth = previousMonth, day = day)
}

/** One month's spending by group, its one-time purchases, its housing and its money in. */
data class MonthTotals(
    val month: YearMonth,
    val spent: Double,
    val oneTime: Double,
    val housing: Double,
    val moneyIn: Double,
    val spentByGroup: Map<String, Double>,
)

/** One row per month for the last few months: spending by group, one-time purchases, housing and money in. */
fun monthlyTotals(database: Database, monthCount: Int = 6): List<MonthTotals> {
    return database.months.takeLast(monthCount).map { month ->
        val totals = summarizeTransactions(database, database.transactions.filter { transaction -> transaction.month == month })
        MonthTotals(month, totals.spent, totals.oneTime, totals.housing, totals.moneyIn, totals.spentByGroup)
    }
}
