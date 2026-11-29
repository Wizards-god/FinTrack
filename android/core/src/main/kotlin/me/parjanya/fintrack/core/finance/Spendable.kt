// "How much can I spend right now?" and "how long will it last?"
// The same as public/js/finance/spendable.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Account
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate

/** Cash in a bank account. The available balance, when the bank gives one, already has pending debits taken out. */
fun cashIn(account: Account): Double = account.available ?: account.balance

/** What you owe on a card. Its balance is negative when you owe money, so flip it (and never below zero). */
fun amountOwed(card: Account): Double = maxOf(0.0, -card.balance)

data class SpendableMoney(
    val bankAccounts: List<Account>,
    val creditCards: List<Account>,
    /** Cash across the bank accounts. */
    val cash: Double,
    /** Owed across the cards. */
    val owed: Double,
    /** Cash minus owed. */
    val spendable: Double,
)

/**
 * Spendable = cash across your bank accounts − what you owe on your cards.
 * Spend up to this and you can still pay every card off in full. Money already moved into
 * investments lives outside these accounts, so it never counts.
 */
fun spendableMoney(database: Database): SpendableMoney {
    val bankAccounts = database.accounts.values.filter { account -> !account.isCreditCard }
    val creditCards = database.accounts.values.filter { account -> account.isCreditCard }

    val cash = roundToCents(bankAccounts.sumOf(::cashIn))
    val owed = roundToCents(creditCards.sumOf(::amountOwed))
    return SpendableMoney(bankAccounts, creditCards, cash, owed, spendable = roundToCents(cash - owed))
}

data class BurnRate(
    /** Money that left your bank accounts for regular purchases and card bills over the window. */
    val total: Double,
    /** The one-time money taken out of the count, for the "not counting $X one-time" note. */
    val oneTime: Double,
    val perDay: Double,
    val days: Int,
    val start: LocalDate,
    val end: LocalDate,
)

/**
 * Money that left your bank accounts for regular purchases and card bills over the last `days` days, ending today.
 * Card charges count when you pay the card, not when you swipe, so nothing is counted twice.
 * Transfers between your own accounts, tuition and investing aren't counted at all.
 *
 * One-time purchases are left out, so one big trip doesn't make the money look like it runs out in days:
 *   - one made straight from a bank account is simply not counted;
 *   - one put on the card is inside a later card payment, so that payment is reduced by the one-time money it
 *     paid off. See [oneTimePaidByCardPayments] for how the payments and the charges are matched up.
 */
fun recentBurnRate(database: Database, today: LocalDate, days: Int = 30): BurnRate {
    val end = today
    val start = today.minusDays((days - 1).toLong())

    var regularPurchases = 0.0 // bank purchases, one-time ones left out
    var cardPayments = 0.0
    var bankOneTime = 0.0
    for (transaction in database.transactions) {
        // A cancelled (reversed) one never left your accounts.
        if (transaction.date < start || transaction.date > end || transaction.status == TransactionStatus.REVERSED) continue
        val account = database.accounts[transaction.accountId]
        if (account != null && account.isCreditCard) continue

        for (part in transaction.parts) {
            if (part.kind.isOneTime) bankOneTime += -part.amount
            else if (part.kind.isSpending) regularPurchases += -part.amount
            else if (part.kind == Kind.CARD_PAYMENT && part.amount < 0) cardPayments += -part.amount
        }
    }

    // Never more than the window's card payments, so the pace can't go below zero.
    val removedFromCardPayments = minOf(oneTimePaidByCardPayments(database, start, end), cardPayments)
    val total = roundToCents(maxOf(regularPurchases + cardPayments - removedFromCardPayments, 0.0))
    val oneTime = roundToCents(maxOf(bankOneTime, 0.0) + removedFromCardPayments)
    return BurnRate(total = total, oneTime = oneTime, perDay = roundToCents(total / days), days = days, start = start, end = end)
}

/**
 * A card charge, refund, other credit or payment, for matching payments to charges. `order` puts the same day's
 * events in order: -1 what was owed before the first itemized charge, 0 a charge, 1 a refund or other credit,
 * 2 a payment.
 */
private class CardEvent(
    val date: LocalDate,
    val cardId: String,
    val order: Int,
    val amount: Double,
    val oneTime: Boolean = false,
    /** For a refund: it takes back an unpaid charge of its own kind before it pays the oldest ones. */
    val isRefund: Boolean = false,
    /** For a payment: made from your bank accounts inside the window, so the one-time money it reaches counts. */
    val counted: Boolean = false,
)

/** A charge on a card not paid yet. */
private class UnpaidCharge(var amount: Double, val oneTime: Boolean)

/**
 * How much of the card payments made from `start` to `end` went to one-time card charges.
 *
 * A card payment pays the card's oldest charges first, regular and one-time alike, the way a statement does:
 * paying last month's bill pays last month's charges, not this week's flight. So each card's history is walked
 * in date order, from what was owed before its first itemized charge, keeping a queue of the charges not paid
 * yet. A charge joins the end of the queue (anything else that adds to what you owe, such as interest, is a
 * regular charge); a refund takes back the newest unpaid charge of its own kind (one-time or regular), and what
 * is left of it pays the oldest charges, as any other credit (such as a reward) does; a payment pays from the
 * front. What was owed then is dated the first day the screenshots cover, so a payment from before that day was
 * already taken off it and pays nothing here. The one-time money that the payments made inside the window reached is what's counted.
 * So a one-time charge still owed takes nothing off, and one a payment before the window paid isn't taken off
 * again. A payment bigger than the card's known charges pays charges the screenshots haven't shown yet, which
 * are regular. A payment that doesn't say which card it paid goes to the card the screenshots follow (or the
 * first card there is). On the same day, charges come first, then refunds and other credits, then payments.
 */
private fun oneTimePaidByCardPayments(database: Database, start: LocalDate, end: LocalDate): Double {
    val cardIds = database.accounts.values.filter { account -> account.isCreditCard }.map { account -> account.id }
    if (cardIds.isEmpty()) return 0.0
    val followedCard = database.card?.takeIf { card -> card.accountId in cardIds }
    val unnamedCardId = followedCard?.accountId ?: cardIds.first()

    // Oldest first, so the same day's charges keep their order (the list is newest first).
    val events = mutableListOf<CardEvent>()
    // What was owed before the first itemized charge: the oldest charge of all, and regular.
    if (followedCard != null && followedCard.openingOwed > 0) {
        val since = runCatching { LocalDate.parse(followedCard.itemizedSince) }.getOrDefault(LocalDate.MIN)
        events += CardEvent(since, followedCard.accountId, order = -1, amount = followedCard.openingOwed)
    }
    for (transaction in database.transactions.asReversed()) {
        if (transaction.date > end || transaction.status == TransactionStatus.REVERSED) continue
        val account = database.accounts[transaction.accountId]
        val onCard = account != null && account.isCreditCard
        val date = transaction.date

        if (!onCard) {
            // A payment seen from the bank's side: money that left your accounts toward a card.
            for (part in transaction.parts) {
                if (part.kind != Kind.CARD_PAYMENT || part.amount >= 0) continue
                val paidCardId = if (transaction.counterpartyId in cardIds) transaction.counterpartyId else unnamedCardId
                events += CardEvent(date, paidCardId, order = 2, amount = -part.amount, counted = date >= start)
            }
            continue
        }

        val cardId = transaction.accountId
        // A payment seen only from the card's side (its bank half isn't in the data) still pays the card, though
        // the money didn't leave your accounts, so it is never counted.
        val otherHalfIsHere = transaction.pairedId.isNotEmpty() && transaction.pairedId in database.transactionsById
        for (part in transaction.parts) {
            val oneTime = part.kind.isOneTime
            if (oneTime || part.kind.isSpending) {
                if (part.amount < 0) events += CardEvent(date, cardId, order = 0, amount = -part.amount, oneTime = oneTime)
                else if (part.amount > 0) events += CardEvent(date, cardId, order = 1, amount = part.amount, oneTime = oneTime, isRefund = true)
            } else if (part.kind == Kind.CARD_PAYMENT) {
                if (part.amount > 0 && !otherHalfIsHere) events += CardEvent(date, cardId, order = 2, amount = part.amount)
            } else if (part.kind != Kind.VOID) {
                if (part.amount < 0) events += CardEvent(date, cardId, order = 0, amount = -part.amount)
                else if (part.amount > 0) events += CardEvent(date, cardId, order = 1, amount = part.amount)
            }
        }
    }
    // A stable sort, as the website's: by day, then in the same day's order.
    events.sortWith(compareBy<CardEvent> { it.date }.thenBy { it.order })

    // Each card's unpaid charges, oldest first.
    val unpaid = cardIds.associateWith { mutableListOf<UnpaidCharge>() }

    var oneTimePaidInWindow = 0.0
    fun payFromFront(queue: MutableList<UnpaidCharge>, amount: Double, counted: Boolean) {
        var left = amount
        while (left > 0 && queue.isNotEmpty()) {
            val oldest = queue.first()
            val used = minOf(oldest.amount, left)
            oldest.amount -= used
            left -= used
            if (counted && oldest.oneTime) oneTimePaidInWindow += used
            if (oldest.amount <= 0) queue.removeAt(0)
        }
    }

    for (event in events) {
        val queue = unpaid.getValue(event.cardId)
        when {
            event.order <= 0 -> queue += UnpaidCharge(event.amount, event.oneTime)
            event.order == 1 && !event.isRefund -> payFromFront(queue, event.amount, counted = false)
            event.order == 1 -> {
                // Take back the newest unpaid charge of the same kind first; anything left is a credit on the card.
                var left = event.amount
                for (index in queue.indices.reversed()) {
                    if (left <= 0) break
                    if (queue[index].oneTime != event.oneTime) continue
                    val used = minOf(queue[index].amount, left)
                    queue[index].amount -= used
                    left -= used
                }
                queue.removeAll { charge -> charge.amount <= 0 }
                payFromFront(queue, left, counted = false)
            }
            else -> payFromFront(queue, event.amount, event.counted)
        }
    }
    return oneTimePaidInWindow
}
