// Year in review: the numbers behind the Year page and the PDF's yearly report. Everything about one
// calendar year of spending: the totals, month by month, the top categories and places, the biggest
// purchase, the busiest weekday, the subscriptions and how the year compares with the one before.
//
// The data often covers only part of a year. It may start in July, and the current year is still under
// way. So every result says which days it covers (coveredFrom to coveredTo) and whether the year is
// complete, and the averages are worked out over the days covered, never over a full 365.
//
// "Today" is the day the numbers are worked out for (the website's referenceDate(database)), so the
// demo's made-up October works too. The same as public/js/finance/year.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** How many categories the "top categories" list holds. */
private const val TOP_CATEGORY_COUNT = 8

/** How many places the "top merchants" list holds. */
private const val TOP_MERCHANT_COUNT = 10

/**
 * A category or place has to have more than this many dollars to be listed (half a cent: floating-point
 * dust from refunds that cancel a purchase out must not show up as a row).
 */
private const val SMALLEST_LISTED_AMOUNT = 0.004

/**
 * A recurring charge only "started this year" when we saw at least this many days of history before
 * its first charge. Without that, a bill that began before the data did would look like a new one.
 */
private const val HISTORY_NEEDED_TO_CALL_IT_NEW_DAYS = 35

/** A place has to be visited at least this often to make it into a fun fact ("You went there 2 times" isn't news). */
private const val FEWEST_VISITS_FOR_A_FACT = 3

/** The weekdays patterns.js names with three letters, written out in full for a sentence. */
private val WEEKDAY_FULL_NAMES: Map<String, String> = mapOf(
    "Mon" to "Monday",
    "Tue" to "Tuesday",
    "Wed" to "Wednesday",
    "Thu" to "Thursday",
    "Fri" to "Friday",
    "Sat" to "Saturday",
    "Sun" to "Sunday",
)

/* -------------------------------------------------------------------------- */
/* What a year in review holds                                                */
/* -------------------------------------------------------------------------- */

/** One month of the year: what was spent, what was bought one-time, housing, and what came in. A month with nothing in it is a row of zeros. */
data class YearMonthRow(
    val month: YearMonth,
    val spent: Double,
    val oneTime: Double,
    val housing: Double,
    val moneyIn: Double,
    /** False for a month the data started in the middle of, or that isn't over yet. */
    val isFull: Boolean,
)

/** One one-time purchase (not a refund of one) for the year's "One-time" section. */
data class YearOneTimePurchase(
    val id: String,
    val date: LocalDate,
    val merchant: String,
    val amount: Double,
    /** The spending category it came from, or empty. */
    val wasCategory: String,
)

/** One of the categories you spent the most on. */
data class YearCategory(
    val category: String,
    val group: String,
    val amount: Double,
    /** Its share of all spending, 0..1. */
    val share: Double,
)

/** One of the places you spent the most at. */
data class YearMerchant(
    val key: String,
    val merchant: String,
    /** Spent there, net of refunds. */
    val total: Double,
    /** How many purchases (refunds are not visits). */
    val visits: Int,
    val category: String,
    val group: String,
)

/** The place you went to most often. */
data class MostVisitedPlace(
    val key: String,
    val merchant: String,
    val visits: Int,
    /** Spent there, net of refunds: the same number the top places list shows. */
    val total: Double,
)

/** The weekday you spend the most on, counting an average Monday, Tuesday... */
data class BusiestWeekday(
    /** "Fri" */
    val weekday: String,
    /** "Friday" */
    val name: String,
    val averagePerDay: Double,
    val total: Double,
)

/** One recurring charge that was charged during the year. */
data class YearSubscription(
    val key: String,
    val merchant: String,
    /** 'weekly', 'every 2 weeks', 'monthly' or 'yearly'. */
    val cadence: String,
    val yearlyCost: Double,
    /** What it charged during this year. */
    val paidInYear: Double,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    /** True when its first charge was this year (and not just the first the data happens to show). */
    val startedInYear: Boolean,
    /** True when it seems to have stopped (probably cancelled). */
    val isLapsed: Boolean,
)

/**
 * The recurring charges (finance/Recurring.kt) that were charged during the year, as judged on the
 * last day covered, so a past year shows what was going on then.
 */
data class YearSubscriptions(
    /** Every one charged during the year, biggest yearly cost first. */
    val active: List<YearSubscription>,
    /** The ones whose first charge was this year (and not just the first the data happens to show). */
    val startedInYear: List<YearSubscription>,
    /** The ones that seem to have stopped (probably cancelled). */
    val lapsed: List<YearSubscription>,
    /** What the ones still going cost over a year at today's prices. */
    val yearlyCost: Double,
    /** What all of them actually charged during this year. */
    val paidInYear: Double,
)

/**
 * The year before, for "vs. last year". It's the same days of the year, so a year that's half over is
 * set against last year's first half: Jul 20 - Oct 16 this year against Jul 20 - Oct 16 last year.
 */
data class PreviousYear(
    val year: Year,
    val from: LocalDate,
    val to: LocalDate,
    val spent: Double,
    val moneyIn: Double,
    val net: Double,
    val averagePerDay: Double,
    /** False when the data for last year starts later than this year's span does, so fewer days are used. */
    val isSameSpan: Boolean,
    /**
     * How much the spending per day went up (+) or down (-), whole percent, or null when last year had
     * no spending. Per day, so a shorter span is still a fair comparison.
     */
    val spentChangePercent: Int?,
)

/**
 * Everything about one year. Amounts are positive dollars, except `net`.
 */
data class YearReview(
    val year: Year,
    /** The first and last day the numbers cover, e.g. 2026-07-20 and 2026-10-16. */
    val coveredFrom: LocalDate,
    val coveredTo: LocalDate,
    /** The days from coveredFrom to coveredTo, both included (at least 1). */
    val dayCount: Int,
    /** True when the data starts after January 1 ("since Jul 20"). */
    val startsMidYear: Boolean,
    /** False while the year is still under way. */
    val isComplete: Boolean,

    /** The year's totals; spending is the app's usual definition, so transfers, card payments, investing and tuition stay out. */
    val spent: Double,
    val moneyIn: Double,
    /** Money in minus spending, one-time purchases and housing included. */
    val net: Double,
    val purchaseCount: Int,
    /** Spending per day over the days covered. */
    val averagePerDay: Double,
    /** One-time purchases are not in `spent`: their total (refunds taken off), and each one, newest first. */
    val oneTime: Double,
    /** Housing set apart from spending (Kinds.kt), refunds taken off: not in `spent` either, but in `net`. */
    val housing: Double,
    val oneTimePurchases: List<YearOneTimePurchase>,

    /** Every month from the first to the last day covered. */
    val months: List<YearMonthRow>,
    /** The biggest of the full months, or null. */
    val biggestMonth: YearMonthRow?,
    /** The quietest of the full months, or null (it also needs 2+ full months). */
    val quietestMonth: YearMonthRow?,
    /** Biggest first. */
    val topCategories: List<YearCategory>,
    /** Biggest first. */
    val topMerchants: List<YearMerchant>,
    val mostVisited: MostVisitedPlace?,
    val biggestPurchase: Transaction?,
    val busiestWeekday: BusiestWeekday?,
    /** Days covered with no purchase at all. */
    val quietDayCount: Int,
    val subscriptions: YearSubscriptions,
    /** The year before, or null when there's no data for it. */
    val previousYear: PreviousYear?,
    /** A handful of plain sentences built from the numbers above. */
    val funFacts: List<String>,
)

/* -------------------------------------------------------------------------- */
/* Which years there is data for                                              */
/* -------------------------------------------------------------------------- */

/** The years that have any transactions, newest first: 2026, 2025. */
fun yearsWithData(database: Database): List<Year> {
    // database.months is oldest first and holds each month once, so its years come out in order.
    val years = LinkedHashSet<Year>()
    for (month in database.months) years.add(Year.of(month.year))
    return years.sortedDescending()
}

/* -------------------------------------------------------------------------- */
/* The year                                                                   */
/* -------------------------------------------------------------------------- */

/**
 * Everything about one year, or null when there are no transactions in it.
 *
 * @param today the day the numbers are worked out for (the website's referenceDate(database))
 */
fun yearInReview(database: Database, year: Year, today: LocalDate): YearReview? {
    val transactions = database.transactions.filter { transaction -> transaction.date.year == year.value }
    if (transactions.isEmpty()) return null

    val yearStart = year.atDay(1)
    val yearEnd = yearStart.withDayOfYear(year.length())
    // A year that has transactions means the database isn't empty, so there is a first day.
    val firstDate = firstTransactionDate(database) ?: yearStart
    val coveredFrom = laterOf(yearStart, firstDate)
    val coveredTo = earlierOf(yearEnd, today)
    val dayCount = maxOf(daysBetween(coveredFrom, coveredTo) + 1, 1)

    val totals = summarizeTransactions(database, transactions)
    val averagePerDay = roundToCents(totals.spent / dayCount)

    val months = monthByMonth(database, transactions, coveredFrom, coveredTo, today)

    // Only full months can be the biggest or the quietest; a part month would always look quiet.
    val fullMonths = months.filter { month -> month.isFull && month.spent > 0 }
    val biggestMonth = pickBy(fullMonths) { a, b -> a.spent > b.spent }
    val quietestMonth = if (fullMonths.size >= 2) pickBy(fullMonths) { a, b -> a.spent < b.spent } else null

    val mostVisited = mostVisitedIn(database, transactions)
    val biggestPurchase = biggestPurchaseIn(transactions)
    val busiestWeekday = busiestWeekdayIn(database, transactions, coveredFrom, coveredTo)
    val quietDayCount = quietDaysIn(database, coveredFrom, coveredTo, today)
    val subscriptions = subscriptionsIn(database, year, coveredFrom, coveredTo)

    val facts = YearFactsInput(
        mostVisited = mostVisited,
        biggestPurchase = biggestPurchase,
        busiestWeekday = busiestWeekday,
        biggestMonth = biggestMonth,
        quietestMonth = quietestMonth,
        quietDayCount = quietDayCount,
        purchaseCount = totals.purchaseCount,
        averagePerDay = averagePerDay,
        subscriptionsPaidInYear = subscriptions.paidInYear,
    )

    return YearReview(
        year = year,
        coveredFrom = coveredFrom,
        coveredTo = coveredTo,
        dayCount = dayCount,
        startsMidYear = coveredFrom > yearStart,
        isComplete = today > yearEnd,

        spent = totals.spent,
        moneyIn = totals.moneyIn,
        net = totals.net,
        purchaseCount = totals.purchaseCount,
        averagePerDay = averagePerDay,
        oneTime = totals.oneTime,
        housing = totals.housing,
        oneTimePurchases = oneTimePurchasesIn(transactions),

        months = months,
        biggestMonth = biggestMonth,
        quietestMonth = quietestMonth,
        topCategories = topCategoriesIn(database, totals),
        topMerchants = topMerchantsIn(database, transactions),
        mostVisited = mostVisited,
        biggestPurchase = biggestPurchase,
        busiestWeekday = busiestWeekday,
        quietDayCount = quietDayCount,
        subscriptions = subscriptions,
        previousYear = previousYearIn(database, year, coveredFrom, coveredTo, averagePerDay),
        funFacts = funFactsFor(database, facts, coveredFrom, coveredTo, today),
    )
}

/* -------------------------------------------------------------------------- */
/* Pieces of the year                                                         */
/* -------------------------------------------------------------------------- */

/** The one-time purchases (not their refunds) in the list, newest first, for the "One-time" section. */
private fun oneTimePurchasesIn(transactions: List<Transaction>): List<YearOneTimePurchase> {
    return transactions
        .filter { transaction -> hasOneTimePart(transaction) && oneTimeIn(transaction) > 0 }
        .map { transaction ->
            YearOneTimePurchase(
                id = transaction.id,
                date = transaction.date,
                merchant = transaction.merchant,
                amount = oneTimeIn(transaction),
                wasCategory = transaction.wasCategory,
            )
        }
}

/**
 * One row for every month from the first to the last day covered (a month with nothing in it is a row
 * of zeros). isFull is false for a month the data started in the middle of, or that isn't over yet.
 */
private fun monthByMonth(
    database: Database,
    transactions: List<Transaction>,
    coveredFrom: LocalDate,
    coveredTo: LocalDate,
    today: LocalDate,
): List<YearMonthRow> {
    val rows = mutableListOf<YearMonthRow>()
    val lastMonth = YearMonth.from(coveredTo)

    var month = YearMonth.from(coveredFrom)
    while (month <= lastMonth) {
        val totals = summarizeTransactions(database, transactions.filter { transaction -> transaction.month == month })
        val startsBeforeTheData = month.atDay(1) < coveredFrom
        val notOverYet = month.atEndOfMonth() >= today
        rows.add(YearMonthRow(month, totals.spent, totals.oneTime, totals.housing, totals.moneyIn, isFull = !startsBeforeTheData && !notOverYet))
        month = month.plusMonths(1)
    }
    return rows
}

/** The categories you spent the most on, biggest first. */
private fun topCategoriesIn(database: Database, totals: Totals): List<YearCategory> {
    // sortedByDescending is stable, like the website's sort: categories that tie stay in the order first seen.
    val biggestFirst = totals.spentByCategory.entries
        .filter { (_, amount) -> amount > SMALLEST_LISTED_AMOUNT }
        .sortedByDescending { (_, amount) -> amount }

    val categories = mutableListOf<YearCategory>()
    for ((category, amount) in biggestFirst.take(TOP_CATEGORY_COUNT)) {
        categories.add(
            YearCategory(
                category = category,
                group = database.groupOf(category),
                amount = roundToCents(amount),
                share = if (totals.spent > 0) amount / totals.spent else 0.0,
            ),
        )
    }
    return categories
}

/** A place while its purchases are counted. */
private class PlaceVisits(val key: String, val merchant: String) {
    var visits = 0
    var total = 0.0
}

/**
 * How many purchases (not refunds) were made at each place, by merchant key.
 * spendingByMerchant counts refunds as a transaction too, which isn't a visit, so the visits are counted here.
 * `total` is the gross spent over those visits (refunds ignored); it only breaks ties between places.
 */
private fun visitsByMerchant(transactions: List<Transaction>): LinkedHashMap<String, PlaceVisits> {
    val places = LinkedHashMap<String, PlaceVisits>()
    for (transaction in transactions) {
        val spent = spendingIn(transaction)
        if (spent <= 0 || transaction.status == TransactionStatus.REVERSED) continue

        val key = merchantKey(transaction.merchant)
        val place = places.getOrPut(key) { PlaceVisits(key, transaction.merchant) }
        place.visits++
        place.total += spent
    }
    return places
}

/** The ten places you spent the most at. */
private fun topMerchantsIn(database: Database, transactions: List<Transaction>): List<YearMerchant> {
    val visits = visitsByMerchant(transactions)

    val merchants = mutableListOf<YearMerchant>()
    for (merchant in spendingByMerchant(database, transactions)) {
        if (merchant.total <= SMALLEST_LISTED_AMOUNT) continue
        merchants.add(
            YearMerchant(
                key = merchant.key,
                merchant = merchant.merchant,
                total = merchant.total,
                visits = visits[merchant.key]?.visits ?: 0,
                category = merchant.category,
                group = merchant.group,
            ),
        )
        if (merchants.size >= TOP_MERCHANT_COUNT) break
    }
    return merchants
}

/**
 * The place you went to most often (the one you spent more at breaks a tie), or null when there were no purchases.
 * Its total is the net-of-refunds one from spendingByMerchant, so it always matches the "top places" list.
 */
private fun mostVisitedIn(database: Database, transactions: List<Transaction>): MostVisitedPlace? {
    val places = visitsByMerchant(transactions).values.toList()
    val mostVisited = pickBy(places) { a, b -> a.visits > b.visits || (a.visits == b.visits && a.total > b.total) } ?: return null

    val netTotal = spendingByMerchant(database, transactions).firstOrNull { merchant -> merchant.key == mostVisited.key }?.total
    return MostVisitedPlace(
        key = mostVisited.key,
        merchant = mostVisited.merchant,
        visits = mostVisited.visits,
        total = netTotal ?: roundToCents(mostVisited.total),
    )
}

/** The single purchase that cost the most, or null when there were none. */
private fun biggestPurchaseIn(transactions: List<Transaction>): Transaction? {
    val purchases = transactions.filter { transaction -> spendingIn(transaction) > 0 && transaction.status != TransactionStatus.REVERSED }
    return pickBy(purchases) { a, b -> spendingIn(a) > spendingIn(b) }
}

/**
 * The weekday you spend the most on, counting an average Monday, Tuesday...: a weekday with more
 * days in the range isn't "busier" just because it came round more often.
 */
private fun busiestWeekdayIn(
    database: Database,
    transactions: List<Transaction>,
    coveredFrom: LocalDate,
    coveredTo: LocalDate,
): BusiestWeekday? {
    val weekdays = spendingByWeekday(database, transactions, from = coveredFrom, to = coveredTo)
    val busiest = pickBy(weekdays) { a, b -> a.averagePerDay > b.averagePerDay }
    if (busiest == null || busiest.averagePerDay <= 0) return null

    return BusiestWeekday(
        weekday = busiest.weekday,
        name = WEEKDAY_FULL_NAMES.getValue(busiest.weekday),
        averagePerDay = busiest.averagePerDay,
        total = busiest.total,
    )
}

/** How many of the days covered had no purchase at all. */
private fun quietDaysIn(database: Database, coveredFrom: LocalDate, coveredTo: LocalDate, today: LocalDate): Int {
    var quietDays = 0
    for (day in dailySpending(database, today, from = coveredFrom, to = coveredTo)) {
        if (day.count == 0) quietDays++
    }
    return quietDays
}

/* -------------------------------------------------------------------------- */
/* Subscriptions                                                              */
/* -------------------------------------------------------------------------- */

/**
 * The recurring charges (finance/Recurring.kt) that were charged during the year, as judged on the
 * last day covered, so a past year shows what was going on then:
 *
 *   active         every one charged during the year, biggest yearly cost first
 *   startedInYear  the ones whose first charge was this year (and not just the first the data happens to show)
 *   lapsed         the ones that seem to have stopped (probably cancelled)
 *   yearlyCost     what the ones still going cost over a year at today's prices
 *   paidInYear     what all of them actually charged during this year
 */
private fun subscriptionsIn(database: Database, year: Year, coveredFrom: LocalDate, coveredTo: LocalDate): YearSubscriptions {
    val yearStart = year.atDay(1)
    val historyStart = firstTransactionDate(database) ?: coveredFrom

    val active = mutableListOf<YearSubscription>()
    for (item in findRecurring(database, coveredTo)) {
        if (item.lastDate < yearStart || item.firstDate > coveredTo) continue

        val startedInYear = item.firstDate >= yearStart &&
            daysBetween(historyStart, item.firstDate) >= HISTORY_NEEDED_TO_CALL_IT_NEW_DAYS
        active.add(
            YearSubscription(
                key = item.key,
                merchant = item.merchant,
                cadence = item.cadence,
                yearlyCost = item.yearlyCost,
                paidInYear = paidInYear(database, item.transactionIds, year),
                firstDate = item.firstDate,
                lastDate = item.lastDate,
                startedInYear = startedInYear,
                isLapsed = item.isLapsed,
            ),
        )
    }

    var yearlyCostOfStillGoing = 0.0
    for (item in active) {
        if (!item.isLapsed) yearlyCostOfStillGoing += item.yearlyCost
    }
    var paidByAll = 0.0
    for (item in active) paidByAll += item.paidInYear

    return YearSubscriptions(
        active = active,
        startedInYear = active.filter { item -> item.startedInYear },
        lapsed = active.filter { item -> item.isLapsed },
        yearlyCost = roundToCents(yearlyCostOfStillGoing),
        paidInYear = roundToCents(paidByAll),
    )
}

/** What a recurring charge's transactions added up to during one year (rent counts, even when housing is set apart). */
private fun paidInYear(database: Database, transactionIds: List<String>, year: Year): Double {
    var paid = 0.0
    for (id in transactionIds) {
        val transaction = database.transactionsById[id]
        if (transaction != null && transaction.date.year == year.value) paid += maxOf(spendingIn(transaction) + housingIn(transaction), 0.0)
    }
    return roundToCents(paid)
}

/* -------------------------------------------------------------------------- */
/* Last year                                                                  */
/* -------------------------------------------------------------------------- */

/**
 * The year before, for "vs. last year", or null when the data has nothing for it.
 *
 * It's the same days of the year, so a year that's half over is set against last year's first half:
 * Jul 20 - Oct 16 this year against Jul 20 - Oct 16 last year. When the data for last year starts later
 * than that, only the days it has are used, and isSameSpan is false.
 */
private fun previousYearIn(
    database: Database,
    year: Year,
    coveredFrom: LocalDate,
    coveredTo: LocalDate,
    averagePerDay: Double,
): PreviousYear? {
    val lastYear = year.minusYears(1)

    val wantedFrom = sameDayInYear(coveredFrom, lastYear)
    val to = sameDayInYear(coveredTo, lastYear)
    val firstDate = firstTransactionDate(database) ?: return null
    val from = laterOf(wantedFrom, firstDate)
    if (from > to) return null

    val transactions = database.transactions.filter { transaction -> transaction.date >= from && transaction.date <= to }
    if (transactions.isEmpty()) return null

    val totals = summarizeTransactions(database, transactions)
    val dayCount = daysBetween(from, to) + 1
    val previousAveragePerDay = roundToCents(totals.spent / dayCount)

    // Math.round rounds halves up, like JavaScript's (kotlin.math.round would round half to even).
    val spentChangePercent = if (previousAveragePerDay > 0) {
        Math.round(((averagePerDay - previousAveragePerDay) / previousAveragePerDay) * 100).toInt()
    } else {
        null
    }

    return PreviousYear(
        year = lastYear,
        from = from,
        to = to,
        spent = totals.spent,
        moneyIn = totals.moneyIn,
        net = totals.net,
        averagePerDay = previousAveragePerDay,
        isSameSpan = from == wantedFrom,
        spentChangePercent = spentChangePercent,
    )
}

/** The same month and day in another year. February 29 becomes February 28 in a year without one. */
private fun sameDayInYear(date: LocalDate, year: Year): LocalDate {
    if (date.monthValue == 2 && date.dayOfMonth == 29) return YearMonth.of(year.value, 2).atEndOfMonth()
    return LocalDate.of(year.value, date.monthValue, date.dayOfMonth)
}

/* -------------------------------------------------------------------------- */
/* Fun facts                                                                  */
/* -------------------------------------------------------------------------- */

/** The numbers the fun facts are worked out from: the parts of the review that are already known. */
private class YearFactsInput(
    val mostVisited: MostVisitedPlace?,
    val biggestPurchase: Transaction?,
    val busiestWeekday: BusiestWeekday?,
    val biggestMonth: YearMonthRow?,
    val quietestMonth: YearMonthRow?,
    val quietDayCount: Int,
    val purchaseCount: Int,
    val averagePerDay: Double,
    val subscriptionsPaidInYear: Double,
)

/**
 * A handful of plain sentences, each worked out from the numbers above. They're plain text with the
 * amounts written in ("$12.00"). A fact that doesn't apply (no purchases, too few visits...) is simply left out.
 */
private fun funFactsFor(
    database: Database,
    review: YearFactsInput,
    coveredFrom: LocalDate,
    coveredTo: LocalDate,
    today: LocalDate,
): List<String> {
    val facts = mutableListOf<String>()

    val mostVisited = review.mostVisited
    if (mostVisited != null && mostVisited.visits >= FEWEST_VISITS_FOR_A_FACT) {
        facts.add("You went to ${mostVisited.merchant} ${mostVisited.visits} times, spending ${formatMoney(mostVisited.total)} there.")
    }

    val biggestPurchase = review.biggestPurchase
    if (biggestPurchase != null) {
        facts.add("Your biggest purchase was ${formatMoney(spendingIn(biggestPurchase))} at ${biggestPurchase.merchant} on ${formatShortDate(biggestPurchase.date)}.")
    }

    val busiestWeekday = review.busiestWeekday
    if (busiestWeekday != null) {
        facts.add("${busiestWeekday.name}s are your biggest spending day: about ${formatMoney(busiestWeekday.averagePerDay)} on an average one.")
    }

    val biggestMonth = review.biggestMonth
    if (biggestMonth != null) {
        facts.add("${formatMonthName(biggestMonth.month)} was your biggest month, with ${formatMoney(biggestMonth.spent)} spent.")
    }
    val quietestMonth = review.quietestMonth
    if (quietestMonth != null) {
        facts.add("${formatMonthName(quietestMonth.month)} was your quietest, with ${formatMoney(quietestMonth.spent)}.")
    }

    val priciestDay = priciestDayIn(database, coveredFrom, coveredTo, today)
    if (priciestDay != null) {
        facts.add("Your priciest day was ${formatShortDate(priciestDay.date)}, when you spent ${formatMoney(priciestDay.total)}.")
    }

    if (review.quietDayCount > 0) {
        facts.add("You went ${countOf(review.quietDayCount, "day")} without buying anything.")
    }

    if (review.purchaseCount > 0) {
        // The apostrophe in "That's" is the curly one (U+2019), as on the website.
        facts.add("That’s ${countOf(review.purchaseCount, "purchase")}, about ${formatMoney(review.averagePerDay)} a day.")
    }

    if (review.subscriptionsPaidInYear > 0) {
        facts.add("Subscriptions and other regular charges took ${formatMoney(review.subscriptionsPaidInYear)} of it.")
    }

    return facts
}

/** The day with the most spending, or null when nothing was spent. */
private fun priciestDayIn(database: Database, coveredFrom: LocalDate, coveredTo: LocalDate, today: LocalDate): DaySpending? {
    val priciest = pickBy(dailySpending(database, today, from = coveredFrom, to = coveredTo)) { a, b -> a.total > b.total }
    return if (priciest != null && priciest.total > 0) priciest else null
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** The later of two calendar days. */
private fun laterOf(firstDate: LocalDate, secondDate: LocalDate): LocalDate {
    return if (firstDate > secondDate) firstDate else secondDate
}

/** The earlier of two calendar days. */
private fun earlierOf(firstDate: LocalDate, secondDate: LocalDate): LocalDate {
    return if (firstDate < secondDate) firstDate else secondDate
}

/** Whole days from one calendar day to another; negative when `to` comes first. */
private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

/**
 * The item that "beats" all the others, where isBetter(a, b) says whether a beats b. The first one wins a tie.
 * pickBy(months) { a, b -> a.spent > b.spent } is the month with the highest spending. Null for an empty list.
 */
private fun <T> pickBy(items: List<T>, isBetter: (T, T) -> Boolean): T? {
    var best: T? = null
    for (item in items) {
        val currentBest = best
        if (currentBest == null || isBetter(item, currentBest)) best = item
    }
    return best
}
