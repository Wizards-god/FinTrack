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
 *   - one put on the card is inside the card payments, so those payments are reduced by the one-time card
 *     money (charges minus refunds), never by more than the card payments of the window, and never below zero.
 *     A one-time charge that isn't paid yet is already in what you owe on the card, so nothing is left to remove.
 * The card charges looked at start 35 days before the window, so a payment early in the window that covers
 * last month's one-time charge is reduced too.
 */
fun recentBurnRate(database: Database, today: LocalDate, days: Int = 30): BurnRate {
    val end = today
    val start = today.minusDays((days - 1).toLong())
    val cardChargesFrom = start.minusDays(CARD_CHARGE_LOOKBACK_DAYS)

    var regularPurchases = 0.0 // bank purchases, one-time ones left out
    var cardPayments = 0.0
    var bankOneTime = 0.0
    var cardOneTime = 0.0 // one-time charges (minus refunds) on the card, from 35 days before the window
    for (transaction in database.transactions) {
        if (transaction.date > end) continue
        val account = database.accounts[transaction.accountId]
        val onCard = account != null && account.isCreditCard
        val inWindow = transaction.date >= start

        for (part in transaction.parts) {
            if (part.kind.isOneTime) {
                if (onCard && transaction.date >= cardChargesFrom) cardOneTime += -part.amount
                else if (!onCard && inWindow) bankOneTime += -part.amount
            } else if (!onCard && inWindow) {
                if (part.kind.isSpending) regularPurchases += -part.amount
                else if (part.kind == Kind.CARD_PAYMENT && part.amount < 0) cardPayments += -part.amount
            }
        }
    }

    val removedFromCardPayments = minOf(maxOf(cardOneTime, 0.0), cardPayments)
    val total = roundToCents(maxOf(regularPurchases + cardPayments - removedFromCardPayments, 0.0))
    val oneTime = roundToCents(maxOf(bankOneTime, 0.0) + removedFromCardPayments)
    return BurnRate(total = total, oneTime = oneTime, perDay = roundToCents(total / days), days = days, start = start, end = end)
}
