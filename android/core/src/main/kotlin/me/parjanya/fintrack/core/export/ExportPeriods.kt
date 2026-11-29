// The periods an export can cover, shared by the PDF spending report (app/.../export/SpendingReport.kt)
// and the CSV of transactions (TransactionsCsv.kt), so both files always hold exactly the same days and
// are named the same way. The same as public/js/export/periods.js on the website.

package me.parjanya.fintrack.core.export

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatMonthAndYear
import java.time.LocalDate
import java.time.YearMonth

/**
 * What an export covers: one month, a whole year, everything, or a custom range of days. The
 * website's period objects ({ mode: 'month' | 'year' | 'all' | 'range' }) as Kotlin types.
 */
sealed interface ReportPeriod {
    data class Month(val month: YearMonth) : ReportPeriod

    data class WholeYear(val year: Int) : ReportPeriod

    data object AllTime : ReportPeriod

    /** Both its first and its last day are included. */
    data class Range(val from: LocalDate, val to: LocalDate) : ReportPeriod
}

/** "October 2026", "2026", "All time", or for a custom range "Sep 1 – Oct 15, 2026". */
fun periodLabel(period: ReportPeriod): String = when (period) {
    is ReportPeriod.Month -> formatMonthAndYear(period.month)
    is ReportPeriod.WholeYear -> period.year.toString()
    is ReportPeriod.Range -> formatDateRange(period.from, period.to)
    ReportPeriod.AllTime -> "All time"
}

/**
 * The transactions in the period, in the database's own order (newest first). A custom range
 * includes both its first and its last day.
 */
fun transactionsInPeriod(database: Database, period: ReportPeriod): List<Transaction> {
    return when (period) {
        is ReportPeriod.Month -> database.transactions.filter { transaction -> transaction.month == period.month }
        is ReportPeriod.WholeYear -> database.transactions.filter { transaction -> transaction.date.year == period.year }
        is ReportPeriod.Range -> database.transactions.filter { transaction -> !transaction.date.isBefore(period.from) && !transaction.date.isAfter(period.to) }
        ReportPeriod.AllTime -> database.transactions
    }
}

/**
 * Oldest first, the way you'd read a statement. A transaction without a time sorts to the end of its
 * day; ties keep their order (sortedBy is stable, like the website's Array.sort).
 */
fun oldestFirst(transactions: List<Transaction>): List<Transaction> = transactions.sortedBy { transaction -> transaction.sortKey }
