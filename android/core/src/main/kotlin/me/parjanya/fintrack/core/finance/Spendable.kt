// "How much can I spend right now?" and "how long will it last?"
// The same as public/js/finance/spendable.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Account
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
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

/** How far before the window a one-time card charge can sit and still be paid off inside it (a card bill covers about a month of charges). */
private const val CARD_CHARGE_LOOKBACK_DAYS = 35L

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
 *     paid off. See [oneTimePaidOffByCardPayments] for how the payments and the charges are matched up.
 */
fun recentBurnRate(database: Database, today: LocalDate, days: Int = 30): BurnRate {
    val end = today
    val start = today.minusDays((days - 1).toLong())

    var regularPurchases = 0.0 // bank purchases, one-time ones left out
    var cardPayments = 0.0
    var bankOneTime = 0.0
    for (transaction in database.transactions) {
        if (transaction.date < start || transaction.date > end) continue
        val account = database.accounts[transaction.accountId]
        if (account != null && account.isCreditCard) continue

        for (part in transaction.parts) {
            if (part.kind.isOneTime) bankOneTime += -part.amount
            else if (part.kind.isSpending) regularPurchases += -part.amount
            else if (part.kind == Kind.CARD_PAYMENT && part.amount < 0) cardPayments += -part.amount
        }
    }

    // Never more than the window's card payments, so the pace can't go below zero.
    val removedFromCardPayments = minOf(oneTimePaidOffByCardPayments(database, start, end), cardPayments)
    val total = roundToCents(maxOf(regularPurchases + cardPayments - removedFromCardPayments, 0.0))
    val oneTime = roundToCents(maxOf(bankOneTime, 0.0) + removedFromCardPayments)
    return BurnRate(total = total, oneTime = oneTime, perDay = roundToCents(total / days), days = days, start = start, end = end)
}

/** A one-time charge or refund on a card (`payment` null), or a payment to a card (`cardId` null when it names none). */
private class CardEvent(val date: LocalDate, val cardId: String?, val oneTime: Double, val payment: Double?)

/**
 * How much of the card payments made from `start` to `end` went to one-time card charges.
 *
 * Each card's one-time money still owed is followed day by day: a one-time charge adds to it, a refund of one
 * takes off (never below zero), and each payment to the card uses it up first, as far as the payment goes.
 * Only what the payments inside the window use up is counted. So:
 *   - a one-time charge made after the last payment isn't paid yet (it is in what you owe on the card), and
 *     takes nothing off;
 *   - a payment made before the window uses up the one-time charges it paid, so they aren't taken off again;
 *   - one card's one-time charges never reduce a payment to another card.
 * The charges looked at start 35 days before the window, so a payment early in the window that covers last
 * month's one-time charge is reduced too. A payment that doesn't say which card it paid can use up any card's.
 * On the same day, charges come first (a payment that day may well include them), then refunds (so a refund
 * always finds its charge, whatever the times), then payments that name their card, then payments that don't.
 */
/** Where an event goes among the same day's: charges, refunds, payments to a named card, then other payments. */
private fun sameDayOrder(event: CardEvent): Int = when {
    event.payment == null -> if (event.oneTime >= 0) 0 else 1
    event.cardId != null -> 2
    else -> 3
}

private fun oneTimePaidOffByCardPayments(database: Database, start: LocalDate, end: LocalDate): Double {
    val from = start.minusDays(CARD_CHARGE_LOOKBACK_DAYS)
    val events = mutableListOf<CardEvent>()
    for (transaction in database.transactions) {
        if (transaction.date < from || transaction.date > end) continue
        val account = database.accounts[transaction.accountId]
        val onCard = account != null && account.isCreditCard

        for (part in transaction.parts) {
            if (onCard && part.kind.isOneTime) {
                events += CardEvent(transaction.date, transaction.accountId, oneTime = -part.amount, payment = null)
            } else if (!onCard && part.kind == Kind.CARD_PAYMENT && part.amount < 0) {
                val paidCard = database.accounts[transaction.counterpartyId]
                val cardId = if (paidCard != null && paidCard.isCreditCard) transaction.counterpartyId else null
                events += CardEvent(transaction.date, cardId, oneTime = 0.0, payment = -part.amount)
            }
        }
    }
    // A stable sort, as the website's: by day, then in the same day's order.
    events.sortWith(compareBy<CardEvent> { it.date }.thenBy(::sameDayOrder))

    val stillOwed = LinkedHashMap<String, Double>() // card id → one-time money on it not yet paid off, in first-seen order
    var paidOffInWindow = 0.0
    for (event in events) {
        val payment = event.payment
        if (payment == null) {
            val cardId = event.cardId ?: continue
            stillOwed[cardId] = maxOf((stillOwed[cardId] ?: 0.0) + event.oneTime, 0.0)
            continue
        }
        var left = payment
        for (entry in stillOwed.entries) {
            if (left <= 0) break
            if (event.cardId != null && entry.key != event.cardId) continue
            val used = minOf(entry.value, left)
            entry.setValue(entry.value - used)
            left -= used
            if (event.date >= start) paidOffInWindow += used
        }
    }
    return paidOffInWindow
}
