// Answering a question: works out the numbers for what parseQuestion understood, using the same sums as the rest
// of the app, and words them. One function per kind of question (total, compare, count, average, biggest, top,
// last, money in, invested, saved, spendable, subscriptions, budget and show).
// The same as the "Answering" part of public/js/finance/ask.js.

package me.parjanya.fintrack.core.finance.ask

import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.data.matchesSearch
import me.parjanya.fintrack.core.data.parseSearch
import me.parjanya.fintrack.core.finance.BudgetRow
import me.parjanya.fintrack.core.finance.BudgetStatus
import me.parjanya.fintrack.core.finance.Purchase
import me.parjanya.fintrack.core.finance.budgetProgress
import me.parjanya.fintrack.core.finance.compareHref
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.hasOneTimePart
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.finance.merchantHref
import me.parjanya.fintrack.core.finance.merchantKey
import me.parjanya.fintrack.core.finance.oneTimeIn
import me.parjanya.fintrack.core.finance.setApartPhrase
import me.parjanya.fintrack.core.finance.percentChange
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.finance.spendingByMerchant
import me.parjanya.fintrack.core.finance.Totals
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.median
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/* -------------------------------------------------------------------------- */
/* Answering                                                                  */
/* -------------------------------------------------------------------------- */

/** What an answer needs to know about the question and the data. */
internal class AnswerContext(
    val database: Database,
    val today: LocalDate,
    val parsed: ParsedQuestion,
    val intent: AskIntent,
    /** The day of the very first transaction. */
    val historyStart: LocalDate,
    /** The saved budgets, for budget questions. */
    val budgets: Budgets?,
)

/**
 * Answers a question. See [AskAnswer] for the four kinds of result.
 *
 * answerQuestion("how much did I spend on uber in march", database, today)
 *   → AskAnswered(intent = TOTAL, headline = "You spent $184.00 at Uber in March 2026.",
 *       understood = ["Spending", "at Uber", "in March 2026"], …)
 *
 * @param today the day the question is asked on (the website uses referenceDate(database))
 * @param budgets the saved budgets, for budget questions; null when there are none
 * @param catalog what the database contains that a question could name; build it once per database
 */
fun answerQuestion(
    text: String,
    database: Database,
    today: LocalDate,
    budgets: Budgets? = null,
    catalog: AskCatalog = buildAskCatalog(database),
): AskAnswer {
    val parsed = parseQuestion(text, database, today, catalog)
    parsed.issue?.let { issue -> return issue }
    val intent = parsed.intent ?: error("A question with no problem always has an intent.")

    // These two don't depend on the history's dates.
    if (intent == AskIntent.SPENDABLE) return answerSpendable(database)
    if (intent == AskIntent.SUBSCRIPTIONS) return answerSubscriptions(database, today)

    val historyStart = firstTransactionDate(database)
        ?: return AskNoData("There are no transactions in your history yet, so there is nothing to answer from.")

    val context = AnswerContext(database, today, parsed, intent, historyStart, budgets)
    return when (intent) {
        AskIntent.TOTAL -> answerTotal(context)
        AskIntent.COMPARE -> answerCompare(context)
        AskIntent.COUNT -> answerCount(context)
        AskIntent.AVERAGE -> answerAverage(context)
        AskIntent.BIGGEST -> answerBiggest(context)
        AskIntent.TOP -> answerTop(context)
        AskIntent.LAST -> answerLast(context)
        AskIntent.MONEY_IN -> answerMoneyIn(context)
        AskIntent.INVESTED -> answerInvested(context)
        AskIntent.SAVED -> answerSaved(context)
        AskIntent.BUDGET -> answerBudget(context)
        AskIntent.SHOW -> answerShow(context)
        AskIntent.ONE_TIME -> answerOneTime(context)
        AskIntent.SPENDABLE, AskIntent.SUBSCRIPTIONS -> error("Answered above.")
    }
}

/**
 * The single period a question is about (all time when none was given), checked against the history.
 * When the period is outside the history, `giveUp` gets the "no data" answer to return.
 */
private inline fun singleScope(context: AnswerContext, giveUp: (AskNoData) -> Nothing): UsableScope {
    val period = context.parsed.periods.firstOrNull() ?: allTimePeriod(context.historyStart, context.today)
    return when (val scope = scopeOf(period, context.historyStart, context.today)) {
        is UsableScope -> scope
        is UnusableScope -> giveUp(noDataAnswer(scope, context.historyStart, context.today))
    }
}

/** The note every all-time answer ends with, plus partial-coverage notes, as one string. */
private fun notesFor(context: AnswerContext, scope: UsableScope, extra: List<String> = emptyList()): String {
    val notes = mutableListOf<String>()
    notes.addAll(coverageNotes(scope, context.historyStart))
    notes.addAll(extra)
    if (scope.period.isAllTime) notes.add(allTimeNote(context.historyStart))
    return notes.joinToString(" ")
}

/** The link and the transaction list that go with an answer about spending. */
private class SpendingEvidence(
    val transactionIds: List<String>,
    val matchCount: Int,
    val activityHref: String?,
)

private fun spendingEvidence(
    context: AnswerContext,
    scope: UsableScope,
    transactions: List<Transaction>,
    linkFrom: LocalDate = scope.from,
    linkTo: LocalDate = scope.to,
): SpendingEvidence {
    val parsed = context.parsed
    val ids = transactions.map { transaction -> transaction.id }
    return SpendingEvidence(
        transactionIds = ids,
        matchCount = transactions.size,
        activityHref = buildActivityHref(
            subjects = parsed.subjects, from = linkFrom, to = linkTo, weekdayFilter = parsed.weekdayFilter,
            extraTerms = listOf("", "type:spend"), expectedIds = ids, database = context.database,
        ),
    )
}

/**
 * A number like 3.5 or 2 the way JavaScript writes it, for values already rounded to one decimal place:
 * no ".0" on a whole number.
 */
private fun oneDecimalText(value: Double): String {
    val tenths = Math.round(value * 10)
    return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${abs(tenths % 10)}"
}

/** "day" for exactly one, otherwise "days": for a count that can have a decimal, like 1.5 weeks. */
private fun pluralForNumber(value: Double, singular: String): String = if (value == 1.0) singular else "${singular}s"

/** A number rounded to one decimal place, the way the website does it. */
private fun roundToTenth(value: Double): Double = Math.round(value * 10) / 10.0

/* ---------- total: "how much did I spend on Uber in March?" ---------- */

private fun answerTotal(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    val spent = totalSpending(database, transactions, parsed.subjects)
    val where = subjectWords(parsed.subjects)
    val whenText = whenWords(scope.period, parsed.weekdayFilter)

    val sentence = when {
        spent < 0 -> "Refunds came to ${formatMoney(-spent)} more than purchases$where$whenText."
        scope.underWay -> "You’ve spent ${formatMoney(spent)}$where so far$whenText."
        else -> "You spent ${formatMoney(spent)}$where$whenText."
    }
    val headline = sentence + plusSetApart(context, scope)

    val extra = if (transactions.isEmpty()) listOf("Nothing matched in that time.") else emptyList()
    val evidence = spendingEvidence(context, scope, transactions)
    return AskAnswered(
        intent = context.intent,
        headline = headline,
        understood = understoodList(AskIntent.TOTAL.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter),
        note = notesFor(context, scope, extra),
        transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
    )
}

/** The one-time and housing money of a period, set apart from regular spending. */
private class SetApartAmounts(val oneTime: Double, val housing: Double)

/**
 * The one-time purchases and housing of the days from `from` to `to`, for a question about all regular spending: both 0
 * when the question is narrowed to a subject or to some weekdays (they wouldn't be part of that anyway).
 */
private fun setApartOfPeriod(context: AnswerContext, from: LocalDate, to: LocalDate): SetApartAmounts {
    val parsed = context.parsed
    if (parsed.subjects.isNotEmpty() || parsed.weekdayFilter != null) return SetApartAmounts(0.0, 0.0)
    val inPeriod = context.database.transactions.filter { transaction -> transaction.date >= from && transaction.date <= to }
    val totals = summarizeTransactions(context.database, inPeriod)
    return SetApartAmounts(totals.oneTime, totals.housing)
}

/**
 * " Plus $389.00 one-time and $1,200.00 housing, not counted." for a question about all regular spending in a period
 * that also had either. Nothing when the question is narrowed (see setApartOfPeriod), or when there were none.
 */
private fun plusSetApart(context: AnswerContext, scope: UsableScope): String = plusSetApart(context, scope.from, scope.to)

private fun plusSetApart(context: AnswerContext, from: LocalDate, to: LocalDate): String {
    val amounts = setApartOfPeriod(context, from, to)
    val phrase = setApartPhrase(amounts.oneTime, amounts.housing, ::formatMoney)
    return if (phrase.isEmpty()) "" else " Plus $phrase, not counted."
}

/* ---------- one-time: "how much one-time this month?" ---------- */

private fun answerOneTime(context: AnswerContext): AskAnswer {
    val database = context.database
    val scope = singleScope(context) { return it }

    val transactions = database.transactions.filter { transaction ->
        transaction.date >= scope.from && transaction.date <= scope.to && hasOneTimePart(transaction)
    }
    val oneTime = summarizeTransactions(database, transactions).oneTime
    val purchases = transactions.filter { transaction -> oneTimeIn(transaction) > 0 && transaction.status != TransactionStatus.REVERSED }
    val whenText = whenWords(scope.period, null)
    val understood = listOf(AskIntent.ONE_TIME.label, scope.period.chip)

    if (purchases.isEmpty()) {
        return AskAnswered(intent = context.intent, headline = "You had no one-time purchases$whenText.", understood = understood, note = notesFor(context, scope))
    }

    val verb = if (scope.underWay) "You’ve had" else "You had"
    val rows = purchases.take(MOST_TOP_ROWS).map { transaction ->
        val amountText = formatMoney(oneTimeIn(transaction))
        val value = if (transaction.wasCategory.isNotEmpty()) "$amountText · was ${transaction.wasCategory}" else amountText
        AskRow("${transaction.merchant}, ${formatShortDate(transaction.date)}", value)
    }
    val showingNote = if (purchases.size > rows.size) listOf("Showing ${rows.size} of ${purchases.size}.") else emptyList()
    return AskAnswered(
        intent = context.intent,
        headline = "$verb ${formatMoney(oneTime)} in one-time purchases$whenText, ${countOf(purchases.size, "purchase")}. They are not counted in your regular spending.",
        rows = rows,
        understood = understood,
        note = notesFor(context, scope, showingNote),
        transactionIds = purchases.map { transaction -> transaction.id },
        matchCount = purchases.size,
        activityHref = oneTimeActivityHref(database, scope, purchases),
    )
}

/** The Activity link for the one-time purchases in a range, only when its search finds exactly those. */
private fun oneTimeActivityHref(database: Database, scope: UsableScope, purchases: List<Transaction>): String? {
    val query = "cat:\"one-time\" from:${scope.from} to:${scope.to}"
    val search = parseSearch(query)
    if (search.problems.isNotEmpty()) return null
    val found = database.transactions.filter { transaction -> matchesSearch(transaction, search, database) }
    val expected = purchases.map { transaction -> transaction.id }.toSet()
    val isTheSame = found.size == expected.size && found.all { transaction -> transaction.id in expected }
    return if (isTheSame) "/activity?q=${encodeUriComponent(query)}" else null
}

/* ---------- show: "show me coffee last month" ---------- */

private fun answerShow(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    val spent = totalSpending(database, transactions, parsed.subjects)
    val where = subjectWords(parsed.subjects, SubjectWording.CHIP)
    val whenText = whenWords(scope.period, parsed.weekdayFilter)

    val headline = if (transactions.isNotEmpty()) {
        "${countOf(transactions.size, "transaction")}$where$whenText, ${formatMoney(spent)} in total.${plusSetApart(context, scope)}"
    } else {
        "No transactions$where$whenText.${plusSetApart(context, scope)}"
    }
    val hasRefundInIt = transactions.any { transaction -> wantedSpending(transaction, parsed.subjects) < 0 }
    val evidence = spendingEvidence(context, scope, transactions)
    return AskAnswered(
        intent = context.intent,
        headline = headline,
        understood = understoodList(AskIntent.SHOW.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter),
        note = notesFor(context, scope, if (hasRefundInIt) listOf("The total has refunds taken off.") else emptyList()),
        transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
    )
}

/* ---------- count: "how many times did I go to Uber?" ---------- */

private fun answerCount(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    val purchases = purchasesAmong(transactions, parsed.subjects)
    val where = subjectWords(parsed.subjects, SubjectWording.CHIP)
    val whenText = whenWords(scope.period, parsed.weekdayFilter)

    val headline = if (purchases.isNotEmpty()) {
        "You made ${countOf(purchases.size, "purchase")}$where$whenText."
    } else {
        "You made no purchases$where$whenText."
    }

    val rows = mutableListOf<AskRow>()
    if (purchases.isNotEmpty()) {
        var spentInTotal = 0.0
        for (purchase in purchases) spentInTotal += purchase.amount
        rows.add(AskRow("Spent in total", formatMoney(spentInTotal)))
        if (purchases.size > 1) {
            val dates = purchases.map { purchase -> purchase.transaction.date }.sorted()
            val daysBetween = ChronoUnit.DAYS.between(dates.first(), dates.last()).toDouble()
            val gap = roundToTenth(daysBetween / (purchases.size - 1))
            rows.add(AskRow("Average gap between purchases", "${oneDecimalText(gap)} ${pluralForNumber(gap, "day")}"))
        }
    }
    val evidence = spendingEvidence(context, scope, transactions)
    return AskAnswered(
        intent = context.intent,
        headline = headline,
        rows = rows,
        understood = understoodList(AskIntent.COUNT.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter),
        note = notesFor(context, scope, listOf("Refunds aren’t counted as purchases.")),
        transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
    )
}

/* ---------- average: "average spend on groceries per week" ---------- */

/** The calendar months that touch a range of days, oldest first. */
private fun monthsTouching(from: LocalDate, to: LocalDate): List<YearMonth> {
    val months = mutableListOf<YearMonth>()
    var month = YearMonth.from(from)
    while (month <= YearMonth.from(to)) {
        months.add(month)
        month = month.plusMonths(1)
    }
    return months
}

/** How many days in a range pass the weekday filter. */
private fun countDays(from: LocalDate, to: LocalDate, weekdayFilter: WeekdayFilter?): Int {
    var count = 0
    var day = from
    while (day <= to) {
        if (passesWeekdays(day, weekdayFilter)) count++
        day = day.plusDays(1)
    }
    return count
}

private fun answerAverage(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val where = subjectWords(parsed.subjects)
    val whenText = whenWords(scope.period, parsed.weekdayFilter)

    // "Typical purchase at X": the middle value and the plain average of the purchases.
    if (parsed.options.perPurchase) {
        val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
        val purchases = purchasesAmong(transactions, parsed.subjects)
        val understood = understoodList(AskIntent.AVERAGE.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter, listOf("per purchase"))
        if (purchases.isEmpty()) {
            return AskAnswered(
                intent = context.intent, headline = "There were no purchases$where$whenText, so there is no typical one.",
                understood = understood, note = notesFor(context, scope),
            )
        }
        val amounts = purchases.map { purchase -> purchase.amount }
        var amountsAdded = 0.0
        for (amount in amounts) amountsAdded += amount
        val mean = roundToCents(amountsAdded / amounts.size)
        val middle = roundToCents(median(amounts))
        val evidence = spendingEvidence(context, scope, transactions)
        return AskAnswered(
            intent = context.intent,
            headline = "Your average purchase$where$whenText is ${formatMoney(mean)}, and the median is ${formatMoney(middle)} (half of them cost less), across ${countOf(purchases.size, "purchase")}.",
            rows = listOf(
                AskRow("Average purchase", formatMoney(mean)),
                AskRow("Median purchase", formatMoney(middle)),
                AskRow("Purchases", purchases.size.toString()),
            ),
            understood = understood,
            note = notesFor(context, scope, listOf("Refunds aren’t counted as purchases.")),
            transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
        )
    }

    val unit = parsed.options.perUnit ?: error("An average asks per purchase or per unit of time.")

    if (unit == AskUnit.MONTH || unit == AskUnit.YEAR) return averagePerWholeMonths(context, scope, unit)

    // Per day or per week: the total over the days with data, divided by the days (or weeks) they make.
    // A weekday filter only narrows WHAT is added up. A week is still a week, so "per week on weekends" divides
    // by every calendar day in the range; only a per-day figure divides by just the days that pass the filter.
    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    val spent = totalSpending(database, transactions, parsed.subjects)
    val dayCount = countDays(scope.from, scope.to, parsed.weekdayFilter)
    if (dayCount == 0) return AskNoData("There are no matching days in that period to average over.")

    val calendarDayCount = (ChronoUnit.DAYS.between(scope.from, scope.to) + 1).toInt()
    val weeks = roundToTenth(calendarDayCount.toDouble() / MOST_DAYS_IN_A_WEEK)
    val divisor = if (unit == AskUnit.WEEK) calendarDayCount.toDouble() / MOST_DAYS_IN_A_WEEK else dayCount.toDouble()
    val average = roundToCents(spent / divisor)
    val over = if (unit == AskUnit.WEEK) {
        "${oneDecimalText(weeks)} ${pluralForNumber(weeks, "week")} (${countOf(calendarDayCount, "day")}, ${rangeInWords(scope.from, scope.to)})"
    } else {
        "${countOf(dayCount, "day")} (${rangeInWords(scope.from, scope.to)})"
    }
    val filterNote = if (unit == AskUnit.WEEK && parsed.weekdayFilter != null) {
        listOf("Only ${parsed.weekdayFilter.only.replace(" only", "")} spending is added up, and it is spread over every week in the period.")
    } else {
        emptyList()
    }

    val evidence = spendingEvidence(context, scope, transactions)
    return AskAnswered(
        intent = context.intent,
        headline = "You spend about ${formatMoney(average)} a ${unit.word}$where$whenText, averaged over $over.${plusSetApart(context, scope)}",
        rows = listOf(
            AskRow("Spent in total", formatMoney(spent)),
            AskRow(
                if (unit == AskUnit.WEEK) "Weeks averaged over" else "Days averaged over",
                if (unit == AskUnit.WEEK) oneDecimalText(weeks) else dayCount.toString(),
            ),
        ),
        understood = understoodList(AskIntent.AVERAGE.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter, listOf("per ${unit.word}")),
        note = notesFor(context, scope, filterNote),
        transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
    )
}

/**
 * Per month (or per year): only whole months count. A month the history only partly covers, or that is
 * still under way, would pull the average down, so it's left out, and the note says which and why.
 */
private fun averagePerWholeMonths(context: AnswerContext, scope: UsableScope, unit: AskUnit): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val historyStart = context.historyStart
    val today = context.today
    val period = scope.period

    val touching = monthsTouching(scope.from, scope.to)
    val whole = mutableListOf<YearMonth>()
    val leftOut = mutableListOf<String>()
    for (month in touching) {
        val firstDay = month.atDay(1)
        val lastDay = month.atEndOfMonth()
        val insidePeriod = firstDay >= period.from && lastDay <= period.to
        val fullyKnown = firstDay >= historyStart && lastDay <= today
        if (insidePeriod && fullyKnown) whole.add(month)
        else if (lastDay > today) leftOut.add("${formatMonthAndYear(month)} (still under way)")
        else if (firstDay < historyStart) leftOut.add("${formatMonthAndYear(month)} (your history starts partway through it)")
        else leftOut.add("${formatMonthAndYear(month)} (the period cuts it short)")
    }

    if (whole.isEmpty()) {
        val leftOutText = if (leftOut.isNotEmpty()) " Left out: ${joinWithAnd(leftOut)}." else ""
        return AskNoData("There is no complete month in that period yet, so a monthly average would be a guess.$leftOutText")
    }

    val rangeFrom = whole.first().atDay(1)
    val rangeTo = whole.last().atEndOfMonth()
    val transactions = spendingTransactionsIn(database, rangeFrom, rangeTo, parsed.subjects, parsed.weekdayFilter)
        .filter { transaction -> transaction.month in whole }
    val spent = totalSpending(database, transactions, parsed.subjects)

    val monthsPerUnit = if (unit == AskUnit.YEAR) 12 else 1
    val average = roundToCents((spent / whole.size) * monthsPerUnit)
    val where = subjectWords(parsed.subjects)
    val whenText = whenWords(period, parsed.weekdayFilter)
    val monthNames = if (whole.size > 3) {
        "${formatMonthAndYear(whole.first())} to ${formatMonthAndYear(whole.last())}"
    } else {
        joinWithAnd(whole.map { month -> formatMonthAndYear(month) })
    }

    val notes = mutableListOf<String>()
    if (leftOut.isNotEmpty()) notes.add("Whole months only. Left out: ${joinWithAnd(leftOut)}.")
    if (period.isAllTime) notes.add(allTimeNote(historyStart))
    if (unit == AskUnit.YEAR) notes.add("A yearly figure here is the monthly average times 12.")

    val evidence = spendingEvidence(context, scope, transactions, rangeFrom, rangeTo)
    return AskAnswered(
        intent = context.intent,
        headline = "You spend about ${formatMoney(average)} a ${unit.word}$where$whenText, averaged over ${countOf(whole.size, "whole month")} ($monthNames).${plusSetApart(context, rangeFrom, rangeTo)}",
        rows = listOf(
            AskRow("Spent in those months", formatMoney(spent)),
            AskRow("Whole months averaged over", whole.size.toString()),
        ),
        understood = understoodList(AskIntent.AVERAGE.label, parsed.subjects, listOf(period), parsed.weekdayFilter, listOf("per ${unit.word}", "whole months only")),
        note = notes.joinToString(" "),
        transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
    )
}

/* ---------- biggest: "biggest purchase this year" ---------- */

private fun answerBiggest(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    // Biggest first; among equal amounts the later one in the day comes first. Purchases that are the same in both
    // (same amount, same date and time) end up in the opposite order to the one they were found in: the website's
    // sort puts the later of two such purchases first, so the same is done here (that is the last, descending, test).
    val purchases = purchasesAmong(transactions, parsed.subjects).withIndex()
        .sortedWith(
            compareByDescending<IndexedValue<Purchase>> { entry -> entry.value.amount }
                .thenByDescending { entry -> entry.value.transaction.sortKey }
                .thenByDescending { entry -> entry.index },
        )
        .map { entry -> entry.value }
    val where = subjectWords(parsed.subjects, SubjectWording.CHIP)
    val whenText = whenWords(scope.period, parsed.weekdayFilter)
    val understood = understoodList(AskIntent.BIGGEST.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter)

    if (purchases.isEmpty()) {
        return AskAnswered(intent = context.intent, headline = "There were no purchases$where$whenText.", understood = understood, note = notesFor(context, scope))
    }

    val shown = purchases.take(BIGGEST_PURCHASES_LISTED)
    val top = shown[0]
    val merchantIsKnown = onlyMerchants(parsed.subjects)
    return AskAnswered(
        intent = context.intent,
        headline = "Your biggest purchase$where$whenText was ${formatMoney(top.amount)}${atMerchant(top.transaction, merchantIsKnown)} on ${formatDateWithYear(top.transaction.date)}.",
        rows = shown.drop(1).map { purchase ->
            val place = if (merchantIsKnown) "" else "${purchase.transaction.merchant}, "
            AskRow("$place${formatShortDate(purchase.transaction.date)}", formatMoney(purchase.amount))
        },
        understood = understood,
        note = notesFor(context, scope),
        transactionIds = shown.map { purchase -> purchase.transaction.id },
        matchCount = transactions.size,
        activityHref = spendingEvidence(context, scope, transactions).activityHref,
    )
}

/* ---------- last: "when did I last go to Uber?" ---------- */

private fun answerLast(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val today = context.today
    val scope = singleScope(context) { return it }

    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    val purchases = purchasesAmong(transactions, parsed.subjects) // newest first, like the database
    val where = subjectWords(parsed.subjects, SubjectWording.CHIP)
    val whenText = if (scope.period.isAllTime) "" else whenWords(scope.period, parsed.weekdayFilter)
    val understood = understoodList(AskIntent.LAST.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter)

    if (purchases.isEmpty()) {
        val inHistory = if (scope.period.isAllTime) " in your history" else whenText
        return AskAnswered(intent = context.intent, headline = "I can’t find a purchase$where$inHistory.", understood = understood, note = notesFor(context, scope))
    }

    val latest = purchases[0]
    val merchantIsKnown = onlyMerchants(parsed.subjects)
    val daysAgo = ChronoUnit.DAYS.between(latest.transaction.date, today)
    val ago = when (daysAgo) {
        0L -> "today"
        1L -> "yesterday"
        else -> "$daysAgo days ago"
    }
    val rows = mutableListOf<AskRow>()
    if (purchases.size > 1) {
        val before = purchases[1]
        rows.add(
            AskRow(
                "The one before",
                "${formatMoney(before.amount)}${atMerchant(before.transaction, merchantIsKnown)}, ${formatShortDate(before.transaction.date)}",
            ),
        )
    }
    return AskAnswered(
        intent = context.intent,
        headline = "Your last purchase$where$whenText was ${formatMoney(latest.amount)}${atMerchant(latest.transaction, merchantIsKnown)} on ${formatDateWithYear(latest.transaction.date)} ($ago).",
        rows = rows,
        understood = understood,
        note = notesFor(context, scope),
        transactionIds = listOf(latest.transaction.id),
        matchCount = transactions.size,
        activityHref = spendingEvidence(context, scope, transactions).activityHref,
    )
}

/* ---------- top: "where did my money go?" ---------- */

/** Spending at one merchant (or in one category), for the rows of a "top" answer. */
private class TopEntry(val label: String, val amount: Double, val href: String)

/** Spending at one merchant: the name as spelled on the first transaction seen, and its total. */
private class MerchantTotal(val merchant: String, var total: Double)

/**
 * Spending per merchant, counting only the parts of each transaction that the subjects include, so a split
 * purchase isn't counted in full under "groceries" and the shares add up to the total. Same shape as
 * spendingByMerchant: a name and a total, with the name as spelled on the first transaction seen.
 */
private fun merchantTotalsForSubjects(transactions: List<Transaction>, subjects: List<AskSubject>): List<MerchantTotal> {
    val byMerchant = LinkedHashMap<String, MerchantTotal>()
    for (transaction in transactions) {
        val key = merchantKey(transaction.merchant)
        val entry = byMerchant.getOrPut(key) { MerchantTotal(transaction.merchant, 0.0) }
        entry.total += wantedSpending(transaction, subjects)
    }
    return byMerchant.values.map { entry -> MerchantTotal(entry.merchant, roundToCents(entry.total)) }
}

private fun answerTop(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = spendingTransactionsIn(database, scope.from, scope.to, parsed.subjects, parsed.weekdayFilter)
    val total = totalSpending(database, transactions, parsed.subjects)
    val kind = parsed.options.topKind ?: TopKind.CATEGORIES
    val rowCount = parsed.options.topCount?.takeIf { count -> count != 0 } ?: DEFAULT_TOP_ROWS
    val where = subjectWords(parsed.subjects, SubjectWording.CHIP)
    val whenText = whenWords(scope.period, parsed.weekdayFilter)
    val understood = understoodList(
        AskIntent.TOP.label, parsed.subjects, listOf(scope.period), parsed.weekdayFilter,
        listOf(if (kind == TopKind.MERCHANTS) "by merchant" else "by category"),
    )

    // One line per merchant or per category, biggest first. Only those with money left after refunds.
    val entries: List<TopEntry>
    if (kind == TopKind.MERCHANTS) {
        val merchants = if (parsed.subjects.isNotEmpty()) {
            merchantTotalsForSubjects(transactions, parsed.subjects)
        } else {
            spendingByMerchant(database, transactions).map { merchant -> MerchantTotal(merchant.merchant, merchant.total) }
        }
        entries = merchants
            .filter { merchant -> merchant.total > 0 }
            .map { merchant -> TopEntry(merchant.merchant, merchant.total, merchantHref(merchant.merchant)) }
            .sortedByDescending { entry -> entry.amount }
    } else {
        val byCategory = LinkedHashMap<String, Double>()
        for (transaction in transactions) {
            for (part in transaction.parts) {
                if (!isAskedSpending(transaction, part, parsed.subjects) || !partIsWanted(transaction, part, parsed.subjects)) continue
                byCategory[part.category] = (byCategory[part.category] ?: 0.0) + -part.amount
            }
        }
        entries = byCategory.entries
            .map { (category, amount) -> TopEntry(category, roundToCents(amount), categoryActivityHref(category, scope.from, scope.to)) }
            .filter { entry -> entry.amount > 0 }
            .sortedByDescending { entry -> entry.amount }
    }

    if (entries.isEmpty()) {
        return AskAnswered(intent = context.intent, headline = "There was no spending$where$whenText.", understood = understood, note = notesFor(context, scope))
    }

    val leader = entries[0]
    val share = if (total > 0) Math.round((leader.amount / total) * 100) else 0L
    val preposition = if (kind == TopKind.MERCHANTS) "at" else "on"
    val verb = if (scope.underWay) "You’ve spent" else "You spent"
    val rows = entries.take(rowCount).map { entry ->
        val value = if (total > 0) "${formatMoney(entry.amount)} · ${Math.round((entry.amount / total) * 100)}%" else formatMoney(entry.amount)
        AskRow(entry.label, value, entry.href)
    }
    val showingNote = if (entries.size > rowCount) " Showing the top $rowCount of ${entries.size}." else ""
    val extraNote = if (parsed.options.topKind != null) "" else " Ask for “top merchants” to see places instead."
    val evidence = spendingEvidence(context, scope, transactions)
    return AskAnswered(
        intent = context.intent,
        headline = "$verb the most $preposition ${leader.label}$where${soFar(scope)}$whenText: ${formatMoney(leader.amount)}, $share% of the ${formatMoney(total)} in all.${plusSetApart(context, scope)}",
        rows = rows,
        understood = understood,
        note = trimLikeJavaScript("${notesFor(context, scope)}$showingNote$extraNote"),
        transactionIds = evidence.transactionIds, matchCount = evidence.matchCount, activityHref = evidence.activityHref,
    )
}

/* ---------- compare ---------- */

/** How one sum differs from another: the words, the change in dollars (0 when it is less than half a cent) and its direction. */
private class DifferenceWords(val text: String, val change: Double)

/** How a sum differs from another, in words: "$30.00 less (25% lower)". */
private fun differenceWords(first: Double, second: Double): DifferenceWords {
    val change = roundToCents(second - first)
    if (abs(change) < 0.005) return DifferenceWords("the same amount", 0.0)
    val percent = percentChange(first, change)
    val direction = if (change > 0) "more" else "less"
    val percentText = if (percent == null) "" else " (${abs(percent)}% ${if (change > 0) "higher" else "lower"})"
    return DifferenceWords("${formatMoney(abs(change))} $direction$percentText", change)
}

/** One side of a comparison: a period (or a subject) with what was spent in it. */
private class CompareSide(
    val scope: UsableScope,
    val subjects: List<AskSubject>,
    val name: String,
    val phrase: String,
) {
    var transactions: List<Transaction> = emptyList()
    var spent: Double = 0.0
}

private const val NOTHING_TO_COMPARE = "To compare, give me two periods (“March vs April”) or two things (“coffee vs dining out this year”)."

private fun answerCompare(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val historyStart = context.historyStart
    val today = context.today

    // Two periods ("March vs April"), or two subjects over one period ("coffee vs dining out this year").
    val comparingPeriods = parsed.periods.size == 2
    val periods = if (comparingPeriods) parsed.periods else listOf(parsed.periods.firstOrNull() ?: allTimePeriod(historyStart, today))
    val scopes = periods.map { period -> scopeOf(period, historyStart, today) }
    val outside = scopes.firstOrNull { scope -> scope is UnusableScope }
    if (outside is UnusableScope) return noDataAnswer(outside, historyStart, today)
    val usableScopes = scopes.map { scope -> scope as UsableScope }

    val sides = if (comparingPeriods) {
        usableScopes.map { scope -> CompareSide(scope, parsed.subjects, scope.period.noun, "${scope.period.inPhrase}${soFar(scope)}") }
    } else {
        parsed.subjects.map { subject -> CompareSide(usableScopes[0], listOf(subject), subject.short, subject.onPhrase) }
    }
    if (sides.size != 2) return AskNotUnderstood(NOTHING_TO_COMPARE, emptyList())

    for (side in sides) {
        side.transactions = spendingTransactionsIn(database, side.scope.from, side.scope.to, side.subjects, parsed.weekdayFilter)
        side.spent = totalSpending(database, side.transactions, side.subjects)
    }
    val first = sides[0]
    val second = sides[1]
    val difference = differenceWords(first.spent, second.spent)

    val days = if (parsed.weekdayFilter != null) " (${parsed.weekdayFilter.only})" else ""
    val where = if (comparingPeriods) subjectWords(parsed.subjects) else ""
    val periodWords = if (comparingPeriods) "" else " ${periods[0].inPhrase}${soFar(usableScopes[0])}"
    fun percentOf(base: Double, change: Double): String {
        val percent = percentChange(base, change) ?: return ""
        return ", ${abs(percent)}% ${if (change > 0) "higher" else "lower"}"
    }

    val whichWay = parsed.options.whichWay
    var headline: String
    if (whichWay != null && difference.change == 0.0) {
        headline = "You spent the same on both: ${formatMoney(first.spent)}$where$periodWords$days."
    } else if (whichWay != null) {
        // The straight answer to "did I spend more on X or Y": the side that wins, then the other for comparison.
        val winner = if ((whichWay == WhichWay.MORE) == (second.spent > first.spent)) second else first
        val other = if (winner === first) second else first
        val gap = roundToCents(abs(second.spent - first.spent))
        val change = roundToCents(winner.spent - other.spent)
        headline = "You spent ${whichWay.word} ${winner.phrase}$where: ${formatMoney(winner.spent)}, against ${formatMoney(other.spent)} ${other.phrase}$periodWords$days (${formatMoney(gap)} ${if (change > 0) "more" else "less"}${percentOf(other.spent, change)})."
    } else if (difference.change == 0.0) {
        headline = "You spent ${formatMoney(first.spent)}$where ${first.phrase} and the same ${second.phrase}$periodWords$days."
    } else {
        headline = "You spent ${formatMoney(first.spent)}$where ${first.phrase} and ${formatMoney(second.spent)} ${second.phrase}$periodWords$days: ${difference.text} ${second.phrase} than ${first.phrase}."
    }

    if (comparingPeriods) headline += plusSetApartInBoth(context, first, second)

    var firstRow = AskRow(capitalize(first.name), formatMoney(first.spent))
    var secondRow = AskRow(capitalize(second.name), formatMoney(second.spent))
    val differenceValue = if (difference.change == 0.0) "None" else "${if (difference.change > 0) "+" else "−"}${formatMoney(abs(difference.change))}"
    val differenceRow = AskRow("Difference", differenceValue)

    // For two whole months or semesters (or one of each) the Compare page shows everything side by side,
    // so the rows link to it, with each period written the way Compare's address bar takes it.
    val compareTexts = if (comparingPeriods) periods.map { period -> period.month?.toString() ?: period.semester } else emptyList()
    val notes = mutableListOf<String>()
    if (compareTexts.size == 2 && compareTexts.all { text -> text != null }) {
        val href = compareHref(compareTexts[0]!!, compareTexts[1]!!)
        firstRow = firstRow.copy(href = href)
        secondRow = secondRow.copy(href = href)
        // A summer isn't a semester (Semesters.kt), so two periods with a summer among them are "periods".
        val allSemesters = periods.all { period -> period.semester?.startsWith("summer-") == false }
        val kinds = when {
            periods.all { period -> period.month != null } -> "months"
            allSemesters -> "semesters"
            else -> "periods"
        }
        if (parsed.subjects.isNotEmpty()) notes.add("The Compare page shows all spending for those $kinds, not only the part you asked about.")
    }
    if (comparingPeriods) {
        for (scope in usableScopes) {
            if (scope.startsBeforeHistory) notes.add("Your history starts ${formatShortDate(historyStart)}, so ${scope.period.noun} covers ${rangeInWords(scope.from, scope.to)}.")
        }
        for (scope in usableScopes) {
            if (scope.underWay) notes.add("${capitalize(scope.period.noun)} isn’t over yet, so it covers only ${rangeInWords(scope.from, scope.to)}, and the two periods aren’t the same length.")
        }
    } else {
        if (usableScopes[0].startsBeforeHistory || usableScopes[0].underWay) notes.addAll(coverageNotes(usableScopes[0], historyStart))
        // The same transaction object on both sides (not just an equal one).
        val overlap = first.transactions.any { transaction -> second.transactions.any { other -> other === transaction } }
        if (overlap) notes.add("Some spending belongs to both, so the two overlap.")
        if (usableScopes[0].period.isAllTime) notes.add(allTimeNote(historyStart))
    }

    return AskAnswered(
        intent = context.intent,
        headline = headline,
        rows = listOf(firstRow, secondRow, differenceRow),
        understood = understoodList(
            AskIntent.COMPARE.label, if (comparingPeriods) parsed.subjects else emptyList(), periods, parsed.weekdayFilter,
            if (comparingPeriods) emptyList() else listOf("${first.name} against ${second.name}"),
        ),
        note = notes.filter { note -> note.isNotEmpty() }.joinToString(" "),
    )
}

/**
 * " Plus $389.00 one-time in March and $0.00 in April, not counted." under a comparison of two periods,
 * when either had one-time purchases (a period with none is still named, so the sentence is easy to read).
 * Housing gets the same, joined with "and": " Plus $389.00 one-time in March and $0.00 in April, and $1,200.00
 * housing in March and $1,200.00 in April, not counted."
 */
private fun plusSetApartInBoth(context: AnswerContext, first: CompareSide, second: CompareSide): String {
    val firstAmounts = setApartOfPeriod(context, first.scope.from, first.scope.to)
    val secondAmounts = setApartOfPeriod(context, second.scope.from, second.scope.to)
    // Refunds can outweigh them in a period; that period adds nothing, not a negative amount.
    fun inBoth(word: String, amountFirst: Double, amountSecond: Double): String {
        val firstAmount = maxOf(amountFirst, 0.0)
        val secondAmount = maxOf(amountSecond, 0.0)
        if (firstAmount < 0.004 && secondAmount < 0.004) return ""
        return "${formatMoney(firstAmount)} $word ${first.phrase} and ${formatMoney(secondAmount)} ${second.phrase}"
    }
    val parts = listOf(
        inBoth("one-time", firstAmounts.oneTime, secondAmounts.oneTime),
        inBoth("housing", firstAmounts.housing, secondAmounts.housing),
    ).filter { part -> part.isNotEmpty() }
    return if (parts.isEmpty()) "" else " Plus ${parts.joinToString(", and ")}, not counted."
}

/* ---------- money in, invested, saved ---------- */

/**
 * Puts the period at the front of a money-in sentence, which avoids "came in in March":
 *   "In March 2026, $1,000.00 came in."   "So far this month, $1,000.00 has come in."
 */
private fun moneyInSentence(scope: UsableScope, pastSentence: String, underWaySentence: String): String {
    val whenText = scope.period.inPhrase
    if (scope.underWay) return "So far $whenText, $underWaySentence."
    return "${capitalize(whenText)}, $pastSentence."
}

private fun answerMoneyIn(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = database.transactions.filter { transaction -> transaction.date >= scope.from && transaction.date <= scope.to }
    val totals = summarizeTransactions(database, transactions)
    val understood = understoodList(AskIntent.MONEY_IN.label, parsed.subjects, listOf(scope.period), null)

    // Narrowed to a category (Family Support, Interest...): add up only those.
    if (parsed.subjects.isNotEmpty()) {
        val names = LinkedHashSet<String>()
        for (subject in parsed.subjects) names.addAll(subject.categoryNames)
        var amountAdded = 0.0
        for (name in names) amountAdded += totals.moneyInByCategory[name] ?: 0.0
        val amount = roundToCents(amountAdded)
        val matching = transactions.filter { transaction ->
            transaction.parts.any { part -> part.category in names && (part.kind == Kind.FAMILY || part.kind == Kind.INCOME) }
        }
        val ids = matching.map { transaction -> transaction.id }
        val chips = subjectWords(parsed.subjects, SubjectWording.CHIP)
        return AskAnswered(
            intent = context.intent,
            headline = moneyInSentence(scope, "${formatMoney(amount)} came in$chips", "${formatMoney(amount)} has come in$chips"),
            understood = understood,
            note = notesFor(context, scope),
            transactionIds = ids,
            matchCount = matching.size,
            activityHref = buildActivityHref(parsed.subjects, scope.from, scope.to, null, listOf("type:in", ""), ids, database),
        )
    }

    val matching = transactions.filter { transaction -> transaction.parts.any { part -> part.kind == Kind.FAMILY || part.kind == Kind.INCOME } }
    val ids = matching.map { transaction -> transaction.id }
    val otherIncome = roundToCents(totals.moneyIn - totals.familySupport)
    return AskAnswered(
        intent = context.intent,
        headline = moneyInSentence(scope, "${formatMoney(totals.moneyIn)} came in", "${formatMoney(totals.moneyIn)} has come in"),
        rows = listOf(
            AskRow("Family Support", formatMoney(totals.familySupport)),
            AskRow("Other money in", formatMoney(otherIncome)),
        ),
        understood = understood,
        note = notesFor(context, scope, listOf("Money in is family support and income. Transfers between your accounts, tuition passed through and refunds aren’t counted.")),
        transactionIds = ids,
        matchCount = matching.size,
        activityHref = buildActivityHref(emptyList(), scope.from, scope.to, null, listOf("type:in"), ids, database),
    )
}

private fun answerInvested(context: AnswerContext): AskAnswer {
    val database = context.database
    val scope = singleScope(context) { return it }

    val transactions = database.transactions.filter { transaction -> transaction.date >= scope.from && transaction.date <= scope.to }
    val invested = summarizeTransactions(database, transactions).invested
    val matching = transactions.filter { transaction -> transaction.parts.any { part -> part.kind == Kind.INVEST } }
    val ids = matching.map { transaction -> transaction.id }
    val whenText = whenWords(scope.period, null)

    val headline = if (invested == 0.0 && matching.isEmpty()) {
        "You didn’t move any money to investments$whenText."
    } else {
        "${if (scope.underWay) "You’ve moved" else "You moved"} ${formatMoney(invested)} to investments${soFar(scope)}$whenText."
    }
    return AskAnswered(
        intent = context.intent,
        headline = headline,
        understood = understoodList(AskIntent.INVESTED.label, emptyList(), listOf(scope.period), null),
        note = notesFor(context, scope, listOf("Money moved to investments isn’t counted as spending.")),
        transactionIds = ids,
        matchCount = matching.size,
        activityHref = buildActivityHref(emptyList(), scope.from, scope.to, null, listOf("type:invest"), ids, database),
    )
}

private fun answerSaved(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val scope = singleScope(context) { return it }

    val transactions = database.transactions.filter { transaction -> transaction.date >= scope.from && transaction.date <= scope.to }
    val totals = summarizeTransactions(database, transactions)
    val whenText = whenWords(scope.period, null)

    val left = formatMoney(abs(totals.net))
    // "Went out" is everything: one-time purchases and housing are money out too, so the sum adds up.
    val wentOut = formatMoney(totals.spent + totals.oneTime + totals.housing)
    val headline = if (parsed.options.yesNo) {
        if (totals.net < 0) {
            "Yes. You spent $left more than came in$whenText."
        } else {
            "No. ${formatMoney(totals.moneyIn)} came in and $wentOut went out$whenText, so $left was left over."
        }
    } else if (totals.net >= 0) {
        "${if (scope.underWay) "You’re" else "You were"} $left ahead${soFar(scope)}$whenText: ${formatMoney(totals.moneyIn)} came in and $wentOut went out."
    } else {
        "You spent $left more than came in${soFar(scope)}$whenText: ${formatMoney(totals.moneyIn)} came in and $wentOut went out."
    }

    val oneTimeRows = if (totals.oneTime > 0.004) arrayOf(AskRow("One-time", formatMoney(totals.oneTime))) else emptyArray()
    val housingRows = if (totals.housing > 0.004) arrayOf(AskRow("Housing", formatMoney(totals.housing))) else emptyArray()

    return AskAnswered(
        intent = context.intent,
        headline = headline,
        rows = listOf(
            AskRow("Money in", formatMoney(totals.moneyIn)),
            AskRow("Spending", formatMoney(totals.spent)),
            *oneTimeRows,
            *housingRows,
            AskRow(if (totals.net >= 0) "Left over" else "Short by", left),
        ),
        understood = understoodList(AskIntent.SAVED.label, emptyList(), listOf(scope.period), null),
        note = notesFor(context, scope, listOf(savedNote(totals))),
    )
}

/** The explanation under a "saved / left over" answer. One-time purchases and housing are in it, and it says so. */
private fun savedNote(totals: Totals): String {
    val setApartSentence = when {
        totals.oneTime > 0.004 && totals.housing > 0.004 -> " One-time purchases and housing count here too."
        totals.oneTime > 0.004 -> " One-time purchases count here too."
        totals.housing > 0.004 -> " Housing counts here too."
        else -> ""
    }
    return "“Saved” here means money in minus spending.$setApartSentence Tuition passed through, transfers between your accounts and money moved to investments aren’t counted either way."
}

/* ---------- spendable, subscriptions, budget ---------- */

private fun answerSpendable(database: Database): AskAnswer {
    val money = spendableMoney(database)
    return AskAnswered(
        intent = AskIntent.SPENDABLE,
        headline = "You can spend about ${formatMoney(money.spendable)} and still pay every card off in full.",
        rows = listOf(
            AskRow("Cash in your bank accounts", formatMoney(money.cash), "/spendable"),
            AskRow("Owed on your cards", formatMoney(money.owed), "/spendable"),
        ),
        understood = listOf(AskIntent.SPENDABLE.label, "right now"),
        note = "Spendable is the cash in your bank accounts minus what your cards owe. It’s as of your last sync.",
    )
}

private fun answerSubscriptions(database: Database, today: LocalDate): AskAnswer {
    val recurring = findRecurring(database, today)
    val active = recurring.filter { item -> !item.isLapsed }
    val lapsed = recurring.size - active.size
    val understood = listOf(AskIntent.SUBSCRIPTIONS.label, "across all your history")

    if (active.isEmpty()) {
        return AskAnswered(
            intent = AskIntent.SUBSCRIPTIONS,
            headline = "I haven’t found any subscriptions or regular bills in your history yet.",
            understood = understood,
            note = "They show up once a charge has come back on a schedule a couple of times.",
        )
    }

    var monthlyAdded = 0.0
    var yearlyAdded = 0.0
    for (item in active) {
        monthlyAdded += item.monthlyCost
        yearlyAdded += item.yearlyCost
    }
    val perMonth = roundToCents(monthlyAdded)
    val perYear = roundToCents(yearlyAdded)
    val rows = active.take(SUBSCRIPTION_ROWS_LISTED).map { item ->
        AskRow(item.merchant, "${formatMoney(item.typicalAmount)} ${item.cadence}", merchantHref(item.merchant))
    }
    val notes = mutableListOf("Found from charges that keep coming back at a steady rhythm, so a brand-new subscription may be missing.")
    if (lapsed > 0) notes.add("Not counting ${countOf(lapsed, "charge")} that ${if (lapsed == 1) "has" else "have"} probably been cancelled.")
    if (active.size > SUBSCRIPTION_ROWS_LISTED) notes.add("Showing the biggest $SUBSCRIPTION_ROWS_LISTED of ${active.size}.")

    val kindOfCharge = if (active.size == 1) "subscription or regular bill" else "subscriptions or regular bills"
    return AskAnswered(
        intent = AskIntent.SUBSCRIPTIONS,
        headline = "You have ${active.size} $kindOfCharge, about ${formatMoney(perMonth)} a month or ${formatMoney(perYear)} a year.",
        rows = rows,
        understood = understood,
        note = notes.joinToString(" "),
    )
}

/** How a budget's status reads in a row: "over budget", "close to the limit"... */
private fun statusInWords(status: BudgetStatus): String = when (status) {
    BudgetStatus.OVER -> "over budget"
    BudgetStatus.HEADING_OVER -> "heading over"
    BudgetStatus.CLOSE -> "close to the limit"
    BudgetStatus.FINE -> "within budget"
}

private fun answerBudget(context: AnswerContext): AskAnswer {
    val database = context.database
    val parsed = context.parsed
    val budgets = context.budgets
    val today = context.today
    val period = parsed.periods.firstOrNull()
    if (period != null && period.month == null) {
        return AskNotUnderstood("Budgets are monthly, so ask about one month, like “this month” or “in September”.", emptyList())
    }
    val month = period?.month ?: YearMonth.from(today)
    val monthLabel = period?.inPhrase ?: "this month"
    val understood = listOf(AskIntent.BUDGET.label) + parsed.subjects.map { subject -> subject.chip } + "for ${webMonthAndYear(month)}"

    val hasTotal = (budgets?.total ?: 0.0) > 0
    val hasCategory = budgets?.categories?.values?.any { limit -> limit > 0 } ?: false
    if (budgets == null || (!hasTotal && !hasCategory)) {
        return AskAnswered(
            intent = context.intent,
            headline = "You haven’t set any budgets yet, so there’s nothing to check against.",
            understood = understood,
            note = "Set a monthly limit from the Budgets card on Overview.",
        )
    }

    val progress = budgetProgress(database, budgets, month, today)
    fun describeRow(row: BudgetRow): String {
        return "${formatMoney(row.spent)} of ${formatMoney(row.limit)}, ${statusInWords(row.status)}"
    }
    val dayNote = if (progress.isCurrentMonth) "Day ${progress.dayOfMonth} of ${progress.daysInMonth}." else ""

    if (parsed.subjects.isNotEmpty()) {
        val name = (parsed.subjects[0] as CategorySubject).name
        val row = progress.categories.firstOrNull { candidate -> candidate.name == name }
            ?: return AskAnswered(
                intent = context.intent, headline = "You haven’t set a budget for $name.", understood = understood,
                note = "Set one from the Budgets card on Overview.",
            )
        val projected = row.projected
        val pace = if (projected == null) "" else ", and you’re on pace for ${formatMoney(projected)}"
        val subjectVerdict = if (parsed.options.yesNo) (if (row.left < 0) "Yes. " else "No. ") else ""
        val sentence = if (row.left < 0) {
            "You’re ${formatMoney(-row.left)} over your $name budget $monthLabel: ${formatMoney(row.spent)} of ${formatMoney(row.limit)}."
        } else {
            "You’ve spent ${formatMoney(row.spent)} of your ${formatMoney(row.limit)} $name budget $monthLabel, with ${formatMoney(row.left)} left$pace."
        }
        return AskAnswered(intent = context.intent, headline = subjectVerdict + sentence, understood = understood, note = dayNote)
    }

    val rows = listOfNotNull(progress.total) + progress.categories
    val over = rows.filter { row -> row.status == BudgetStatus.OVER }
    val verdict = if (parsed.options.yesNo) (if (over.isNotEmpty()) "Yes. " else "No. ") else ""
    // Categories that are over, said by name and amount: "Groceries is $12.00 over".
    val overCategories = progress.categories.filter { row -> row.status == BudgetStatus.OVER }
    val categoriesOverWords = if (overCategories.isNotEmpty()) {
        joinWithAnd(overCategories.map { row -> "${row.name} ${if (overCategories.size == 1) "is" else "are"} ${formatMoney(-row.left)} over" })
    } else {
        ""
    }
    val total = progress.total
    val headline: String
    if (total != null) {
        val totalIsOver = total.left < 0
        headline = if (totalIsOver) {
            "You’re ${formatMoney(-total.left)} over your ${formatMoney(total.limit)} budget $monthLabel${if (categoriesOverWords.isNotEmpty()) ", and $categoriesOverWords" else ""}."
        } else if (categoriesOverWords.isNotEmpty()) {
            // The total is fine but a category is not: say both, so "Yes." isn't followed by a sentence that sounds like "No."
            "Your overall budget is fine, but $categoriesOverWords $monthLabel."
        } else {
            "You’ve spent ${formatMoney(total.spent)} of your ${formatMoney(total.limit)} budget $monthLabel, with ${formatMoney(total.left)} left."
        }
    } else {
        headline = if (over.isNotEmpty()) {
            "You’re over budget on ${joinWithAnd(over.map { row -> row.name })} $monthLabel."
        } else {
            "You’re within all ${countOf(rows.size, "budget")} $monthLabel."
        }
    }
    return AskAnswered(
        intent = context.intent,
        headline = "$verdict$headline",
        rows = rows.map { row -> AskRow(row.name, describeRow(row)) },
        understood = understood,
        note = dayNote,
    )
}
