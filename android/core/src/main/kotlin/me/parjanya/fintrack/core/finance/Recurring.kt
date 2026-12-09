// Recurring charges: subscriptions, bills and anything else that comes back on a schedule.
// A merchant counts when its charges arrive at a steady rhythm (every week, two weeks, month or year)
// and cost about the same each time. Places you just visit often, like a coffee shop, don't keep a
// steady rhythm, so they stay out.
// The same as public/js/finance/recurring.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.median
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * One schedule we look for. A merchant is on it when the gaps between its latest charges all fall
 * inside the range of days. Bills wobble a little (a month is 28 to 31 days, a charge can post a day
 * or two late), so each range has some slack, but not enough for "about once a week" to pass as weekly.
 * Only the latest unbroken run of charges has to fit (see latestRunOnASchedule): a bill that skipped a
 * month, or was cancelled and started again, is judged on how it has been charged since.
 */
private data class Schedule(
    /** 'weekly', 'every 2 weeks', 'monthly' or 'yearly'. */
    val cadence: String,
    /** One cycle in round numbers. */
    val cadenceDays: Int,
    val shortestGap: Int,
    val longestGap: Int,
    /**
     * How many charges it takes to believe the pattern. Two charges a week apart happen by chance all
     * the time (two Saturday grocery runs), so weekly and every-2-weeks need three. Two charges of
     * about the same amount, at the same merchant, about a month apart, already look like a bill.
     */
    val fewestCharges: Int,
    /** Turns one charge into a yearly cost. */
    val chargesPerYear: Int,
)

private val SCHEDULES = listOf(
    Schedule(cadence = "weekly", cadenceDays = 7, shortestGap = 6, longestGap = 8, fewestCharges = 3, chargesPerYear = 52),
    Schedule(cadence = "every 2 weeks", cadenceDays = 14, shortestGap = 12, longestGap = 16, fewestCharges = 3, chargesPerYear = 26),
    Schedule(cadence = "monthly", cadenceDays = 30, shortestGap = 26, longestGap = 35, fewestCharges = 2, chargesPerYear = 12),
    Schedule(cadence = "yearly", cadenceDays = 365, shortestGap = 350, longestGap = 380, fewestCharges = 2, chargesPerYear = 1),
)

private const val CADENCE_MONTHLY = "monthly"
private const val CADENCE_YEARLY = "yearly"

// A bill that was cancelled and later started again needs one more charge than a brand-new bill
// before we believe it: its earlier charges didn't keep to the schedule, so give it a little more proof.
private const val FEWEST_CHARGES_AFTER_A_RESTART = 3

// A charge of exactly the same amount as the charge just before it, at most 3 days later, is a double
// charge or a retry for the same cycle, not a new one, so it's left out when looking for the rhythm.
// (finance/anomalies.js reports it as a possible duplicate.)
private const val DOUBLE_CHARGE_WITHIN_DAYS = 3

// Prices change over the years: most subscriptions go up every year or two. So the amounts are judged on
// the last year of charges only, and never on fewer than the last 3 (a yearly bill has one a year).
// The dates still use the whole run.
private const val PRICE_HISTORY_DAYS = 365
private const val PRICE_HISTORY_FEWEST_CHARGES = 3

// Every charge must be within 25% of the usual amount. Tax, currency conversion and usage-based bills
// move a little; a merchant whose charges swing more than that is a shop, not a bill.
private const val AMOUNT_TOLERANCE = 0.25

// The charges at the latest price may break that rule, because that's exactly how a price change shows
// up. But only up to double (or half) the old price: a bigger jump looks like a one-off purchase.
private const val LARGEST_PRICE_CHANGE = 2.0

// With only two charges there's little to go on. Two purchases about a month apart at the same place
// happen by chance all the time (a vending machine, the bookstore); two of exactly the same amount
// rarely do. So a pair has to match to within 2%.
private const val PAIR_AMOUNT_TOLERANCE = 0.02

// A price change is only worth mentioning when it's more than 5% and more than 50 cents.
private const val PRICE_CHANGE_MIN_PERCENT = 5
private const val PRICE_CHANGE_MIN_DOLLARS = 0.5

// The price before a change counts as known when at least this many charges in a row cost about the same.
private const val PRICE_RUN_FEWEST_CHARGES = 2

// A recurring charge is "new" when its first charge was within the last 45 days.
private const val NEW_WITHIN_DAYS = 45

// A charge that hasn't come is "lapsed" (probably cancelled) once it's overdue by more than half a cycle,
// plus 3 days of grace for slow posting. For a monthly bill that's 18 days late. Until then it's only
// "overdue": late, but still expected any day.
private const val LAPSED_GRACE_DAYS = 3

// A trial: a first charge of at most $2.00 (a 99 cent trial, a $1 test charge) followed 3 to 35 days
// later by a charge of at least $4 that is also at least 4 times the first. That jump is more than
// double, so left in, it would hide the subscription (see LARGEST_PRICE_CHANGE): the first charge is
// left out before looking for a rhythm.
private const val TRIAL_MOST = 2.0
private const val TRIAL_SECOND_CHARGE_FEWEST_DAYS = 3
private const val TRIAL_SECOND_CHARGE_MOST_DAYS = 35
private const val TRIAL_SECOND_CHARGE_LEAST_DOLLARS = 4
private const val TRIAL_SECOND_CHARGE_LEAST_TIMES_FIRST = 4

// A coffee shop can also show a $1.50 then a $5 purchase. A real subscription does not charge again
// within days, so if a third charge exists it must come at least this many days after the second.
private const val TRIAL_THIRD_CHARGE_FEWEST_DAYS = 26

// Places where a small charge followed by a bigger one is just shopping, not a trial ("Cafe Luna: $1.50
// then $6.00"). Trials only happen with services, so a second charge in one of these groups is never one.
private val GROUPS_THAT_NEVER_HAVE_TRIALS = listOf("Food", "Shopping", "Getting Around", "Education")

/** The group shown for a category the database doesn't list. */
private const val OTHER_GROUP_NAME = "Other"

/** A price change: the bill went from `from` to `to`, for example 12.99 to 14.99 (15%) on 2026-10-05. */
data class PriceChange(
    /** The old price. */
    val from: Double,
    /** The new price. */
    val to: Double,
    /** Negative when it got cheaper. */
    val percent: Int,
    /** When the new price first appeared. */
    val date: LocalDate,
)

/**
 * One recurring charge. Amounts are positive dollars.
 *
 * typicalAmount is the usual charge: the median of the last year's charges (see PRICE_HISTORY_DAYS).
 * monthlyCost and yearlyCost use the new price when it changed. count, firstDate and transactionIds
 * (newest first) cover the latest unbroken run of charges.
 * isOverdue: the next charge is late but still expected. isLapsed: so late it was probably cancelled.
 */
data class RecurringCharge(
    val key: String,
    val merchant: String,
    val category: String,
    val group: String,
    /** 'weekly', 'every 2 weeks', 'monthly' or 'yearly'. */
    val cadence: String,
    /** 7, 14, 30 or 365. */
    val cadenceDays: Int,
    val typicalAmount: Double,
    val latestAmount: Double,
    val monthlyCost: Double,
    val yearlyCost: Double,
    val count: Int,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    val nextDate: LocalDate,
    val priceChange: PriceChange?,
    val isNew: Boolean,
    val isOverdue: Boolean,
    val isLapsed: Boolean,
    val transactionIds: List<String>,
)

/** A recurring charge that is due soon, with how many days away that is (0 = due today, negative = late). */
data class UpcomingCharge(
    /** The item as findRecurring gave it. (The website copies its fields; here they stay in `charge`.) */
    val charge: RecurringCharge,
    val daysUntil: Int,
)

/**
 * Every recurring charge, biggest monthly cost first.
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 */
fun findRecurring(database: Database, today: LocalDate): List<RecurringCharge> {
    val historyStart = firstTransactionDate(database) ?: today
    val recurring = mutableListOf<RecurringCharge>()

    // Each merchant's purchases, oldest first (groupBy keeps the order they come in). Housing set apart from
    // spending is included: rent is the most regular bill there is, and the forecast must still see it.
    val purchasesByMerchant = purchasesUpTo(database, today, includeHousing = true).groupBy { purchase -> merchantKey(purchase.transaction.merchant) }
    for (charges in purchasesByMerchant.values) {
        val item = recurringChargeFrom(database, charges, today, historyStart)
        if (item != null) recurring.add(item)
    }

    // sortedByDescending is stable, like the website's sort: equal costs stay in the order found.
    return recurring.sortedByDescending { item -> item.monthlyCost }
}

/**
 * The recurring charges due in the next `days` days (today included), soonest first.
 * Pass the same `today` you gave findRecurring. A charge that's a few days late but hasn't lapsed is
 * still expected any day, so it's included with a negative daysUntil (-2 = was due 2 days ago).
 * Lapsed charges (probably cancelled) are left out.
 */
fun upcomingCharges(recurringList: List<RecurringCharge>, today: LocalDate, days: Int = 7): List<UpcomingCharge> {
    val lastDay = today.plusDays(days.toLong())
    val upcoming = mutableListOf<UpcomingCharge>()
    for (item in recurringList) {
        if (item.isLapsed || item.nextDate > lastDay) continue
        upcoming.add(UpcomingCharge(item, daysUntil = daysBetween(today, item.nextDate)))
    }
    return upcoming.sortedBy { upcomingCharge -> upcomingCharge.charge.nextDate }
}

/* -------------------------------------------------------------------------- */
/* Finding the pattern                                                        */
/* -------------------------------------------------------------------------- */

/** The recurring charge one merchant's purchases (oldest first) add up to, or null when they don't form one. */
private fun recurringChargeFrom(database: Database, allCharges: List<Purchase>, today: LocalDate, historyStart: LocalDate): RecurringCharge? {
    // A trial's small first charge would break the rhythm, so it is left out first (see introChargeIn).
    val withoutIntro = if (introChargeIn(allCharges, database) != null) allCharges.drop(1) else allCharges
    val withoutDoubles = withoutDoubleCharges(withoutIntro)
    if (withoutDoubles.size < 2) return null

    // Only the latest unbroken run counts. What came before a skipped month or a restart is history.
    val run = latestRunOnASchedule(withoutDoubles.map { charge -> charge.transaction.date }) ?: return null
    val schedule = run.schedule
    val charges = withoutDoubles.drop(run.start)
    val dates = charges.map { charge -> charge.transaction.date }

    // Old prices don't say what this costs now (see PRICE_HISTORY_DAYS).
    val pricedCharges = recentCharges(charges, today)
    val amounts = pricedCharges.map { charge -> charge.amount }
    if (!amountsAreSteady(amounts)) return null

    val latest = charges.last()
    val typicalAmount = roundToCents(median(amounts))
    val latestAmount = roundToCents(latest.amount)
    val priceChange = priceChangeIn(pricedCharges, typicalAmount)

    // What it costs from now on: the new price if it just changed, otherwise the usual one.
    val currentPrice = if (priceChange != null) latestAmount else typicalAmount
    val yearlyCost = roundToCents(currentPrice * schedule.chargesPerYear)

    val firstDate = dates.first()
    val lastDate = dates.last()
    val nextDate = nextChargeDate(dates, schedule)
    val daysOverdue = daysBetween(nextDate, today) // negative while the next charge is still ahead
    val lapsesAfterDays = schedule.cadenceDays / 2.0 + LAPSED_GRACE_DAYS

    return RecurringCharge(
        key = merchantKey(latest.transaction.merchant),
        merchant = latest.transaction.merchant,
        category = latest.transaction.category,
        group = groupOfCategory(database, latest.transaction.category),
        cadence = schedule.cadence,
        cadenceDays = schedule.cadenceDays,
        typicalAmount = typicalAmount,
        latestAmount = latestAmount,
        monthlyCost = roundToCents(yearlyCost / 12),
        yearlyCost = yearlyCost,
        count = charges.size,
        firstDate = firstDate,
        lastDate = lastDate,
        nextDate = nextDate,
        priceChange = priceChange,
        isNew = startedRecently(firstDate, today, historyStart, schedule),
        isOverdue = daysOverdue > 0 && daysOverdue <= lapsesAfterDays,
        isLapsed = daysOverdue > lapsesAfterDays,
        transactionIds = charges.map { charge -> charge.transaction.id }.reversed(),
    )
}

/** A category's group, or "Other" when the category isn't listed (or has no group), like the website's `|| 'Other'`. */
private fun groupOfCategory(database: Database, category: String): String {
    return database.categories[category]?.group?.ifEmpty { OTHER_GROUP_NAME } ?: OTHER_GROUP_NAME
}

/**
 * The leading trial charge of a merchant's purchases (oldest first, as purchasesUpTo gives them), or null
 * when they don't start with one. "FitTrack Plus": $0.99 on Sep 28, then $11.99 on Oct 12 → the $0.99 charge.
 * This is the one place that decides what a trial is, so the recurring list and the Subscription watch
 * alerts always agree. The database gives the second charge's category group (see
 * GROUPS_THAT_NEVER_HAVE_TRIALS).
 */
fun introChargeIn(charges: List<Purchase>, database: Database): Purchase? {
    val first = charges.getOrNull(0)
    val second = charges.getOrNull(1)
    val third = charges.getOrNull(2)
    if (first == null || second == null) return null

    val daysBetweenFirstAndSecond = daysBetween(first.transaction.date, second.transaction.date)
    val looksLikeATrial = first.amount <= TRIAL_MOST &&
        daysBetweenFirstAndSecond >= TRIAL_SECOND_CHARGE_FEWEST_DAYS &&
        daysBetweenFirstAndSecond <= TRIAL_SECOND_CHARGE_MOST_DAYS &&
        second.amount >= TRIAL_SECOND_CHARGE_LEAST_DOLLARS &&
        second.amount >= first.amount * TRIAL_SECOND_CHARGE_LEAST_TIMES_FIRST
    if (!looksLikeATrial) return null

    // A third purchase days after the second means a shop you visit, not a subscription that renews.
    val thirdIsTooSoon = third != null && daysBetween(second.transaction.date, third.transaction.date) < TRIAL_THIRD_CHARGE_FEWEST_DAYS
    if (thirdIsTooSoon) return null

    val group = groupOfCategory(database, second.transaction.category)
    if (group in GROUPS_THAT_NEVER_HAVE_TRIALS) return null

    return first
}

/**
 * True when a recurring item is overdue enough to count as stopped, judged on `knownDay` (the last day
 * the data is complete) instead of today. Same rule as item.isLapsed: more than half a cycle late plus
 * the grace days. Savings use this so missing recent data is never mistaken for a cancellation.
 */
fun isLapsedAsOf(item: RecurringCharge, knownDay: LocalDate): Boolean {
    return daysBetween(item.nextDate, knownDay) > item.cadenceDays / 2.0 + LAPSED_GRACE_DAYS
}

/**
 * The charges (oldest first) without double charges: each charge of the same amount as the charge just
 * before it, within DOUBLE_CHARGE_WITHIN_DAYS, is left out. Each charge is compared with the one just
 * before it in the original list, not the last one kept; otherwise a $6 purchase made every 3 days
 * would thin out into a "weekly" bill.
 */
private fun withoutDoubleCharges(charges: List<Purchase>): List<Purchase> {
    val kept = mutableListOf<Purchase>()
    for ((index, charge) in charges.withIndex()) {
        val previous = charges.getOrNull(index - 1)
        if (previous == null) {
            kept.add(charge)
            continue
        }

        val sameAmount = Math.round(previous.amount * 100) == Math.round(charge.amount * 100)
        val soonAfter = daysBetween(previous.transaction.date, charge.transaction.date) <= DOUBLE_CHARGE_WITHIN_DAYS
        if (!(sameAmount && soonAfter)) kept.add(charge)
    }
    return kept
}

/** Which schedule the latest charges keep to, and where that run starts (an index into the dates, oldest first). */
private data class ScheduleRun(
    val schedule: Schedule,
    val start: Int,
)

/**
 * The schedule the latest charges keep to, and where that run starts, or null when no schedule fits.
 * `dates` are oldest first.
 *
 * Walking back from the newest charge, the run goes on while each gap fits the schedule. A gap that's
 * too long (a skipped month, a pause before a restart) ends the run: it starts after that gap. A gap
 * that's too short means purchases at no steady rhythm, like a shop you visit now and then, so that
 * schedule doesn't fit at all.
 */
private fun latestRunOnASchedule(dates: List<LocalDate>): ScheduleRun? {
    // The number of days between the charge at `index` and the one before it.
    fun gapBefore(index: Int): Int = daysBetween(dates[index - 1], dates[index])

    for (schedule in SCHEDULES) {
        var start = dates.size - 1
        while (start > 0 && gapFits(gapBefore(start), schedule)) start--

        val brokenByAShortGap = start > 0 && gapBefore(start) < schedule.shortestGap
        if (brokenByAShortGap) continue

        val runDates = dates.drop(start)
        val isRestart = start > 0
        val fewestCharges = if (isRestart) maxOf(schedule.fewestCharges, FEWEST_CHARGES_AFTER_A_RESTART) else schedule.fewestCharges
        if (runDates.size < fewestCharges) continue

        // Two charges 26 days apart can still fall in the same month (Oct 1 and Oct 27).
        // A monthly bill has to show up in at least two different months.
        val differentMonths = runDates.map { date -> YearMonth.from(date) }.toSet().size
        if (schedule.cadence == CADENCE_MONTHLY && differentMonths < 2) continue

        return ScheduleRun(schedule, start)
    }

    return null
}

/** True when a gap of `gap` days fits the schedule's range. */
private fun gapFits(gap: Int, schedule: Schedule): Boolean {
    return gap >= schedule.shortestGap && gap <= schedule.longestGap
}

/** The charges that say what this costs now: the last year of them, and at least the last 3. Oldest first. */
private fun recentCharges(charges: List<Purchase>, today: LocalDate): List<Purchase> {
    val yearAgo = today.minusDays(PRICE_HISTORY_DAYS.toLong())
    val inLastYear = charges.count { charge -> charge.transaction.date > yearAgo }
    return charges.takeLast(maxOf(inLastYear, PRICE_HISTORY_FEWEST_CHARGES))
}

/**
 * True when the amounts (oldest first) look like one bill rather than a run of different purchases.
 *
 * A pair must match to within 2% (see PAIR_AMOUNT_TOLERANCE). With three or more charges, the ones at
 * the latest price are set aside first: after a price change, every charge since then costs the new
 * price, and that shouldn't make the bill look unsteady. Then:
 *   - every charge before them must be within 25% of their median (the old price), and
 *   - the latest price must be too, or be a believable price change: no more than double or half.
 */
private fun amountsAreSteady(amounts: List<Double>): Boolean {
    if (amounts.size == 2) {
        val first = amounts[0]
        val second = amounts[1]
        return abs(second - first) <= first * PAIR_AMOUNT_TOLERANCE
    }

    val latestPriceStart = firstIndexAtLatestPrice(amounts)
    val beforeLatestPrice = amounts.take(latestPriceStart)
    if (beforeLatestPrice.isEmpty()) return true // every charge cost about the same

    val oldPrice = median(beforeLatestPrice)
    if (!beforeLatestPrice.all { amount -> isCloseTo(amount, oldPrice) }) return false

    val latestPrice = amounts.last()
    if (isCloseTo(latestPrice, oldPrice)) return true

    val ratio = latestPrice / oldPrice
    return ratio <= LARGEST_PRICE_CHANGE && ratio >= 1 / LARGEST_PRICE_CHANGE
}

/** Within 25% of the usual amount, either way. */
private fun isCloseTo(amount: Double, usualAmount: Double): Boolean {
    return abs(amount - usualAmount) <= usualAmount * AMOUNT_TOLERANCE
}

/**
 * Where the latest price started: the index of the first of the trailing charges that all cost about
 * the same as the latest one. [12.99, 12.99, 14.99, 14.99] → 2, and [6, 6, 6] → 0.
 */
private fun firstIndexAtLatestPrice(amounts: List<Double>): Int {
    val latestAmount = amounts.last()
    var index = amounts.size - 1
    while (index > 0 && !isNoticeablyDifferent(amounts[index - 1], latestAmount)) index--
    return index
}

/**
 * A price change when the latest charge differs noticeably from the usual one, else null.
 * `from` is the old price and `date` is when the new price first appeared: if the last few charges were
 * all at the new price, that's the first of them, not just the latest. Once most charges are at the new
 * price, it becomes the usual one and the price change stops being news.
 */
private fun priceChangeIn(charges: List<Purchase>, typicalAmount: Double): PriceChange? {
    val amounts = charges.map { charge -> charge.amount }
    val latestAmount = amounts.last()
    if (!isNoticeablyDifferent(latestAmount, typicalAmount)) return null

    val latestPriceStart = firstIndexAtLatestPrice(amounts)
    val oldCharges = amounts.take(latestPriceStart)
    if (oldCharges.isEmpty()) return null

    // The old price is what the run of charges just before the latest price cost, when at least 2 of
    // them match: a second price rise ($12.99, $14.99, $16.99) compares with $14.99, not with $12.99.
    // Otherwise the bill must have cost the same every time to have a "price" that can change. One whose
    // amount moves every time (electricity, a phone bill with extras) just came to a different total.
    val runBefore = runEndingAt(amounts, latestPriceStart - 1)
    val oldPrice: Double
    if (runBefore.size >= PRICE_RUN_FEWEST_CHARGES) {
        oldPrice = median(runBefore)
    } else {
        oldPrice = median(oldCharges)
        val hadAFixedPrice = oldCharges.all { amount -> !isNoticeablyDifferent(amount, oldPrice) }
        if (!hadAFixedPrice) return null
    }

    return PriceChange(
        from = roundToCents(oldPrice),
        to = roundToCents(latestAmount),
        // Math.round rounds halves up, like JavaScript's. Negative when it got cheaper.
        percent = Math.round(((latestAmount - oldPrice) / oldPrice) * 100).toInt(),
        date = charges[latestPriceStart].transaction.date,
    )
}

/** The amounts ending at `lastIndex` that all cost about the same as it, oldest first. [12.99, 14.99, 14.99] at 2 → [14.99, 14.99]. */
private fun runEndingAt(amounts: List<Double>, lastIndex: Int): List<Double> {
    var start = lastIndex
    while (start > 0 && !isNoticeablyDifferent(amounts[start - 1], amounts[lastIndex])) start--
    return amounts.subList(start, lastIndex + 1)
}

/** More than 5% and more than 50 cents apart: big enough to call a price change rather than rounding or tax. */
private fun isNoticeablyDifferent(amount: Double, comparedWith: Double): Boolean {
    val difference = abs(amount - comparedWith)
    return difference > PRICE_CHANGE_MIN_DOLLARS && difference > comparedWith * (PRICE_CHANGE_MIN_PERCENT / 100.0)
}

/**
 * When the next charge should come (dates are the run's, oldest first): a week or two after the last,
 * or on the bill's usual day of the month next month or next year.
 */
private fun nextChargeDate(dates: List<LocalDate>, schedule: Schedule): LocalDate {
    val lastDate = dates.last()
    if (schedule.cadence == CADENCE_MONTHLY) return addCalendarMonths(lastDate, 1, dueDayOfMonth(dates))
    if (schedule.cadence == CADENCE_YEARLY) return addCalendarMonths(lastDate, 12, dueDayOfMonth(dates))
    return lastDate.plusDays(schedule.cadenceDays.toLong())
}

/**
 * The day of the month a monthly or yearly bill comes on (dates oldest first). Usually that's the day of
 * the last charge. But a bill due on the 29th, 30th or 31st lands on the last day of a shorter month
 * instead (Jan 31, then Feb 28). So while the charges fall on month ends, keep looking back: the first
 * charge that isn't on a month end wasn't moved, and the largest day seen is the real one.
 * [Jan 31, Feb 28] → 31, [Dec 30, Jan 30, Feb 28] → 30, [Jan 28, Feb 28] → 28.
 */
private fun dueDayOfMonth(dates: List<LocalDate>): Int {
    var dueDay = 0
    for (index in dates.indices.reversed()) {
        dueDay = maxOf(dueDay, dates[index].dayOfMonth)
        if (!isLastDayOfItsMonth(dates[index])) break // this charge's day wasn't moved back, so stop here
    }
    return dueDay
}

/**
 * "New" means the first charge was within the last 45 days. But only when the history reaches back at
 * least one full cycle before that charge; otherwise the charge may be older than the data and we just
 * can't see its earlier payments.
 */
private fun startedRecently(firstDate: LocalDate, today: LocalDate, historyStart: LocalDate, schedule: Schedule): Boolean {
    val firstChargeIsRecent = daysBetween(firstDate, today) <= NEW_WITHIN_DAYS
    val historyCoversTheCycleBefore = daysBetween(historyStart, firstDate) >= schedule.cadenceDays
    return firstChargeIsRecent && historyCoversTheCycleBefore
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** Whole days from one calendar day to another. Negative if `to` comes first. */
private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

/** True for the last day of a month: 2026-02-28 → true, 2026-01-30 → false. */
private fun isLastDayOfItsMonth(date: LocalDate): Boolean = date.dayOfMonth == date.lengthOfMonth()

/**
 * `day` of the month, `count` months later (the same day as `date` unless given). Used by Rent.kt too:
 * addCalendarMonths(2026-10-05, 1) → 2026-11-05, addCalendarMonths(2026-02-28, 1, 31) → 2026-03-31.
 * A day the target month doesn't have moves back to its last day: Jan 31 + 1 month → Feb 28.
 */
internal fun addCalendarMonths(date: LocalDate, count: Int, day: Int = date.dayOfMonth): LocalDate {
    val targetMonth = YearMonth.from(date).plusMonths(count.toLong())
    return targetMonth.atDay(minOf(day, targetMonth.lengthOfMonth()))
}
