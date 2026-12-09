// Everything about one place you buy from: how much you've spent there, how often you go, how that
// changed month by month, and where it ranks among all the places you spend money.
// The merchant page is drawn from this. The same as public/js/finance/merchants.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.median
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Characters JavaScript's encodeURIComponent leaves alone besides letters and digits. */
private const val UNESCAPED_PUNCTUATION = "-_.!~*'()"

/**
 * Written the way JavaScript's encodeURIComponent writes it: every character except letters, digits
 * and - _ . ! ~ * ' ( ) becomes %XX bytes (UTF-8), so a space is %20 (not "+", as URLEncoder writes it).
 */
private fun encodeUriComponent(text: String): String {
    val encoded = StringBuilder()
    for (byte in text.toByteArray(Charsets.UTF_8)) {
        val code = byte.toInt() and 0xFF
        val character = code.toChar()
        val isPlainCharacter = code < 128 && (character in 'a'..'z' || character in 'A'..'Z' || character in '0'..'9' || character in UNESCAPED_PUNCTUATION)
        if (isPlainCharacter) {
            encoded.append(character)
        } else {
            encoded.append('%').append(code.toString(16).uppercase().padStart(2, '0'))
        }
    }
    return encoded.toString()
}

/**
 * The link to a merchant's page: merchantHref("Mama Z's") → "/merchant?m=mama%20z's".
 * It goes by the merchant key (see merchantKey), so every spelling of the same place opens the same page.
 */
fun merchantHref(merchantName: String): String {
    return "/merchant?m=${encodeUriComponent(merchantKey(merchantName))}"
}

/** One month of spending at a merchant. */
data class MerchantMonth(
    val month: YearMonth,
    val total: Double,
    /** Visits that month: purchases only. */
    val count: Int,
)

/**
 * Everything about one merchant.
 */
data class MerchantDetail(
    val key: String,
    /** The merchant's name and the category most of its spending falls under (and that category's group). */
    val merchant: String,
    val category: String,
    val group: String,
    /** All-time regular spending there, refunds taken off (one-time purchases are not in it). */
    val total: Double,
    /** All-time one-time purchases there, refunds taken off ($0 when there are none). */
    val oneTime: Double,
    /** The same for housing set apart from spending, like the rent paid to a landlord ($0 when none). */
    val housing: Double,
    /** Visits: purchases only (a refund isn't a visit). */
    val count: Int,
    /** A typical purchase, as a plain average and as the middle value. */
    val averageTicket: Double,
    val medianTicket: Double,
    /** The biggest purchase (a transaction), or null. */
    val largest: Transaction?,
    /** The first and the latest visit. */
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    /** Days from one visit to the next, on average (null with fewer than 2 visits). */
    val averageDaysBetween: Double?,
    /** 0..1, this merchant's part of everything you've ever spent. */
    val shareOfSpending: Double,
    /** Rank 1 is the place you've spent the most at, out of merchantCount places (0 for a place with only one-time or housing purchases: it isn't in regular spending). */
    val rank: Int,
    val merchantCount: Int,
    /** One entry for every month in the database, oldest first. */
    val byMonth: List<MerchantMonth>,
    /** Every transaction there, newest first, refunds and cancelled ones included. */
    val transactions: List<Transaction>,
)

/**
 * Everything about one merchant, found by its key, or null when none of your spending matches it.
 */
fun merchantDetail(database: Database, key: String): MerchantDetail? {
    // database.transactions is newest first, so these are too.
    val transactions = database.transactions.filter { transaction -> merchantKey(transaction.merchant) == key }
    val spendingTransactions = transactions.filter { transaction -> countsAsSpending(transaction) }
    val oneTimeTransactions = transactions.filter { transaction -> hasOneTimePart(transaction) }
    val housingTransactions = transactions.filter { transaction -> hasHousingPart(transaction) }
    // One-time and housing purchases are outside regular spending, but a place that only has those still has a page.
    val setApartTransactions = transactions.filter { transaction -> hasOneTimePart(transaction) || hasHousingPart(transaction) }
    if (spendingTransactions.isEmpty() && setApartTransactions.isEmpty()) return null

    // A visit is a transaction that added to spending. Kept oldest first, so the first and last dates are easy to read off.
    val visits = spendingTransactions.filter { transaction -> spendingIn(transaction) > 0 }.reversed()
    val visitAmounts = visits.map { visit -> spendingIn(visit) }

    // A place with only a refund on record has no visits, so its dates come from the refund instead.
    // A place with only one-time or housing purchases has none either, so its dates come from those.
    val datedTransactions = when {
        visits.isNotEmpty() -> visits
        spendingTransactions.isNotEmpty() -> spendingTransactions.reversed()
        else -> setApartTransactions.reversed()
    }
    val firstDate = datedTransactions.first().date
    val lastDate = datedTransactions.last().date

    // Rank and share use the same per-merchant totals as the rest of the app. Every bit of spending
    // belongs to exactly one merchant, so adding up all the merchants gives all-time spending.
    val allMerchants = spendingByMerchant(database, database.transactions)
    val rankIndex = allMerchants.indexOfFirst { merchant -> merchant.key == key }
    val thisMerchant = if (rankIndex >= 0) allMerchants[rankIndex] else onlySetApartMerchant(database, key, setApartTransactions)
    var allTimeSpending = 0.0
    for (merchant in allMerchants) allTimeSpending += merchant.total

    var visitAmountsSum = 0.0
    for (amount in visitAmounts) visitAmountsSum += amount

    return MerchantDetail(
        key = key,
        merchant = thisMerchant.merchant,
        category = thisMerchant.category,
        group = thisMerchant.group,
        total = thisMerchant.total,
        oneTime = roundToCents(oneTimeTransactions.sumOf { transaction -> oneTimeIn(transaction) }),
        housing = roundToCents(housingTransactions.sumOf { transaction -> housingIn(transaction) }),
        count = visits.size,
        averageTicket = if (visits.isNotEmpty()) roundToCents(visitAmountsSum / visits.size) else 0.0,
        medianTicket = roundToCents(median(visitAmounts)),
        largest = biggestPurchase(visits),
        firstDate = firstDate,
        lastDate = lastDate,
        averageDaysBetween = averageDaysBetweenVisits(visits),
        shareOfSpending = if (allTimeSpending > 0) maxOf(thisMerchant.total, 0.0) / allTimeSpending else 0.0,
        rank = rankIndex + 1, // 0 when the place isn't in regular spending at all
        merchantCount = allMerchants.size,
        byMonth = spendingByMonth(database, spendingTransactions),
        transactions = transactions,
    )
}

/** A merchant you only ever bought one-time or housing things from: no regular spending, so it isn't in spendingByMerchant. */
private fun onlySetApartMerchant(database: Database, key: String, setApartTransactions: List<Transaction>): MerchantSpending {
    val newest = setApartTransactions.first()
    val category = newest.wasCategory.ifEmpty { newest.category }
    return MerchantSpending(key = key, merchant = newest.merchant, total = 0.0, count = 0, category = category, group = database.groupOf(category))
}

/**
 * The average gap between visits, in days: the time from the first visit to the last, shared out
 * over the gaps between them. 5 visits across 24 days → 6 days apart. Null with fewer than 2 visits.
 */
private fun averageDaysBetweenVisits(visitsOldestFirst: List<Transaction>): Double? {
    if (visitsOldestFirst.size < 2) return null
    val firstDate = visitsOldestFirst.first().date
    val lastDate = visitsOldestFirst.last().date
    val gapCount = visitsOldestFirst.size - 1
    val daysFromFirstToLast = ChronoUnit.DAYS.between(firstDate, lastDate)
    // Rounded to one decimal place. Math.round rounds halves up, like JavaScript's.
    return Math.round((daysFromFirstToLast.toDouble() / gapCount) * 10) / 10.0
}

/** Spending and visits at this merchant for every month in the database, oldest first. */
private fun spendingByMonth(database: Database, spendingTransactions: List<Transaction>): List<MerchantMonth> {
    // What is added up for one month while the transactions are walked.
    class RunningMonth {
        var total = 0.0
        var count = 0
    }

    val months = LinkedHashMap<YearMonth, RunningMonth>()
    for (month in database.months) months[month] = RunningMonth()

    for (transaction in spendingTransactions) {
        val entry = months[transaction.month] ?: continue
        val spent = spendingIn(transaction)
        entry.total += spent
        if (spent > 0) entry.count++ // only purchases are visits
    }

    return months.map { (month, entry) -> MerchantMonth(month, roundToCents(entry.total), entry.count) }
}
