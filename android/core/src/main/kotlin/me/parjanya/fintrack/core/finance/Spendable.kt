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

data class BurnRate(
    /** Money that left your bank accounts over the window. */
    val total: Double,
    val perDay: Double,
    val days: Int,
    val start: LocalDate,
    val end: LocalDate,
)

/**
 * Money that left your bank accounts for purchases and card bills over the last `days` days, ending today.
 * Card charges count when you pay the card, not when you swipe, so nothing is counted twice.
 * Transfers between your own accounts, tuition and investing aren't counted at all.
 */
fun recentBurnRate(database: Database, today: LocalDate, days: Int = 30): BurnRate {
    val end = today
    val start = today.minusDays((days - 1).toLong())

    var leftYourAccounts = 0.0
    for (transaction in database.transactions) {
        if (transaction.date < start || transaction.date > end) continue
        val account = database.accounts[transaction.accountId]
        if (account != null && account.isCreditCard) continue

        for (part in transaction.parts) {
            // One-time purchases left your account just like any other purchase.
            if (part.kind.isSpending || part.kind.isOneTime) {
                leftYourAccounts += -part.amount
            } else if (part.kind == Kind.CARD_PAYMENT && part.amount < 0) {
                leftYourAccounts += -part.amount
            }
        }
    }

    val total = roundToCents(maxOf(leftYourAccounts, 0.0))
    return BurnRate(total = total, perDay = roundToCents(total / days), days = days, start = start, end = end)
}
