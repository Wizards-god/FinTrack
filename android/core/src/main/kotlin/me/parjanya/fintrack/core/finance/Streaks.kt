// No-spend streaks: how many days in a row went by without a purchase.
// The same as public/js/finance/streaks.js.
//
// The hard part is being honest about what the app can know. Card purchases only arrive through the
// screenshots you upload, and the nightly sync only knows days that have finished. So a quiet recent
// day may just be a day nobody has told the app about yet. Every day from the first transaction up to
// today therefore gets one of four statuses (see DayStatus):
//
//   SPENT       at least one purchase on record. This always wins, even in a stretch that is otherwise unknown.
//   NO_SPEND    a finished, known day with no purchase at all
//   BILLS_ONLY  a finished, known day whose only purchases are regular charges that bill by themselves
//               (rent, a subscription). It counts toward a streak, but the calendar draws it differently.
//   UNKNOWN     a day with no purchase on record where the app can't tell: it hasn't finished or been
//               synced, it falls in a gap in the card screenshots, or it comes before the card was itemized.
//
// A streak is a run of consecutive no-spend or bills-only days. A spent day or an unknown day ends a run.
// Refunds, transfers, card payments, tuition, investing, money in and cancelled items are not purchases,
// so none of them break a streak.
//
// Two ways to look: across all spending (bills that charge by themselves are forgiven), or inside one
// category such as Dining Out (any purchase in that category breaks the streak, recurring or not).

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth

// The categories that are not a choice: you can't skip your rent or your bank's fees for a day, so a
// streak "without Housing" would say nothing. They get no row in categoryStreaks.
private val CATEGORIES_THAT_ARE_NOT_A_CHOICE = setOf("Housing", "Bills & Subscriptions", "Fees & Taxes")

// A category needs at least this many purchases ever before it gets a streak of its own.
// With fewer, "streak" would only describe a place you almost never go.
private const val FEWEST_PURCHASES_FOR_A_CATEGORY = 3

// A charge counts as one of a bill's own when it is between half and double the bill's usual amount.
// This is how a bill that charged for years is still forgiven after one skipped month ends its "latest run".
private const val BILL_LOWEST_SHARE = 0.5
private const val BILL_HIGHEST_SHARE = 2.0

/** The first 10 characters of a timestamp are its date: "2026-10-16T02:55:00-05:00" starts with "2026-10-16". */
private const val DATE_TEXT_LENGTH = 10

/** The statuses a day can have. `wireName` is the word the website uses for it. */
enum class DayStatus(val wireName: String) {
    SPENT("spent"),
    NO_SPEND("no-spend"),
    BILLS_ONLY("bills-only"),
    UNKNOWN("unknown"),
}

/** What limits the last day the app can be sure about. `wireName` is the word the website uses for it. */
enum class KnownLimit(val wireName: String) {
    /** The card's screenshots stop there. */
    CARD("card"),

    /** The last sync stops there. */
    SYNC("sync"),
}

/** One day of the history. `total` is what the day added to spending; `count` is how many purchases it had. */
data class StreakDay(
    val date: LocalDate,
    val status: DayStatus,
    val total: Double,
    val count: Int,
)

/** A run of consecutive streak days. With no run at all, `length` is 0 and both dates are null. */
data class StreakRun(
    val length: Int,
    val from: LocalDate?,
    val to: LocalDate?,
)

/** The run to show when there is none. */
private val NO_RUN = StreakRun(length = 0, from = null, to = null)

/**
 * The full day-by-day history and the streaks in it. See the top of this file for the statuses.
 *
 * days                      every day from the first transaction up to today, oldest first
 * current                   the streak you are on (length 0 when the last known day was a spent day)
 * best                      the longest streak ever; on a tie, the most recent one
 * knownThrough, limitedBy   the last day the app can be sure about, and what limits it
 * monthCountedThrough       the day this month's count reaches: the earlier of today and knownThrough;
 *                           null when knownThrough is still in an earlier month
 * noSpendThisMonth          streak days this month up to monthCountedThrough (0 when it is null)
 * noSpendLastMonthSamePoint last month's count up to the same day number (null when this month is unknown,
 *                           or when the history begins partway through last month)
 * lastSpentDate             the newest spent day, or null
 */
data class StreakHistory(
    val days: List<StreakDay>,
    val current: StreakRun,
    val best: StreakRun,
    val knownThrough: LocalDate,
    val limitedBy: KnownLimit,
    val monthCountedThrough: LocalDate?,
    val noSpendThisMonth: Int,
    val noSpendLastMonthSamePoint: Int?,
    val lastSpentDate: LocalDate?,
)

/** One row of categoryStreaks: the streaks inside one spending category. */
data class CategoryStreak(
    val category: String,
    val group: String,
    val current: StreakRun,
    val best: StreakRun,
    val lastSpentDate: LocalDate?,
)

/** True for the two statuses that count toward a streak. */
fun isStreakDay(status: DayStatus): Boolean {
    return status == DayStatus.NO_SPEND || status == DayStatus.BILLS_ONLY
}

/* -------------------------------------------------------------------------- */
/* What the app knows                                                         */
/* -------------------------------------------------------------------------- */

/**
 * The last day the app can be sure about. It is the same day streakHistory calls knownThrough, so other
 * screens can say how far the numbers reach without repeating the rules below.
 *
 * lastCompleteDay(database, 2026-10-16) → 2026-10-15
 */
fun lastCompleteDay(database: Database, today: LocalDate): LocalDate {
    return knownThroughFor(database, today).day
}

/** The last day the app can be sure about, and what limits it. */
private data class KnownThrough(
    val day: LocalDate,
    val limitedBy: KnownLimit,
)

/**
 * The last day the app can be sure about, and what limits it.
 * It is the earlier of two days:
 *   (a) the day before the last sync (the sync only knows days that have finished), and
 *   (b) when there is a card, the later of the day before the newest card snapshot and the newest
 *       transaction on the card (the card's screenshots stop there).
 * Today is never later than this, so today only counts once it is over.
 *
 * knownThroughFor(database, 2026-10-16) → KnownThrough(2026-10-15, CARD)
 */
private fun knownThroughFor(database: Database, today: LocalDate): KnownThrough {
    val dayBeforeToday = today.minusDays(1)

    // (a) The sync. The date is the first 10 characters of the timestamp ("2026-10-16T02:55:00-05:00").
    // With no (or an unreadable) sync date, nothing limits it but today itself.
    val syncDate = parseDateOrNull(database.lastSyncAt.take(DATE_TEXT_LENGTH))
    var syncLimit = if (syncDate != null) syncDate.minusDays(1) else dayBeforeToday
    if (syncLimit > dayBeforeToday) syncLimit = dayBeforeToday

    // (b) The card's screenshots.
    val cardLimit = cardScreenshotLimit(database)

    if (cardLimit != null && cardLimit <= syncLimit) return KnownThrough(cardLimit, KnownLimit.CARD)
    return KnownThrough(syncLimit, KnownLimit.SYNC)
}

/** The last day the card's screenshots reach, or null when there is no card (or nothing on it yet). */
private fun cardScreenshotLimit(database: Database): LocalDate? {
    val card = database.card ?: return null

    val candidates = mutableListOf<LocalDate>()

    // A snapshot of the balance taken on a day says nothing about that day's purchases yet, so the day before.
    var newestSnapshotDate: LocalDate? = null
    for (snapshot in card.snapshots) {
        val snapshotDate = parseDateOrNull(snapshot.takenAt.take(DATE_TEXT_LENGTH)) ?: continue
        val newestSoFar = newestSnapshotDate
        if (newestSoFar == null || snapshotDate > newestSoFar) newestSnapshotDate = snapshotDate
    }
    if (newestSnapshotDate != null) candidates.add(newestSnapshotDate.minusDays(1))

    // The newest purchase or payment shown on the card itself.
    var newestCardTransaction: LocalDate? = null
    for (transaction in database.transactions) {
        val newestSoFar = newestCardTransaction
        if (transaction.accountId == card.accountId && (newestSoFar == null || transaction.date > newestSoFar)) {
            newestCardTransaction = transaction.date
        }
    }
    if (newestCardTransaction != null) candidates.add(newestCardTransaction)

    return candidates.maxOrNull()
}

/**
 * True when the card's screenshots are known to miss this day (a listed gap, or before itemizing began).
 * The card's dates are kept as the text the file holds, so the day is compared as "YYYY-MM-DD" text,
 * exactly as the website compares them.
 */
private fun isInCardGap(database: Database, date: LocalDate): Boolean {
    val card = database.card ?: return false
    val dateText = date.toString()
    if (card.itemizedSince.isNotEmpty() && dateText < card.itemizedSince) return true
    for (gap in card.gaps) {
        if (dateText >= gap.from && dateText <= gap.to) return true
    }
    return false
}

/* -------------------------------------------------------------------------- */
/* Day by day                                                                 */
/* -------------------------------------------------------------------------- */

/** The range of amounts that counts as one recurring merchant's bill. */
private data class BillRange(
    val lowest: Double,
    val highest: Double,
)

/**
 * Everything the day-by-day pass needs, worked out once so categoryStreaks can reuse it
 * for every category instead of repeating the slow parts.
 */
private class StreakContext(
    val database: Database,
    val today: LocalDate,
    /** Merchant key → the range of amounts that counts as that merchant's bill. */
    val billAmounts: Map<String, BillRange>,
    val known: KnownThrough,
)

private fun prepare(database: Database, today: LocalDate): StreakContext {
    // Each recurring merchant with the range of amounts that counts as its bill. Every charge in that range
    // counts, not only the latest unbroken run findRecurring reports, so older months stay forgiven too.
    val billAmounts = LinkedHashMap<String, BillRange>()
    for (item in findRecurring(database, today)) {
        billAmounts[item.key] = BillRange(
            lowest = item.typicalAmount * BILL_LOWEST_SHARE,
            highest = item.typicalAmount * BILL_HIGHEST_SHARE,
        )
    }
    return StreakContext(database, today, billAmounts, knownThroughFor(database, today))
}

/** True when this purchase (a positive amount) is a regular charge that bills by itself. */
private fun isBillCharge(billAmounts: Map<String, BillRange>, merchant: String, amount: Double): Boolean {
    val range = billAmounts[merchantKey(merchant)] ?: return false
    return amount >= range.lowest && amount <= range.highest
}

/**
 * What happened on one day, before deciding the status:
 *   total      net spending that day (a refund takes off); only kept in category mode
 *   count      purchases that count (these make the day SPENT)
 *   billCount  how many of those are regular charges that bill by themselves (all-spending mode only)
 */
private class DayTally {
    var total = 0.0
    var count = 0
    var billCount = 0
}

/** Date → what happened that day, for the days that had anything to count. */
private fun tallyDays(context: StreakContext, category: String, firstDay: LocalDate): Map<LocalDate, DayTally> {
    val tallies = LinkedHashMap<LocalDate, DayTally>()

    for (transaction in context.database.transactions) {
        if (transaction.date > context.today || transaction.date < firstDay) continue
        if (transaction.status == TransactionStatus.REVERSED) continue

        if (category.isEmpty()) {
            val spent = spendingIn(transaction)
            if (spent > 0) {
                val tally = tallies.getOrPut(transaction.date) { DayTally() }
                tally.count++
                if (isBillCharge(context.billAmounts, transaction.merchant, spent)) tally.billCount++
            }
            continue
        }

        // Category mode: look at each part, because a split can hold several categories.
        for (part in transaction.parts) {
            if (part.category != category || !part.kind.isSpending) continue
            val tally = tallies.getOrPut(transaction.date) { DayTally() }
            tally.total += -part.amount // a charge is negative on its account, so flip it
            if (part.amount < 0) tally.count++
        }
    }
    return tallies
}

/** The status of one day. See the top of this file for what each one means. */
private fun statusOf(context: StreakContext, date: LocalDate, tally: DayTally?, category: String): DayStatus {
    val hasPurchase = tally != null && tally.count > 0
    val isKnown = date <= context.known.day && !isInCardGap(context.database, date)

    if (hasPurchase) {
        val onlyBills = category.isEmpty() && tally.billCount == tally.count
        return if (onlyBills && isKnown) DayStatus.BILLS_ONLY else DayStatus.SPENT
    }
    return if (isKnown) DayStatus.NO_SPEND else DayStatus.UNKNOWN
}

/**
 * The full day-by-day history and the streaks in it. See the top of this file for the statuses.
 *
 * `category` limits it to one category: only that category's purchases break a streak.
 * With no transactions it returns an empty result (days empty, lengths 0).
 *
 * The two month counts only cover days the app knows about: this month is counted through the earlier of
 * today and knownThrough (monthCountedThrough), and last month is cut at the same day number. When
 * knownThrough is still in an earlier month, nothing of this month is known: monthCountedThrough is
 * null, noSpendThisMonth is 0 and noSpendLastMonthSamePoint is null.
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 * @param category a category name, or "" for all spending
 */
fun streakHistory(database: Database, today: LocalDate, category: String = ""): StreakHistory {
    return historyFor(prepare(database, today), category)
}

private fun historyFor(context: StreakContext, category: String): StreakHistory {
    val database = context.database
    val today = context.today
    val firstDay = firstTransactionDate(database)

    if (firstDay == null || firstDay > today) {
        return StreakHistory(
            days = emptyList(),
            current = NO_RUN,
            best = NO_RUN,
            knownThrough = context.known.day,
            limitedBy = context.known.limitedBy,
            monthCountedThrough = null,
            noSpendThisMonth = 0,
            noSpendLastMonthSamePoint = null,
            lastSpentDate = null,
        )
    }

    val tallies = tallyDays(context, category, firstDay)

    // All-spending mode shows what each day added to spending, refunds included, like the other calendars do.
    var dailyTotals: Map<LocalDate, Double>? = null
    if (category.isEmpty()) {
        val totals = LinkedHashMap<LocalDate, Double>()
        for (day in dailySpending(database, today, from = firstDay, to = today)) totals[day.date] = day.total
        dailyTotals = totals
    }

    val days = mutableListOf<StreakDay>()
    var date: LocalDate = firstDay
    while (date <= today) {
        val tally = tallies[date]
        val total = if (dailyTotals != null) (dailyTotals[date] ?: 0.0) else (tally?.total ?: 0.0)
        days.add(
            StreakDay(
                date = date,
                status = statusOf(context, date, tally, category),
                total = roundToCents(total),
                count = tally?.count ?: 0,
            ),
        )
        date = date.plusDays(1)
    }

    val runs = findRuns(days)
    val monthCountedThrough = if (context.known.day < today) context.known.day else today
    val isMonthKnown = YearMonth.from(monthCountedThrough) == YearMonth.from(today)

    var lastSpentDate: LocalDate? = null
    for (day in days.asReversed()) {
        if (day.status == DayStatus.SPENT) {
            lastSpentDate = day.date
            break
        }
    }

    return StreakHistory(
        days = days,
        current = currentRun(days, runs),
        best = bestRun(runs),
        knownThrough = context.known.day,
        limitedBy = context.known.limitedBy,
        monthCountedThrough = if (isMonthKnown) monthCountedThrough else null,
        noSpendThisMonth = if (isMonthKnown) countStreakDaysInMonth(days, YearMonth.from(today), monthCountedThrough.dayOfMonth) else 0,
        noSpendLastMonthSamePoint = if (isMonthKnown) lastMonthSamePoint(days, today, monthCountedThrough) else null,
        lastSpentDate = lastSpentDate,
    )
}

/* -------------------------------------------------------------------------- */
/* Runs                                                                       */
/* -------------------------------------------------------------------------- */

/** Every run of consecutive streak days, oldest first. */
private fun findRuns(days: List<StreakDay>): List<StreakRun> {
    val runs = mutableListOf<StreakRun>()
    var start: Int? = null
    // The index goes one past the end on purpose: that closes the last run.
    for (index in 0..days.size) {
        val day = days.getOrNull(index)
        if (day != null && isStreakDay(day.status)) {
            if (start == null) start = index
        } else if (start != null) {
            runs.add(StreakRun(length = index - start, from = days[start].date, to = days[index - 1].date))
            start = null
        }
    }
    return runs
}

/** The longest run; on a tie, the most recent one. */
private fun bestRun(runs: List<StreakRun>): StreakRun {
    var best = NO_RUN
    for (run in runs) {
        if (run.length >= best.length) best = run // >= so a later run of the same length wins
    }
    return best
}

/**
 * The streak you are on. Walk back from today: trailing unknown days simply aren't known yet, so they
 * are skipped. Then the run that ends on the first known day is the current streak; if that day was
 * a spent day, the streak is 0.
 */
private fun currentRun(days: List<StreakDay>, runs: List<StreakRun>): StreakRun {
    var index = days.size - 1
    while (index >= 0 && days[index].status == DayStatus.UNKNOWN) index--
    if (index < 0 || !isStreakDay(days[index].status)) return NO_RUN

    val lastStreakDay = days[index].date
    return runs.firstOrNull { run -> run.to == lastStreakDay } ?: NO_RUN
}

/* -------------------------------------------------------------------------- */
/* Month counts                                                               */
/* -------------------------------------------------------------------------- */

/** How many days of `month`, up to day number `throughDay`, were no-spend or bills-only. */
private fun countStreakDaysInMonth(days: List<StreakDay>, month: YearMonth, throughDay: Int): Int {
    var count = 0
    for (day in days) {
        if (YearMonth.from(day.date) == month && day.date.dayOfMonth <= throughDay && isStreakDay(day.status)) count++
    }
    return count
}

/**
 * Last month's count up to the same day number as `countedThrough` ("Oct 12" → Sep 1 to Sep 12), so a
 * half-finished month is compared fairly. A short month is cut at its last day (Mar 31 → Feb 28). Null when
 * the history begins partway through last month, because then the two months can't be compared.
 */
private fun lastMonthSamePoint(days: List<StreakDay>, today: LocalDate, countedThrough: LocalDate): Int? {
    val lastMonth = YearMonth.from(today).minusMonths(1)
    if (days[0].date > lastMonth.atDay(1)) return null
    val throughDay = minOf(countedThrough.dayOfMonth, lastMonth.lengthOfMonth())
    return countStreakDaysInMonth(days, lastMonth, throughDay)
}

/* -------------------------------------------------------------------------- */
/* One streak per category                                                    */
/* -------------------------------------------------------------------------- */

/**
 * A streak for each spending category you have bought from at least three times, biggest current
 * streak first (ties: longer best streak, then name). Categories that aren't a choice are left out.
 *
 * categoryStreaks(database, today)
 *   → [CategoryStreak("Dining Out", "Food", current = StreakRun(3, 2026-10-13, 2026-10-15), best = …, lastSpentDate = …)]
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 */
fun categoryStreaks(database: Database, today: LocalDate): List<CategoryStreak> {
    // Count the purchases in each category (a split transaction counts once for every category it holds).
    val purchaseCounts = LinkedHashMap<String, Int>()
    for (transaction in database.transactions) {
        if (transaction.status == TransactionStatus.REVERSED) continue

        val categoriesBought = LinkedHashSet<String>()
        for (part in transaction.parts) {
            if (part.kind.isSpending && part.amount < 0) categoriesBought.add(part.category)
        }
        for (category in categoriesBought) {
            purchaseCounts[category] = (purchaseCounts[category] ?: 0) + 1
        }
    }

    val context = prepare(database, today)
    val rows = mutableListOf<CategoryStreak>()
    for ((category, count) in purchaseCounts) {
        val details = database.categories[category]
        if (details == null || details.kind != Kind.SPEND) continue
        if (category in CATEGORIES_THAT_ARE_NOT_A_CHOICE || count < FEWEST_PURCHASES_FOR_A_CATEGORY) continue

        val history = historyFor(context, category)
        rows.add(
            CategoryStreak(
                category = category,
                group = database.groupOf(category),
                current = history.current,
                best = history.best,
                lastSpentDate = history.lastSpentDate,
            ),
        )
    }

    // sortedWith is stable, like the website's sort.
    return rows.sortedWith { first, second ->
        if (first.current.length != second.current.length) {
            second.current.length - first.current.length
        } else if (first.best.length != second.best.length) {
            second.best.length - first.best.length
        } else {
            compareNames(first.category, second.category)
        }
    }
}

/**
 * Orders two names the way the website's `localeCompare` does for everyday names: letters without regard to
 * case first ("apple" before "Zebra"), and when two names differ only in case, the lower-case one first.
 * (Plain string comparison would put every capital letter before every small one.)
 */
private fun compareNames(first: String, second: String): Int {
    val ignoringCase = first.lowercase().compareTo(second.lowercase())
    if (ignoringCase != 0) return ignoringCase

    // Same letters: the first place they differ in case decides, small letter first.
    for (index in first.indices) {
        if (first[index] != second[index]) return if (first[index].isLowerCase()) -1 else 1
    }
    return 0
}

/* -------------------------------------------------------------------------- */
/* Small helpers the screens share                                            */
/* -------------------------------------------------------------------------- */

/** The newest no-spend or bills-only day in the history, or null. Used for "Your last no-spend day was Oct 12". */
fun lastStreakDayIn(history: StreakHistory): LocalDate? {
    for (day in history.days.asReversed()) {
        if (isStreakDay(day.status)) return day.date
    }
    return null
}
