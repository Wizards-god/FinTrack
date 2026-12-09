// Unusual activity worth a second look: a purchase far bigger than usual, a charge that looks doubled,
// and a category running well ahead of its normal pace this month. Each comes with one plain sentence
// saying why, and an id that stays the same across reloads, so a dismissed item stays dismissed.
// The same as public/js/finance/anomalies.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.median
import me.parjanya.fintrack.core.roundToCents
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** How far back unusual activity looks, today included. Insights, Review and the nav badge all use it. */
const val UNUSUAL_WINDOW_DAYS = 60

/* Unusually large purchases */
private const val LARGE_PURCHASE_MINIMUM = 25.0 // under $25 nothing is worth flagging, however unusual for the place
private const val LARGE_PURCHASE_MULTIPLE = 3.0 // at least 3× the usual purchase
private const val MERCHANT_HISTORY_NEEDED = 3 // other charges at the merchant before its "usual" means anything
private const val CATEGORY_HISTORY_NEEDED = 5 // other charges in the category, used when the merchant is new or rare

/* Possible duplicates */
private const val DUPLICATE_WITHIN_DAYS = 3 // a second charge can post a day or two after the first
private const val DUPLICATE_MINIMUM = 5.0 // two $2 bus fares in a row are normal, and a doubled $2 isn't worth your time

// When the same amount turns up 3 or more other times at a merchant, usually only days apart, it's just
// that place's price (a laundry reload, the usual lunch special), and buying it two days running is normal.
// A bill that comes once a month or once a year is different: two of those within 3 days is the classic
// double charge, so it's still reported.
private const val ROUTINE_PRICE_REPEATS = 3
private const val ROUTINE_PRICE_TYPICAL_GAP_DAYS = 7 // "usually days apart": the median gap between charges is a week or less

/* Categories running high */
private const val SURGE_MULTIPLE = 2.0 // at least twice the usual spending by this day of the month…
private const val SURGE_MINIMUM_EXTRA = 30.0 // …and at least $30 more than usual, so small categories don't cry wolf
private const val SURGE_MONTHS_NEEDED = 2 // the category needs spending in 2+ earlier months before we know its usual
private const val SURGE_MONTHS_AVERAGED = 6 // "usual" is the average of (up to) the last 6 complete months

// Nothing is judged in the first week of a month. Shopping comes in lumps (one grocery run is a quarter of
// a month's groceries), so on the 2nd a single ordinary purchase already looks like "4× the usual by now".
private const val SURGE_EARLIEST_DAY = 8

/** Below this a difference between two sums of money is floating-point dust, not a real amount. */
private const val LESS_THAN_HALF_A_CENT = 0.004

private const val MINUTES_IN_AN_HOUR = 60

/** The three kinds of unusual item. `wireName` is the word the website uses for the type. */
enum class AnomalyType(val wireName: String) {
    LARGE("large"),
    DUPLICATE("duplicate"),
    SURGE("surge"),
}

/**
 * One unusual item, with one plain sentence saying why.
 *
 * Ids look like "large:<transaction id>", "duplicate:<id>:<id>" or "surge:2026-10:Entertainment", and
 * never change when the data reloads.
 * Example message: "$189.00 at Campus Bookstore, about 6× the $31.22 you usually spend there."
 */
data class Anomaly(
    val id: String,
    val type: AnomalyType,
    val title: String,
    val message: String,
    val date: LocalDate,
    val amount: Double,
    val category: String,
    /** The purchases the item is about. For a duplicate, oldest first: the second one is the possible extra. */
    val transactionIds: List<String>,
)

/**
 * Everything unusual in the last `lookbackDays` days (today included), newest first.
 *
 * Only spending counts (one-time purchases are left out, except from the duplicate check).
 *
 * Each purchase is explained once, by the most specific item:
 *   1. Duplicates, and purchases that are large for their own merchant, come first.
 *   2. A category only counts as running high if it still does without those purchases
 *      (otherwise one big purchase would show up twice). Regular bills are left out of that check too.
 *   3. A purchase at a new merchant, judged against its whole category, is left out when it's a regular
 *      bill (the recurring list covers it), or when it's part of a category running high this month (the
 *      category item covers it, and names it when it's most of the total). Category items only cover
 *      the current month, so from the 1st of the next month such a purchase shows up on its own.
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 */
fun findAnomalies(database: Database, today: LocalDate, lookbackDays: Int = UNUSUAL_WINDOW_DAYS): List<Anomaly> {
    val firstDayShown = today.minusDays((lookbackDays - 1).toLong())
    val isInWindow = { date: LocalDate -> date >= firstDayShown && date <= today }
    val charges = purchasesUpTo(database, today)

    // Duplicates also look at one-time purchases and housing (a flight or the rent charged twice matters); the other checks don't.
    val chargesWithOneTime = purchasesUpTo(database, today, includeOneTime = true, includeHousing = true)
    val duplicates = possibleDuplicates(chargesWithOneTime, isInWindow, refundedPurchaseIds(database))
    val largePurchases = unusuallyLargePurchases(charges, isInWindow)
    val largeForTheirMerchant = largePurchases.filter { found -> found.comparedWith == ComparedWith.MERCHANT }.map { found -> found.anomaly }
    val largeForTheirCategory = largePurchases.filter { found -> found.comparedWith == ComparedWith.CATEGORY }.map { found -> found.anomaly }

    val alreadyExplained = HashSet<String>()
    for (anomaly in duplicates) alreadyExplained.add(anomaly.transactionIds[1]) // the second (extra) charge of each pair
    for (anomaly in largeForTheirMerchant) alreadyExplained.add(anomaly.transactionIds[0])

    val regularBills = HashSet<String>()
    for (item in findRecurring(database, today)) regularBills.addAll(item.transactionIds)

    val surges = categorySurges(database, today, regularBills, alreadyExplained, isInWindow)
    val partOfASurge = HashSet<String>()
    for (anomaly in surges) partOfASurge.addAll(anomaly.transactionIds)

    val anomalies = mutableListOf<Anomaly>()
    anomalies.addAll(duplicates)
    anomalies.addAll(largeForTheirMerchant)
    anomalies.addAll(surges)
    // Judged against its category, a purchase is left out when something more specific covers it.
    for (anomaly in largeForTheirCategory) {
        val id = anomaly.transactionIds[0]
        if (id !in regularBills && id !in partOfASurge) anomalies.add(anomaly)
    }
    // sortedWith is stable, like the website's sort.
    return anomalies.sortedWith(::newestFirst)
}

/**
 * Ids of the purchases a refund has paid back. The sync links a refund to the charge it returns (its
 * pairedId), so a return followed by a re-buy at the same price isn't a double charge.
 */
private fun refundedPurchaseIds(database: Database): Set<String> {
    val refunded = HashSet<String>()
    for (transaction in database.transactions) {
        val isRefund = spendingIn(transaction) + oneTimeIn(transaction) + housingIn(transaction) < 0
        if (isRefund && transaction.pairedId.isNotEmpty()) refunded.add(transaction.pairedId)
    }
    return refunded
}

/* -------------------------------------------------------------------------- */
/* Unusually large                                                            */
/* -------------------------------------------------------------------------- */

/** What a large purchase was judged against. findAnomalies treats the two differently. */
private enum class ComparedWith { MERCHANT, CATEGORY }

/** One large purchase and what it was compared with. */
private class LargePurchaseFound(val anomaly: Anomaly, val comparedWith: ComparedWith)

/**
 * Purchases of $25 or more that cost at least 3× the usual.
 *
 * "Usual" is the median of the merchant's other charges, when it has at least 3. For a new or rare
 * merchant there's nothing to compare with, so it's the median purchase in the same category instead
 * (at least 5 others needed). The median rather than the average, so one earlier splurge doesn't hide
 * the next one.
 */
private fun unusuallyLargePurchases(charges: List<Purchase>, isInWindow: (LocalDate) -> Boolean): List<LargePurchaseFound> {
    val chargesAtMerchant = charges.groupBy { charge -> merchantKey(charge.transaction.merchant) }
    val chargesInCategory = charges.groupBy { charge -> charge.transaction.category }
    val found = mutableListOf<LargePurchaseFound>()

    for (charge in charges) {
        val transaction = charge.transaction
        val amount = charge.amount
        if (!isInWindow(transaction.date) || amount < LARGE_PURCHASE_MINIMUM) continue

        val otherAmountsAtMerchant = amountsExcept(chargesAtMerchant.getValue(merchantKey(transaction.merchant)), charge)
        val otherAmountsInCategory = amountsExcept(chargesInCategory.getValue(transaction.category), charge)

        val howMuch = "${moneyText(amount)} at ${transaction.merchant}"

        if (otherAmountsAtMerchant.size >= MERCHANT_HISTORY_NEEDED) {
            // The merchant has a history of its own: judge the purchase against that, and only that.
            val usual = median(otherAmountsAtMerchant)
            if (amount >= usual * LARGE_PURCHASE_MULTIPLE) {
                val message = "$howMuch, about ${timesText(amount / usual)} the ${moneyText(usual)} you usually spend there."
                found.add(LargePurchaseFound(largeAnomaly(transaction, amount, message), ComparedWith.MERCHANT))
            }
        } else if (otherAmountsInCategory.size >= CATEGORY_HISTORY_NEEDED) {
            val usual = median(otherAmountsInCategory)
            if (amount >= usual * LARGE_PURCHASE_MULTIPLE) {
                val message = "$howMuch, about ${timesText(amount / usual)} your usual ${transaction.category} purchase of ${moneyText(usual)}."
                found.add(LargePurchaseFound(largeAnomaly(transaction, amount, message), ComparedWith.CATEGORY))
            }
        }
    }

    return found
}

/** The amounts of every charge in the list except `leftOut`. */
private fun amountsExcept(charges: List<Purchase>, leftOut: Purchase): List<Double> {
    val amounts = mutableListOf<Double>()
    for (charge in charges) {
        if (charge !== leftOut) amounts.add(charge.amount) // the very same charge, not merely an equal one
    }
    return amounts
}

private fun largeAnomaly(transaction: Transaction, amount: Double, message: String): Anomaly {
    return Anomaly(
        id = "large:${transaction.id}",
        type = AnomalyType.LARGE,
        title = "Unusually large",
        message = message,
        date = transaction.date,
        amount = roundToCents(amount),
        category = transaction.category,
        transactionIds = listOf(transaction.id),
    )
}

/* -------------------------------------------------------------------------- */
/* Possible duplicates                                                        */
/* -------------------------------------------------------------------------- */

/**
 * Two charges of $5 or more at the same merchant for exactly the same amount, at most 3 days apart.
 * Refunds and cancelled charges never count (they aren't purchases), nor do two transactions the sync
 * already linked to each other, nor a charge a refund has paid back, nor a price you pay there every
 * few days. When three identical charges come close together, each neighbouring pair is reported.
 */
private fun possibleDuplicates(charges: List<Purchase>, isInWindow: (LocalDate) -> Boolean, refundedIds: Set<String>): List<Anomaly> {
    // Grouped by merchant and amount in cents ("pizza palace|1840"), so only exact matches share a group.
    val sameMerchantAndAmount = charges.groupBy { charge ->
        "${merchantKey(charge.transaction.merchant)}|${Math.round(charge.amount * 100)}"
    }
    val found = mutableListOf<Anomaly>()

    for (group in sameMerchantAndAmount.values) {
        if (group.size < 2 || group[0].amount < DUPLICATE_MINIMUM) continue
        if (isRoutinePrice(group)) continue

        // Each group is oldest first (charges are), so neighbours in the list are neighbours in time.
        for (index in 1 until group.size) {
            val first = group[index - 1].transaction
            val second = group[index].transaction
            val areLinked = first.pairedId == second.id || second.pairedId == first.id
            val wasRefunded = first.id in refundedIds || second.id in refundedIds // returned and bought again, or already put right
            val areClose = daysBetween(first.date, second.date) <= DUPLICATE_WITHIN_DAYS
            if (areLinked || wasRefunded || !areClose || !isInWindow(second.date)) continue

            found.add(duplicateAnomaly(first, second, group[index].amount))
        }
    }

    return found
}

/**
 * True when this exact amount is just what the merchant usually charges, and you buy it often: it turns
 * up 3 or more other times, and the usual (median) gap from one charge to the next is a week or less.
 * A monthly $14.99 subscription fails the second test, so a second $14.99 two days later is still reported.
 */
private fun isRoutinePrice(group: List<Purchase>): Boolean {
    val otherTimesThisAmountAppears = group.size - 2
    if (otherTimesThisAmountAppears < ROUTINE_PRICE_REPEATS) return false

    // The group is oldest first, so neighbours in the list are neighbours in time.
    val daysBetweenCharges = mutableListOf<Double>()
    for (index in 1 until group.size) {
        daysBetweenCharges.add(daysBetween(group[index - 1].transaction.date, group[index].transaction.date).toDouble())
    }
    return median(daysBetweenCharges) <= ROUTINE_PRICE_TYPICAL_GAP_DAYS
}

private fun duplicateAnomaly(first: Transaction, second: Transaction, amount: Double): Anomaly {
    // The id uses the two ids in sorted order, so it never depends on which one happens to load first.
    val (lowerId, higherId) = listOf(first.id, second.id).sorted()

    val firstTime = first.time
    val secondTime = second.time
    val whenText = when {
        first.date != second.date -> "on ${formatShortDate(first.date)} and ${formatShortDate(second.date)}"
        firstTime != null && secondTime != null -> "on ${formatShortDate(second.date)}, ${timeApartText(firstTime, secondTime)}"
        else -> "on ${formatShortDate(second.date)}"
    }

    return Anomaly(
        id = "duplicate:$lowerId:$higherId",
        type = AnomalyType.DUPLICATE,
        title = "Possible duplicate",
        message = "Two ${moneyText(amount)} charges at ${second.merchant} $whenText, so you may have been charged twice.",
        date = second.date,
        amount = roundToCents(amount),
        category = second.category,
        transactionIds = listOf(first.id, second.id), // oldest first: the second one is the possible extra
    )
}

/** 19:02 and 19:04 → "2 minutes apart"; 09:10 and 13:40 → "5 hours apart". */
private fun timeApartText(firstTime: LocalTime, secondTime: LocalTime): String {
    val minutesApart = Math.abs(minutesIntoDay(secondTime) - minutesIntoDay(firstTime))
    if (minutesApart == 0) return "at the same minute"
    if (minutesApart < MINUTES_IN_AN_HOUR) return "${countOf(minutesApart, "minute")} apart"
    // Math.round rounds halves up, like JavaScript's: 90 minutes is "2 hours".
    val hoursApart = Math.round(minutesApart.toDouble() / MINUTES_IN_AN_HOUR).toInt()
    return "${countOf(hoursApart, "hour")} apart"
}

/** 13:39 → 819 */
private fun minutesIntoDay(time: LocalTime): Int = time.hour * MINUTES_IN_AN_HOUR + time.minute

/* -------------------------------------------------------------------------- */
/* Categories running high                                                    */
/* -------------------------------------------------------------------------- */

/**
 * Categories running well ahead of usual in the month that contains `today`.
 *
 * "Usual by now" is the category's average monthly spending over the last few complete months, scaled
 * to how far into this month we are: on the 16th of a 31-day month, 16/31 of a usual month. A category
 * is running high when this month so far is at least 2× that and at least $30 more. Nothing is judged
 * before the 8th: until a full week has gone by, one ordinary purchase is enough to look "ahead of pace".
 * A month where refunds outweighed purchases counts as $0.
 *
 * Two kinds of purchase are left out of that check:
 *   - regular bills (the ones findRecurring found), this month and in the earlier months alike. They
 *     arrive on fixed days, so a bill paid on the 5th would make its category look far "ahead of pace"
 *     on the 6th. The recurring list covers them instead.
 *   - purchases in `alreadyExplained` (reported on their own), so one big purchase doesn't also make its
 *     whole category look high. The message still counts these, so its total is what you really spent.
 */
private fun categorySurges(
    database: Database,
    today: LocalDate,
    regularBills: Set<String>,
    alreadyExplained: Set<String>,
    isInWindow: (LocalDate) -> Boolean,
): List<Anomaly> {
    val month = YearMonth.from(today)
    val dayOfMonth = today.dayOfMonth
    if (dayOfMonth < SURGE_EARLIEST_DAY) return emptyList() // too early to tell a surge from one ordinary purchase
    val shareOfMonthGone = dayOfMonth.toDouble() / month.lengthOfMonth()
    val isEverydaySpending = { transaction: Transaction -> transaction.id !in regularBills }

    val earlierMonths = completeMonthsBefore(database, month).takeLast(SURGE_MONTHS_AVERAGED)
    if (earlierMonths.size < SURGE_MONTHS_NEEDED) return emptyList()
    val spentByCategoryEachMonth = earlierMonths.map { earlierMonth ->
        val everydayThatMonth = database.transactions.filter { transaction -> transaction.month == earlierMonth && isEverydaySpending(transaction) }
        summarizeTransactions(database, everydayThatMonth).spentByCategory
    }

    val thisMonthSoFar = database.transactions.filter { transaction -> transaction.month == month && transaction.date <= today }
    val everydaySoFar = thisMonthSoFar.filter(isEverydaySpending)
    val notYetExplained = everydaySoFar.filter { transaction -> transaction.id !in alreadyExplained }
    val spentSoFar = summarizeTransactions(database, everydaySoFar).spentByCategory
    val spentSoFarNotYetExplained = summarizeTransactions(database, notYetExplained).spentByCategory
    val spentSoFarWithBills = summarizeTransactions(database, thisMonthSoFar).spentByCategory

    val found = mutableListOf<Anomaly>()
    for ((category, spent) in spentSoFar) {
        // A month where refunds outweighed purchases counts as $0, not less. Otherwise refunds for things bought
        // before the history began could push "usual" to zero or below, and nothing compares with that.
        val spentEachEarlierMonth = spentByCategoryEachMonth.map { spentByCategory ->
            maxOf(0.0, roundToCents(spentByCategory[category] ?: 0.0))
        }
        val monthsWithSpending = spentEachEarlierMonth.count { amount -> amount > 0 }
        if (monthsWithSpending < SURGE_MONTHS_NEEDED) continue

        var totalOfEarlierMonths = 0.0
        for (amount in spentEachEarlierMonth) totalOfEarlierMonths += amount
        val usualMonth = totalOfEarlierMonths / spentEachEarlierMonth.size // months with $0 count too
        val usualByNow = usualMonth * shareOfMonthGone
        val unexplained = spentSoFarNotYetExplained[category] ?: 0.0
        val isRunningHigh = unexplained >= usualByNow * SURGE_MULTIPLE && unexplained - usualByNow >= SURGE_MINIMUM_EXTRA
        if (!isRunningHigh) continue

        val billsLeftOut = (spentSoFarWithBills[category] ?: 0.0) - spent > LESS_THAN_HALF_A_CENT
        val surge = surgeAnomaly(month, dayOfMonth, category, spent, usualByNow, billsLeftOut, everydaySoFar)
        if (isInWindow(surge.date)) found.add(surge)
    }

    return found
}

/**
 * Months before `month` that the history covers from the 1st. The first month of data usually starts
 * partway through (the history began on the 3rd, say), and counting it would make "usual" look too low.
 */
private fun completeMonthsBefore(database: Database, month: YearMonth): List<YearMonth> {
    val historyStart = firstTransactionDate(database) ?: return emptyList()
    return database.months.filter { earlierMonth -> earlierMonth < month && earlierMonth.atDay(1) >= historyStart }
}

/**
 * The item for one category running high, e.g. "$103.05 on Entertainment so far in October (mostly
 * $85.00 at Ticket Hub), about 4× the $25.39 you usually spend by day 16."
 */
private fun surgeAnomaly(
    month: YearMonth,
    dayOfMonth: Int,
    category: String,
    spent: Double,
    usualByNow: Double,
    billsLeftOut: Boolean,
    transactions: List<Transaction>,
): Anomaly {
    // This month's purchases in the category (newest first, like database.transactions) and the biggest one.
    val inCategory = transactions.filter { transaction -> spentInCategory(transaction, category) > 0 }
    var biggest: Transaction? = null
    var biggestAmount = 0.0
    for (transaction in inCategory) {
        val amount = spentInCategory(transaction, category)
        if (amount > biggestAmount) {
            biggest = transaction
            biggestAmount = amount
        }
    }

    // Side notes in brackets: the biggest purchase when it's at least half of the total (then it's the
    // story), and a reminder when regular bills were left out (so the total won't match the category's).
    val sideNotes = mutableListOf<String>()
    if (biggest != null && inCategory.size == 1) {
        sideNotes.add("all at ${biggest.merchant}")
    } else if (biggest != null && biggestAmount >= spent / 2) {
        sideNotes.add("mostly ${moneyText(biggestAmount)} at ${biggest.merchant}")
    }
    if (billsLeftOut) sideNotes.add("not counting regular bills")
    val inBrackets = if (sideNotes.isNotEmpty()) " (${sideNotes.joinToString("; ")})" else ""
    val byWhen = if (dayOfMonth == month.lengthOfMonth()) "in a whole month" else "by day $dayOfMonth"

    return Anomaly(
        id = "surge:$month:$category",
        type = AnomalyType.SURGE,
        title = "Category running high",
        message = "${moneyText(spent)} on $category so far in ${formatMonthName(month)}$inBrackets, " +
            "about ${timesText(spent / usualByNow)} the ${moneyText(usualByNow)} you usually spend $byWhen.",
        date = inCategory.firstOrNull()?.date ?: month.atDay(1),
        amount = roundToCents(spent),
        category = category,
        transactionIds = inCategory.map { transaction -> transaction.id },
    )
}

/** How much of one transaction was spending in this category (a split can spread across categories). */
private fun spentInCategory(transaction: Transaction, category: String): Double {
    var spent = 0.0
    for (part in transaction.parts) {
        if (part.category == category && part.kind.isSpending) spent += -part.amount // charges are negative, so flip
    }
    return spent
}

/* -------------------------------------------------------------------------- */
/* Small helpers                                                              */
/* -------------------------------------------------------------------------- */

/** Newest first; items on the same day keep a fixed order (by id), so the list doesn't shuffle between reloads. */
private fun newestFirst(a: Anomaly, b: Anomaly): Int {
    if (a.date != b.date) return if (a.date < b.date) 1 else -1
    return compareIdsLikeTheWebsite(a.id, b.id)
}

/** 5.7 → "6×". Rounded, because "about 5.7×" is more precise than anyone needs. */
private fun timesText(ratio: Double): String = "${Math.round(ratio)}×"

/**
 * An amount as dollars and cents for a sentence. Like formatMoney, except that a half cent is rounded up the
 * way the website does it: JavaScript rounds the number as it is written (14.075 → "$14.08"), while Java's
 * formatter looks at the number's exact binary value, which can sit a hair under the half (14.075 → "$14.07").
 * Amounts like these come up when a "usual" is worked out as the average of two cent amounts.
 */
private fun moneyText(amount: Double): String {
    val roundedToCents = BigDecimal(amount.toString()).setScale(2, RoundingMode.HALF_UP)
    return formatMoney(roundedToCents.toDouble())
}

/** Whole days from one calendar day to another; negative when `to` comes first. */
private fun daysBetween(from: LocalDate, to: LocalDate): Int = ChronoUnit.DAYS.between(from, to).toInt()

/* -------------------------------------------------------------------------- */
/* Putting ids in order the way JavaScript's localeCompare does               */
/* -------------------------------------------------------------------------- */

// The website orders ids with localeCompare, which is not plain alphabetical order: punctuation comes before
// digits, digits before letters, upper and lower case letters sort together (a, A, b, B), an accent only
// breaks a tie between otherwise equal letters (e, é, f), and the case breaks the last ties. So
// "duplicate:t1:t2" comes before "duplicate:t10:t2" (':' sorts before '0'), where a plain text comparison
// would put it after.
// This is every printable ASCII character in the order localeCompare puts them (found by sorting them with
// it), with letters in lower case. Ids are plain ASCII in practice. Accented Latin letters are understood too
// (an accent is split off its letter); any other character sorts after all of these, by its code, which is
// only an approximation of what the website does.
private const val ORDER_OF_ASCII_CHARACTERS = " _-,;:!?.'\"()[]{}@*/\\&#%`^+<=>|~$0123456789abcdefghijklmnopqrstuvwxyz"

/** One letter (or other character) of an id: what it is without its accents, and the accents that sat on it. */
private class IdCharacter(val base: Char, val accents: String)

/** An id as a list of characters with their accents split off ("é" is an "e" with an acute accent). */
private fun idCharactersOf(id: String): List<IdCharacter> {
    val characters = mutableListOf<IdCharacter>()
    val decomposed = Normalizer.normalize(id, Normalizer.Form.NFD)
    for (character in decomposed) {
        val isAccent = Character.getType(character) == Character.NON_SPACING_MARK.toInt()
        if (isAccent && characters.isNotEmpty()) {
            val previous = characters.removeAt(characters.size - 1)
            characters.add(IdCharacter(previous.base, previous.accents + character))
        } else {
            characters.add(IdCharacter(character, ""))
        }
    }
    return characters
}

/** Where a character comes in the ordering: letters ignore their case, as the first pass does. */
private fun orderOf(character: Char): Int {
    val position = ORDER_OF_ASCII_CHARACTERS.indexOf(character.lowercaseChar())
    return if (position >= 0) position else ORDER_OF_ASCII_CHARACTERS.length + character.code
}

/**
 * Compares two ids the way the website's `a.localeCompare(b)` does: negative when `a` comes first, positive
 * when `b` does, 0 when they are the same.
 * It goes in three passes, and a later one only matters when the earlier ones find no difference:
 *   1. the characters, ignoring case and accents (a shorter text that is the start of a longer one comes first);
 *   2. the accents: at the first character where they differ, the one without an accent comes first;
 *   3. the case: at the first letter that differs, the lower case one comes first.
 */
fun compareIdsLikeTheWebsite(a: String, b: String): Int {
    val aCharacters = idCharactersOf(a)
    val bCharacters = idCharactersOf(b)
    val sharedLength = minOf(aCharacters.size, bCharacters.size)

    for (index in 0 until sharedLength) {
        val difference = orderOf(aCharacters[index].base) - orderOf(bCharacters[index].base)
        if (difference != 0) return if (difference < 0) -1 else 1
    }
    if (aCharacters.size != bCharacters.size) return if (aCharacters.size < bCharacters.size) -1 else 1

    for (index in 0 until sharedLength) {
        val aAccents = aCharacters[index].accents
        val bAccents = bCharacters[index].accents
        if (aAccents == bAccents) continue
        if (aAccents.isEmpty()) return -1
        if (bAccents.isEmpty()) return 1
        return if (aAccents < bAccents) -1 else 1
    }

    for (index in 0 until sharedLength) {
        val aBase = aCharacters[index].base
        val bBase = bCharacters[index].base
        if (aBase == bBase) continue
        return if (aBase.isLowerCase()) -1 else 1
    }
    return 0
}
