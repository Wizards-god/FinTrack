// Budgets: a monthly limit for all spending and/or for single categories, and how you're doing
// against them. Everything here is plain sums over the database.
// The same as public/js/finance/budgets.js.
//
// Where the limits themselves live: in the app settings (data/AppSettings.kt), shaped like
//   Budgets(total = 900.0, categories = mapOf("Dining Out" to 150.0, "Coffee & Snacks" to 40.0))
// `total` is for all spending together (or null), and each category limit is a monthly amount in dollars.
//
// How "how am I doing" works, in plain words:
//
// 1. Spent is what the rest of the app calls spending: purchases count, refunds take off, and
//    transfers, card payments, tuition and investing are left out (see summarizeTransactions).
//
// 2. For the month that's still under way, we also guess where each budget will end up. The total
//    uses the same forecast as Overview (projectMonthEnd). A category uses the same idea on its own:
//    what's spent so far, plus a daily rate for the days left. The rate blends the category's typical
//    day over the last 90 days (its biggest spending days trimmed, so one big purchase doesn't count as "typical")
//    with this month's own pace, and leans on this month's pace more as the month goes on.
//
// 3. Each budget gets a status:
//      over           you've already spent more than the limit
//      heading-over   not over yet, but on the forecast you will be (current month only)
//      close          you've used 85% or more of it, or you're 15 points ahead of the month's pace
//                     (spent 60% of the budget by the time 45% of the month is gone)
//      fine           everything else

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil
import kotlin.math.floor

private const val CLOSE_SHARE = 0.85 // using 85% of a budget or more is "close"
private const val AHEAD_OF_PACE_SHARE = 0.15 // being 15 points ahead of the month's pace is "close" too

private const val HISTORY_DAYS = 90 // "typical day" means the 90 days before today, like the Overview forecast
private const val MINIMUM_HISTORY_DAYS = 14 // with less than two weeks of history, only this month's pace is used
private const val BIG_DAY_PERCENTILE = 0.95 // days bigger than the 95th-percentile spending day are trimmed down to it
private const val MINIMUM_SPENDING_DAYS_TO_TRIM = 5 // with fewer days of spending in a category than this, nothing is trimmed

private const val MONTHS_FOR_SUGGESTIONS = 3 // suggestions look at the last 3 full months...
private const val MONTHS_NEEDED_FOR_SUGGESTION = 2 // ...and a category needs spending in at least 2 of them
private const val SUGGESTION_ROUNDING = 10.0 // category suggestions round up to the next $10
private const val TOTAL_SUGGESTION_ROUNDING = 50.0 // and the total to the next $50

/** The name the all-spending budget is shown under. */
private const val TOTAL_BUDGET_NAME = "All spending"

/**
 * How one budget is doing. Declared from most to least worth looking at, so the riskiest budgets
 * are listed first (the website's STATUS_RANK is the position in this list).
 */
enum class BudgetStatus(
    /** The word the website uses for it, and the one inside an alert's id. */
    val wireName: String,
) {
    /** You've already spent more than the limit. */
    OVER("over"),

    /** Not over yet, but on the forecast you will be (current month only). */
    HEADING_OVER("heading-over"),

    /** You've used 85% or more of it, or you're 15 points ahead of the month's pace. */
    CLOSE("close"),

    /** Everything else. */
    FINE("fine"),
}

/**
 * One budget's row: the all-spending budget, or one category's.
 */
data class BudgetRow(
    /** The category name, or "All spending" for the total. */
    val name: String,
    val limit: Double,
    val spent: Double,
    /** limit − spent (negative once you're over). */
    val left: Double,
    /** spent / limit: 0.5 is half used (0 when refunds outweigh purchases). */
    val share: Double,
    /** The month-end estimate; null unless this is the current month. */
    val projected: Double?,
    val status: BudgetStatus,
)

/** How every budget is doing in one month, from [budgetProgress]. */
data class BudgetProgress(
    val month: YearMonth,
    /** True when `today` is in this month. */
    val isCurrentMonth: Boolean,
    /** Days of the month gone: today's day for the current month, all of them for a past month, 0 for a future one. */
    val dayOfMonth: Int,
    val daysInMonth: Int,
    /** The share of the month that's gone, 0 to 1. */
    val paceShare: Double,
    /** The row for the all-spending budget, or null when there isn't one. */
    val total: BudgetRow?,
    /** A row for each category with a budget, most at risk first. */
    val categories: List<BudgetRow>,
    /** Spending in categories that have no budget of their own. */
    val unbudgetedSpending: Double,
    /** One-time purchases that month: they are not counted against any budget, so the card shows them beside the total. */
    val oneTime: Double,
    /** Housing set apart from spending that month: not in "All spending" either, shown the same way. */
    val housing: Double,
)

/** How far into the month we are, which decides whether a budget is "ahead of pace". */
private data class MonthPace(
    val isCurrentMonth: Boolean,
    val paceShare: Double,
)

/**
 * How every budget is doing in `month`.
 *
 * `budgets` is { total, categories } as saved in the settings. Limits that aren't above zero are ignored.
 *
 * @param today the day the numbers are worked out for (callers pass referenceDate(database, realToday))
 */
fun budgetProgress(database: Database, budgets: Budgets, month: YearMonth, today: LocalDate): BudgetProgress {
    val dayCount = month.lengthOfMonth()
    val todayMonth = YearMonth.from(today)
    val isCurrentMonth = todayMonth == month

    var dayOfMonth = 0 // a month that hasn't started has had no days yet
    if (isCurrentMonth) {
        dayOfMonth = today.dayOfMonth
    } else if (todayMonth > month) {
        dayOfMonth = dayCount
    }
    val paceShare = dayOfMonth.toDouble() / dayCount
    val pace = MonthPace(isCurrentMonth, paceShare)

    val monthTransactions = database.transactions.filter { transaction -> transaction.month == month }
    val monthTotals = summarizeTransactions(database, monthTransactions)
    val projection = if (isCurrentMonth) projectMonthEnd(database, month, today) else null
    val dailySpending = if (isCurrentMonth) categoryDailySpending(database, today) else emptyMap()

    val categoryLimits = limitsOf(budgets)

    val categoryRows = mutableListOf<BudgetRow>()
    for ((name, limit) in categoryLimits) {
        // Housing set apart from spending isn't in spentByCategory, so a budget on the Housing category adds it back.
        val housingBack = if (name == HOUSING_CATEGORY) monthTotals.housing else 0.0
        val spent = roundToCents((monthTotals.spentByCategory[name] ?: 0.0) + housingBack)
        val projected = if (isCurrentMonth) projectedCategoryTotal(database, dailySpending[name], spent, today) else null
        categoryRows.add(budgetRow(name, limit, spent, projected, pace))
    }
    val sortedCategoryRows = categoryRows.sortedWith(::mostAtRiskFirst)

    val totalLimit = budgets.total ?: 0.0
    val total = if (totalLimit > 0) budgetRow(TOTAL_BUDGET_NAME, totalLimit, monthTotals.spent, projection?.projected, pace) else null

    var budgetedSpending = 0.0
    for (name in categoryLimits.keys) budgetedSpending += monthTotals.spentByCategory[name] ?: 0.0
    val unbudgetedSpending = roundToCents(maxOf(0.0, monthTotals.spent - budgetedSpending))

    return BudgetProgress(
        month = month,
        isCurrentMonth = isCurrentMonth,
        dayOfMonth = dayOfMonth,
        daysInMonth = dayCount,
        paceShare = paceShare,
        total = total,
        categories = sortedCategoryRows,
        unbudgetedSpending = unbudgetedSpending,
        oneTime = monthTotals.oneTime,
        housing = monthTotals.housing,
    )
}

/** The category limits that are real budgets (above zero), as a plain name → dollars map, in the settings' order. */
private fun limitsOf(budgets: Budgets): Map<String, Double> {
    val limits = LinkedHashMap<String, Double>()
    for ((name, limit) in budgets.categories) {
        if (limit > 0) limits[name] = limit
    }
    return limits
}

/** One budget's row (see [BudgetProgress] for what's in it). */
private fun budgetRow(name: String, limit: Double, spent: Double, projected: Double?, pace: MonthPace): BudgetRow {
    val share = maxOf(0.0, spent / limit)
    val left = roundToCents(limit - spent)
    val roundedSpent = roundToCents(spent)
    return BudgetRow(
        name = name,
        limit = limit,
        spent = roundedSpent,
        left = left,
        share = share,
        projected = projected,
        status = statusOf(roundedSpent, limit, share, projected, pace),
    )
}

/** Which status a budget gets: see the top of this file. */
private fun statusOf(spent: Double, limit: Double, share: Double, projected: Double?, pace: MonthPace): BudgetStatus {
    if (spent > limit) return BudgetStatus.OVER
    if (pace.isCurrentMonth && projected != null && projected > limit) return BudgetStatus.HEADING_OVER

    val isAheadOfPace = pace.isCurrentMonth && share - pace.paceShare >= AHEAD_OF_PACE_SHARE
    if (share >= CLOSE_SHARE || isAheadOfPace) return BudgetStatus.CLOSE
    return BudgetStatus.FINE
}

/** Sort order for the rows: by status first, then the budget with the most used (or forecast to be used) first. */
private fun mostAtRiskFirst(a: BudgetRow, b: BudgetRow): Int {
    if (a.status != b.status) return a.status.ordinal - b.status.ordinal

    // Bigger risk sorts first. Equal risks compare as 0, and the sort is stable, so they keep their order.
    val riskOfA = riskOf(a)
    val riskOfB = riskOf(b)
    return when {
        riskOfB > riskOfA -> 1
        riskOfB < riskOfA -> -1
        else -> 0
    }
}

/** How much of its limit a budget has used, or is forecast to use, whichever is more. */
private fun riskOf(row: BudgetRow): Double {
    val forecastShare = if (row.projected != null) row.projected / row.limit else 0.0
    return maxOf(row.share, forecastShare)
}

/* -------------------------------------------------------------------------- */
/* Where a category is heading                                                */
/* -------------------------------------------------------------------------- */

/**
 * Spending on each day, for each category, from the start of the history window through today:
 * category → (day → dollars). Days with no spending are simply missing.
 */
private fun categoryDailySpending(database: Database, today: LocalDate): Map<String, Map<LocalDate, Double>> {
    val oldestDay = today.minusDays(HISTORY_DAYS.toLong())
    val byCategory = LinkedHashMap<String, MutableMap<LocalDate, Double>>()

    for (transaction in database.transactions) {
        if (transaction.date < oldestDay || transaction.date > today) continue
        for (part in transaction.parts) {
            // Housing set apart counts here too: only a budget on the Housing category looks it up.
            if (!part.kind.isSpending && !part.kind.isHousing) continue
            val days = byCategory.getOrPut(part.category) { LinkedHashMap() }
            days[transaction.date] = (days[transaction.date] ?: 0.0) - part.amount // a charge is negative in its account
        }
    }
    return byCategory
}

/**
 * The same idea as the Overview forecast (finance/Projection.kt), for one category: what's spent so
 * far, plus a daily rate for every day still to come. `spentByDate` is that category's entry from
 * categoryDailySpending (null when it has no spending at all in the window).
 */
private fun projectedCategoryTotal(
    database: Database,
    spentByDate: Map<LocalDate, Double>?,
    spentSoFar: Double,
    today: LocalDate,
): Double {
    val month = YearMonth.from(today)
    val day = today.dayOfMonth
    val dayCount = month.lengthOfMonth()
    val daysLeft = dayCount - day
    val firstDayOfHistory = firstTransactionDate(database)
    if (daysLeft == 0 || firstDayOfHistory == null) return spentSoFar

    // What the category spent on each day from `from` to `to`, quiet days as 0.
    fun amountsBetween(from: LocalDate, to: LocalDate): List<Double> {
        val amounts = mutableListOf<Double>()
        var date = from
        while (date <= to) {
            amounts.add(spentByDate?.get(date) ?: 0.0)
            date = date.plusDays(1)
        }
        return amounts
    }

    // Days before the very first transaction weren't quiet days, there just wasn't any data yet.
    val historyFrom = laterOf(today.minusDays(HISTORY_DAYS.toLong()), firstDayOfHistory)
    val history = amountsBetween(historyFrom, today.minusDays(1))
    val thisMonthDays = amountsBetween(laterOf(month.atDay(1), firstDayOfHistory), today)

    val dailyRate: Double
    if (history.size >= MINIMUM_HISTORY_DAYS) {
        // "Big" is judged against the days this category had any spending at all. Most categories are quiet
        // on most days (you don't shop every day), so judged against every day the limit would be $0 and every
        // shopping trip would be trimmed away, forecasting no more shopping this month. With only a few
        // spending days there's too little to tell what's big, so nothing is trimmed.
        val daysWithSpending = history.filter { amount -> amount > 0 }
        val bigDayLimit = if (daysWithSpending.size >= MINIMUM_SPENDING_DAYS_TO_TRIM) {
            percentile(daysWithSpending, BIG_DAY_PERCENTILE)
        } else {
            Double.POSITIVE_INFINITY
        }
        val typicalDay = average(history.map { amount -> trimDay(amount, bigDayLimit) })
        val thisMonthPace = average(thisMonthDays.map { amount -> trimDay(amount, bigDayLimit) })
        val shareOfMonthGone = day.toDouble() / dayCount
        dailyRate = shareOfMonthGone * thisMonthPace + (1 - shareOfMonthGone) * typicalDay
    } else {
        // Too little history for a "typical day": carry this month's pace forward.
        dailyRate = if (thisMonthDays.isNotEmpty()) maxOf(0.0, spentSoFar / thisMonthDays.size) else 0.0
    }

    return roundToCents(spentSoFar + dailyRate * daysLeft)
}

/** The later of two days. */
private fun laterOf(a: LocalDate, b: LocalDate): LocalDate = if (a > b) a else b

/** One day's amount ready for averaging: a big day is trimmed to `limit`, and a day of net refunds counts as 0. */
private fun trimDay(amount: Double, limit: Double): Double {
    return minOf(maxOf(amount, 0.0), limit)
}

/** Adds the values up in order, like the website's sumBy (so the floating-point crumbs match). */
private fun addUp(values: List<Double>): Double {
    var total = 0.0
    for (value in values) total += value
    return total
}

/** The average of the values, or 0 for none. */
private fun average(values: List<Double>): Double {
    return if (values.isNotEmpty()) addUp(values) / values.size else 0.0
}

/** The value that `fraction` of the values sit at or below (the same helper as in Projection.kt). */
private fun percentile(values: List<Double>, fraction: Double): Double {
    val sorted = values.sorted()
    val position = (sorted.size - 1) * fraction
    val below = floor(position).toInt()
    val above = ceil(position).toInt()
    return sorted[below] + (sorted[above] - sorted[below]) * (position - below)
}

/* -------------------------------------------------------------------------- */
/* Typical months, and suggested budgets                                      */
/* -------------------------------------------------------------------------- */

/** What one category usually costs in a month. */
data class TypicalCategorySpending(
    /** The average over the months it had spending in. */
    val average: Double,
    val monthsWithSpending: Int,
)

/** What a normal month looks like, from [typicalMonthlySpending]. */
data class TypicalMonthlySpending(
    /** The full months used, oldest first, e.g. [2026-08, 2026-09]. */
    val months: List<YearMonth>,
    /** The average month's total spending (0 when there are no full months). */
    val total: Double,
    /** Category → its average and the number of months it had spending in. */
    val byCategory: Map<String, TypicalCategorySpending>,
)

/**
 * What a normal month looks like, from the last 3 full months before the month `today` is in.
 * A month counts as "full" when the data covers all of it: the month the data starts in is skipped
 * unless the very first transaction is on the 1st.
 */
fun typicalMonthlySpending(database: Database, today: LocalDate): TypicalMonthlySpending {
    val firstDay = firstTransactionDate(database)
    val thisMonth = YearMonth.from(today)

    val months = mutableListOf<YearMonth>()
    for (step in 1..MONTHS_FOR_SUGGESTIONS) {
        val month = thisMonth.minusMonths(step.toLong())
        val isFullMonth = firstDay != null && month in database.months && month.atDay(1) >= firstDay
        if (isFullMonth) months.add(month)
    }
    months.reverse() // oldest first

    val totalsByMonth = months.map { month ->
        summarizeTransactions(database, database.transactions.filter { transaction -> transaction.month == month })
    }

    // category → what it came to in each month that had spending in it
    val spentByCategory = LinkedHashMap<String, MutableList<Double>>()
    for (totals in totalsByMonth) {
        for ((category, spent) in totals.spentByCategory) {
            if (spent <= 0) continue
            spentByCategory.getOrPut(category) { mutableListOf() }.add(spent)
        }
    }

    val byCategory = LinkedHashMap<String, TypicalCategorySpending>()
    for ((category, amounts) in spentByCategory) {
        byCategory[category] = TypicalCategorySpending(average = roundToCents(average(amounts)), monthsWithSpending = amounts.size)
    }

    return TypicalMonthlySpending(
        months = months,
        total = roundToCents(average(totalsByMonth.map { totals -> totals.spent })),
        byCategory = byCategory,
    )
}

/**
 * Budgets to start from: for every category with spending in at least 2 of the last 3 full months,
 * the average of those months rounded up to the next $10. The total is those added up, rounded up
 * to the next $50 (null when there are no suggestions at all).
 *
 * suggestedBudgets(database, today) → Budgets(total = 750.0, categories = {Dining Out=130.0, Groceries=150.0})
 */
fun suggestedBudgets(database: Database, today: LocalDate): Budgets {
    val typical = typicalMonthlySpending(database, today)

    val categories = LinkedHashMap<String, Double>()
    for ((category, typicalSpending) in typical.byCategory) {
        if (typicalSpending.monthsWithSpending < MONTHS_NEEDED_FOR_SUGGESTION) continue
        categories[category] = roundUpTo(typicalSpending.average, SUGGESTION_ROUNDING)
    }

    val added = addUp(categories.values.toList())
    return Budgets(total = if (added > 0) roundUpTo(added, TOTAL_SUGGESTION_ROUNDING) else null, categories = categories)
}

/** roundUpTo(131.2, 10) → 140. An amount that is already a multiple stays as it is. */
private fun roundUpTo(amount: Double, step: Double): Double {
    return ceil(roundToCents(amount) / step) * step
}

/* -------------------------------------------------------------------------- */
/* Notifications                                                              */
/* -------------------------------------------------------------------------- */

/**
 * One alert for a category budget that is over, or heading over, this month.
 *
 * The id is the same all month for the same category and status ("budget:2026-10:Dining Out:over"),
 * so a notification is only sent once. A budget that goes from heading-over to over sends a second one,
 * which is what you'd want. The discreet text is safe on a lock screen: no category, no amount.
 */
data class BudgetAlert(
    val id: String,
    val category: String,
    /** Only [BudgetStatus.OVER] or [BudgetStatus.HEADING_OVER]. */
    val status: BudgetStatus,
    val title: String,
    val message: String,
    val discreetTitle: String,
    val discreetMessage: String,
)

/** One alert for each category budget that is over, or heading over, this month. */
fun budgetAlerts(database: Database, budgets: Budgets, today: LocalDate): List<BudgetAlert> {
    val month = YearMonth.from(today)
    val progress = budgetProgress(database, budgets, month, today)

    val alerts = mutableListOf<BudgetAlert>()
    for (row in progress.categories) {
        if (row.status != BudgetStatus.OVER && row.status != BudgetStatus.HEADING_OVER) continue

        val isOver = row.status == BudgetStatus.OVER
        // A heading-over row always has a forecast (it only gets that status in the current month);
        // the fallback to the amount spent is never used.
        val projected = row.projected ?: row.spent
        alerts.add(
            BudgetAlert(
                id = "budget:$month:${row.name}:${row.status.wireName}",
                category = row.name,
                status = row.status,
                title = if (isOver) "${row.name} is over budget" else "${row.name} is heading over budget",
                message = if (isOver) {
                    "You’ve spent ${formatMoney(row.spent)} of your ${formatMoney(row.limit)} budget."
                } else {
                    "You’re on pace for ${formatMoney(projected)} against a ${formatMoney(row.limit)} budget."
                },
                discreetTitle = "A budget needs a look",
                discreetMessage = "Open FinTrack to see where you stand.",
            ),
        )
    }
    return alerts
}

/**
 * "2 budgets need a look": what to say when several alerts come at once, in words that are
 * safe on a lock screen.
 */
fun budgetAlertsSummary(count: Int): String {
    return if (count == 1) "A budget needs a look" else "${countOf(count, "budget")} need a look"
}

/* -------------------------------------------------------------------------- */
/* Typed-in amounts                                                           */
/* -------------------------------------------------------------------------- */

/** What a typed-in budget means: a valid entry with an amount, a valid blank ("no budget"), or an invalid one. */
data class ParsedBudgetAmount(
    val isValid: Boolean,
    /** The amount in dollars, or null for "no budget" (blank or 0) and for an invalid entry. */
    val value: Double?,
)

/**
 * The characters taken out of a typed amount: spaces, "$" and ",". The space characters are the ones
 * JavaScript's \s knows (Java's \s is narrower), so both apps drop exactly the same text.
 */
private val IGNORED_IN_AMOUNT = Regex("[\\t\\n\\u000B\\u000C\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF$,]")

/** A whole number of dollars, optionally followed by a point and one or two decimals. */
private val AMOUNT_SHAPE = Regex("\\d+(\\.\\d{1,2})?")

/**
 * Reads a budget typed into the edit sheet. "150", "$1,200" and "49.99" are fine. Blank and 0 both
 * mean "no budget".
 *
 *   parseBudgetAmount("$1,200") → ParsedBudgetAmount(isValid = true, value = 1200.0)
 *   parseBudgetAmount("")       → ParsedBudgetAmount(isValid = true, value = null)
 *   parseBudgetAmount("12.345") → ParsedBudgetAmount(isValid = false, value = null)   (more than 2 decimals)
 *   parseBudgetAmount("-5")     → ParsedBudgetAmount(isValid = false, value = null)
 */
fun parseBudgetAmount(text: String?): ParsedBudgetAmount {
    val cleaned = (text ?: "").replace(IGNORED_IN_AMOUNT, "")
    if (cleaned == "") return ParsedBudgetAmount(isValid = true, value = null)
    if (!AMOUNT_SHAPE.matches(cleaned)) return ParsedBudgetAmount(isValid = false, value = null)

    val value = cleaned.toDouble()
    return ParsedBudgetAmount(isValid = true, value = if (value > 0) value else null)
}
