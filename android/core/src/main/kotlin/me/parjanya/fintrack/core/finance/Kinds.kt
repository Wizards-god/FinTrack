// What each kind of transaction means for the totals, and which palette slot each spending group gets.
// The same as public/js/finance/kinds.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.OTHER_GROUP
import me.parjanya.fintrack.core.data.Transaction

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

/**
 * A one-time purchase (a plane ticket, say) is real money out, but it is kept apart from regular
 * spending so it doesn't distort the monthly numbers. It is deliberately NOT a spending kind
 * (so per-day, pace, budgets and the like ignore it) and NOT an excluded kind (so it still counts
 * as money that left your accounts and gets a color).
 */
const val ONE_TIME_CATEGORY = "One-time"
const val ONE_TIME_GROUP = "One-time"

val Kind.isOneTime: Boolean
    get() = this == Kind.ONE_OFF

/**
 * Housing (rent, a deposit, fees) is kept apart from regular spending too, so one big rent payment doesn't swamp
 * everyday habits. Unlike one-time, it is never stored: a Housing purchase or refund is saved as plain SPEND or
 * REFUND. While the "count housing as regular spending" setting is off (the default), buildDatabase gives those
 * parts the kind HOUSING in memory, so every "regular spending" check leaves them out, exactly as for one-time.
 * Like one-time it is NOT an excluded kind: it is still money that left your accounts.
 */
const val HOUSING_CATEGORY = "Housing" // the one category that counts as housing (group Living)

val Kind.isHousing: Boolean
    get() = this == Kind.HOUSING

/**
 * The category as shown on a row or in the detail sheet. A one-time purchase says where it came from:
 * "One-time · was Travel" (or just "One-time" when that isn't known).
 */
fun categoryLabel(transaction: Transaction): String {
    if (transaction.kind == Kind.ONE_OFF && transaction.wasCategory.isNotEmpty()) {
        return "${transaction.category} · was ${transaction.wasCategory}"
    }
    return transaction.category
}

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
    Kind.ONE_OFF to KindDescription("One-time", "A one-time purchase: left out of your regular spending and shown on its own."),
    Kind.HOUSING to KindDescription(
        "Housing",
        "Housing: shown beside your spending, not in it, so it doesn’t swamp your everyday habits. You can change this under Accounts.",
    ),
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
    ONE_TIME_GROUP to 0,
)

/** The slot for anything that isn't a spending group. */
const val NEUTRAL_PALETTE_SLOT = 0

/** The order groups appear in legends and stacked columns. One-time is never part of those (it is shown apart), so it is left out. */
val GROUP_ORDER: List<String> = GROUP_PALETTE_SLOT.keys.filter { group -> group != ONE_TIME_GROUP }

/** Which palette slot (0 to 8) a group uses. */
fun groupPaletteSlot(group: String): Int = GROUP_PALETTE_SLOT[group] ?: NEUTRAL_PALETTE_SLOT
