// Money moving between your own accounts: transfers, card payments and investing.
// The same as public/js/finance/moves.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import kotlin.math.abs

/** Kinds that only move your own money from one place to another: between accounts, onto the card, into investments. */
val MOVE_KINDS: Set<Kind> = setOf(Kind.TRANSFER, Kind.CARD_PAYMENT, Kind.INVEST)

/** All the moves along one route: from one account (or outside place) to another. */
data class AccountMove(
    /** Account ids; an outside place such as a brokerage has an id too (see Database.accountName). */
    val from: String,
    val to: String,
    /** The kind of the first move found on this route. */
    val kind: Kind,
    val total: Double,
    val count: Int,
    val lastDate: LocalDate,
)

/**
 * Groups moves by route (from → to), e.g. "Demo Checking → Demo Card, 3 times, $461", biggest first.
 * A transfer appears twice in the data, once in each account. When both halves are present,
 * only the outgoing half is counted, so every move counts once.
 */
fun movesBetweenAccounts(database: Database, transactions: List<Transaction>): List<AccountMove> {
    // What is added up for one route while the transactions are walked.
    class RunningMove(val from: String, val to: String, val kind: Kind, var lastDate: LocalDate) {
        var total = 0.0
        var count = 0
    }

    val movesByRoute = LinkedHashMap<String, RunningMove>()

    for (transaction in transactions) {
        if (transaction.kind !in MOVE_KINDS || transaction.counterpartyId.isEmpty()) continue

        val otherHalfIsHere = transaction.pairedId.isNotEmpty() && database.transactionsById.containsKey(transaction.pairedId)
        if (otherHalfIsHere && transaction.amount > 0) continue

        val leftThisAccount = transaction.amount < 0
        val from = if (leftThisAccount) transaction.accountId else transaction.counterpartyId
        val to = if (leftThisAccount) transaction.counterpartyId else transaction.accountId

        val route = "$from>$to"
        val move = movesByRoute.getOrPut(route) { RunningMove(from, to, transaction.kind, transaction.date) }
        move.total = roundToCents(move.total + abs(transaction.amount))
        move.count++
        if (transaction.date > move.lastDate) move.lastDate = transaction.date
    }

    return movesByRoute.values
        .map { move -> AccountMove(move.from, move.to, move.kind, move.total, move.count, move.lastDate) }
        .sortedByDescending { move -> move.total }
}
