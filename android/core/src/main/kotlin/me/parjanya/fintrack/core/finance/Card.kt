// The credit card has no bank feed, so its history comes from your screenshots. This checks how
// much of what went on the card the screenshots have itemized so far.
// The same as public/js/finance/card.js.
//
// The idea: what you owe now = (everything charged) − (everything paid or credited).
// Turn it around and the payments plus what you still owe tell you what must have been charged,
// whether or not a screenshot has shown each charge yet.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.CardSnapshot
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.roundToCents
import kotlin.math.abs

data class CardCoverage(
    /** Payments into the card. */
    val paid: Double,
    /** Things that changed the balance without being a purchase or a payment, e.g. rewards. */
    val otherCredits: Double,
    /** What the card says you owe right now. */
    val owed: Double,
    /** What must have gone on the card, worked out from the payments and the balance. */
    val mustHaveBeenCharged: Double,
    /** Charges minus refunds that screenshots have shown. */
    val itemized: Double,
    /** The part of [mustHaveBeenCharged] no screenshot has shown yet. */
    val notItemizedYet: Double,
    val latestSnapshot: CardSnapshot?,
)

/** How much of the card's spending is itemized. Null when the database has no card. */
fun cardCoverage(database: Database): CardCoverage? {
    val card = database.card ?: return null
    val cardId = card.accountId

    var paid = 0.0
    var otherCredits = 0.0
    var itemized = 0.0

    for (transaction in database.transactions) {
        // A payment seen from the bank's side: money left a bank account toward the card.
        val isBankSidePayment = transaction.kind == Kind.CARD_PAYMENT && transaction.counterpartyId == cardId &&
            transaction.accountId != cardId && transaction.amount < 0
        if (isBankSidePayment) paid += -transaction.amount

        if (transaction.accountId != cardId) continue

        // A payment seen only from the card's side (its bank half isn't in the data), so it isn't counted above.
        val otherHalfIsHere = transaction.pairedId.isNotEmpty() && transaction.pairedId in database.transactionsById
        if (transaction.kind == Kind.CARD_PAYMENT && transaction.amount > 0 && !otherHalfIsHere) paid += transaction.amount

        for (part in transaction.parts) {
            // One-time purchases are still charges on the card, so they count here even though they're not regular spending.
            if (part.kind.isSpending || part.kind.isOneTime || part.kind.isHousing) {
                itemized += -part.amount
            } else if (part.kind != Kind.CARD_PAYMENT) {
                otherCredits += part.amount
            }
        }
    }

    val latestSnapshot = card.snapshots.lastOrNull()
    val owedNow = latestSnapshot?.owed ?: abs(database.accounts[cardId]?.balance ?: 0.0)
    val mustHaveBeenCharged = roundToCents(paid + otherCredits + owedNow - card.openingOwed)

    return CardCoverage(
        paid = roundToCents(paid),
        otherCredits = roundToCents(otherCredits),
        owed = owedNow,
        mustHaveBeenCharged = mustHaveBeenCharged,
        itemized = roundToCents(itemized),
        notItemizedYet = roundToCents(maxOf(0.0, mustHaveBeenCharged - itemized)),
        latestSnapshot = latestSnapshot,
    )
}
