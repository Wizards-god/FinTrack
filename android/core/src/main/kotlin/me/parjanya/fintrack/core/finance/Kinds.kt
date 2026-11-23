// What each kind of transaction means for the totals, and which palette slot each spending group gets.
// The same as public/js/finance/kinds.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.OTHER_GROUP

/**
 * Kinds that never count as money in or as spending:
 *   tuition       arrives for tuition and goes straight to the university
 *   transfer      money moving between your own accounts
 *   card_payment  paying the card off (the card charges themselves are the spending)
 *   invest        money moved into investments, shown separately as "Invested"
 *   void          things that cancel out: reversals, declines, account-verification cents
 */
val EXCLUDED_KINDS: Set<Kind> = setOf(Kind.TUITION, Kind.TRANSFER, Kind.CARD_PAYMENT, Kind.INVEST, Kind.VOID)

/** Spending, counting a refund as negative spending in its category. */
val Kind.isSpending: Boolean
    get() = this == Kind.SPEND || this == Kind.REFUND

/** The short label for a kind, and the sentence that explains it in a transaction's details. */
data class KindDescription(
    val label: String,
    val explanation: String,
)

val KIND_DESCRIPTIONS: Map<Kind, KindDescription> = mapOf(
    Kind.SPEND to KindDescription("Spending", "Counts as spending."),
    Kind.REFUND to KindDescription("Refund", "A refund: it lowers spending in its category."),
    Kind.FAMILY to KindDescription("Family Support", "Counts as Family Support (money in from home)."),
    Kind.INCOME to KindDescription("Money in", "Counts as money in."),
    Kind.TUITION to KindDescription(
        "Tuition pass-through",
        "Tuition pass-through. Money that arrives for tuition and goes straight to your university is left out of money in and spending.",
    ),
    Kind.TRANSFER to KindDescription("Transfer", "Transfer between your own accounts. Left out of money in and spending."),
    Kind.CARD_PAYMENT to KindDescription(
        "Card payment",
        "Credit card payment. The card charges themselves are the spending, so the payment is left out.",
    ),
    Kind.INVEST to KindDescription("Invested", "Moved to investments. Not spending; shown separately as invested."),
    Kind.VOID to KindDescription("Cancelled", "Cancelled out. A reversal, decline or verification deposit, so it doesn't count."),
)

/**
 * Every spending group owns one slot of the color palette (1 to 8), so Food is the same orange on
 * every chart and every screen. The order was checked on the website so neighbouring colors stay easy
 * to tell apart. Anything unknown gets the neutral slot 0.
 */
private val GROUP_PALETTE_SLOT: Map<String, Int> = linkedMapOf(
    "Shopping" to 1,
    "Food" to 2,
    "Living" to 3,
    "Getting Around" to 4,
    "Fun" to 5,
    "Health" to 6,
    "Education" to 7,
    "Fees" to 8,
    OTHER_GROUP to 0,
)

/** The slot for anything that isn't a spending group. */
const val NEUTRAL_PALETTE_SLOT = 0

/** The order groups appear in legends and stacked columns. */
val GROUP_ORDER: List<String> = GROUP_PALETTE_SLOT.keys.toList()

/** Which palette slot (0 to 8) a group uses. */
fun groupPaletteSlot(group: String): Int = GROUP_PALETTE_SLOT[group] ?: NEUTRAL_PALETTE_SLOT
