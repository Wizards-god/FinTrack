// Small spending sums that several insights share: how much one transaction added to spending,
// which transactions count as purchases, how purchases group by merchant, and which days count as
// "today" and as the start of the history. The same as public/js/finance/spending.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * What one transaction added to spending. A $12 charge adds 12, a $5 refund takes 5 off (−5),
 * and anything that isn't spending (a transfer, money in, tuition…) adds 0.
 * A split transaction only counts its spending parts.
 */
fun spendingIn(transaction: Transaction): Double {
    var spent = 0.0
    for (part in transaction.parts) {
        if (part.kind.isSpending) spent += -part.amount // a charge is negative in its account, so flip it
    }
    return roundToCents(spent)
}

/**
 * What one transaction added to the one-time total: same signs as [spendingIn] (a charge adds, a refund
 * takes off), but only for the parts of kind one_off. These are kept out of regular spending.
 */
fun oneTimeIn(transaction: Transaction): Double {
    var oneTime = 0.0
    for (part in transaction.parts) {
        if (part.kind.isOneTime) oneTime += -part.amount
    }
    return roundToCents(oneTime)
}

/** True when at least part of the transaction is a one-time purchase (or a refund of one). */
fun hasOneTimePart(transaction: Transaction): Boolean {
    return transaction.parts.any { part -> part.kind.isOneTime }
}

/**
 * What one transaction added to the housing total, set apart from regular spending (see Kinds.kt): the same
 * signs as [spendingIn], but only for the parts of kind HOUSING. Always 0 when housing counts as regular spending.
 */
fun housingIn(transaction: Transaction): Double {
    var housing = 0.0
    for (part in transaction.parts) {
        if (part.kind.isHousing) housing += -part.amount
    }
    return roundToCents(housing)
}

/** True when at least part of the transaction is housing that is set apart (a purchase or a refund). */
fun hasHousingPart(transaction: Transaction): Boolean {
    return transaction.parts.any { part -> part.kind.isHousing }
}

/** True when at least part of the transaction is a purchase or a refund. */
fun countsAsSpending(transaction: Transaction): Boolean {
    return transaction.parts.any { part -> part.kind.isSpending }
}

/** One purchase, with the positive number of dollars it added to spending. */
data class Purchase(
    val transaction: Transaction,
    val amount: Double,
)

/**
 * Every purchase up to `today`, oldest first.
 * Refunds, money in, transfers and cancelled (reversed) charges aren't purchases, so they're left out.
 * One-time purchases and housing set apart are left out too (they're outside regular spending), unless asked for:
 * the duplicate check wants both (a flight or the rent charged twice matters), and the recurring-charge
 * searches want housing (rent comes back every month, so it is one of the bills).
 */
fun purchasesUpTo(
    database: Database,
    today: LocalDate,
    includeOneTime: Boolean = false,
    includeHousing: Boolean = false,
): List<Purchase> {
    val purchases = mutableListOf<Purchase>()

    // database.transactions is newest first; walk it backwards so the list comes out oldest first.
    for (transaction in database.transactions.asReversed()) {
        var amount = spendingIn(transaction)
        if (includeOneTime) amount += oneTimeIn(transaction)
        if (includeHousing) amount += housingIn(transaction)
        amount = roundToCents(amount)
        val isPurchase = amount > 0 && transaction.status != TransactionStatus.REVERSED
        if (isPurchase && transaction.date <= today) purchases.add(Purchase(transaction, amount))
    }

    return purchases
}

/** The purchase that added the most to spending, or null when there were none. */
fun biggestPurchase(transactions: List<Transaction>): Transaction? {
    var biggest: Transaction? = null
    for (transaction in transactions) {
        val current = biggest
        if (current == null || spendingIn(transaction) > spendingIn(current)) biggest = transaction
    }
    return biggest
}

/**
 * The key merchants are grouped by, so "Mama Z's" and "mama z's " count as the same place.
 * The nightly sync already cleans merchant names, so trimming and lower-casing is enough.
 */
fun merchantKey(merchantName: String): String = merchantName.trim().lowercase()

/** Spending at one merchant. */
data class MerchantSpending(
    val key: String,
    val merchant: String,
    val total: Double,
    /** The number of transactions, refunds included. */
    val count: Int,
    /** The category the merchant's spending most often falls under, and that category's group. */
    val category: String,
    val group: String,
)

/** Spending at each merchant, biggest first. */
fun spendingByMerchant(database: Database, transactions: List<Transaction>): List<MerchantSpending> {
    // What is being added up for one merchant while the list is walked.
    class RunningTotal(val merchant: String) {
        var total = 0.0
        var count = 0
        val spentByCategory = LinkedHashMap<String, Double>()
    }

    val merchants = LinkedHashMap<String, RunningTotal>()

    for (transaction in transactions) {
        if (!countsAsSpending(transaction)) continue

        val key = merchantKey(transaction.merchant)
        val merchant = merchants.getOrPut(key) { RunningTotal(transaction.merchant) }
        val spent = spendingIn(transaction)
        merchant.total += spent
        merchant.count++
        merchant.spentByCategory[transaction.category] = (merchant.spentByCategory[transaction.category] ?: 0.0) + abs(spent)
    }

    return merchants
        .map { (key, merchant) ->
            // maxByOrNull keeps the first of equals, the same choice the website's sort makes.
            val mainCategory = merchant.spentByCategory.maxByOrNull { (_, amount) -> amount }?.key ?: "Other"
            MerchantSpending(
                key = key,
                merchant = merchant.merchant,
                total = roundToCents(merchant.total),
                count = merchant.count,
                category = mainCategory,
                group = database.groupOf(mainCategory),
            )
        }
        .sortedByDescending { merchant -> merchant.total }
}

/**
 * The day the numbers are worked out for. Normally that's today. The demo's made-up history stops
 * on the day it was generated, so in the demo "today" is that day instead; otherwise every recent
 * window (the last 7 days, this month's pace…) would be empty.
 *
 * @param realToday today on this phone's calendar
 */
fun referenceDate(database: Database, realToday: LocalDate): LocalDate {
    if (database.source == DataSource.DEMO && database.lastSyncAt.length >= 10) {
        val demoDay = parseDateOrNull(database.lastSyncAt.substring(0, 10))
        if (demoDay != null) return demoDay
    }
    return realToday
}

/**
 * The day of the very first transaction: where the history starts. Null when there are none yet.
 * database.transactions is newest first, so that's the last one's date.
 */
fun firstTransactionDate(database: Database): LocalDate? = database.transactions.lastOrNull()?.date

/**
 * How many days from `from` to `to` (both included) there is data for: days still to come don't count
 * (October counts 16 days on the 16th), and neither do days before the very first transaction (the
 * history may start partway through a month). 0 when none of them do. Spending "per day" divides by this,
 * so a period still under way is per day so far: Compare's periods and the semesters on Insights both use it.
 *
 * @param today the day the numbers are worked out for (see [referenceDate])
 */
fun daysWithData(database: Database, from: LocalDate, to: LocalDate, today: LocalDate): Int {
    val historyStart = firstTransactionDate(database) ?: from
    val firstDayKnown = if (from > historyStart) from else historyStart
    val lastDayGone = if (to < today) to else today
    return if (lastDayGone < firstDayKnown) 0 else (ChronoUnit.DAYS.between(firstDayKnown, lastDayGone) + 1).toInt()
}
