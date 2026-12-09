// The numbers behind the money-flow diagram: where money came from (left) and where it went (right).
// The same as public/js/finance/flow.js.

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.roundToCents

/** Anything under half a cent is floating-point dust. */
private const val TOO_SMALL_TO_DRAW = 0.004

/** The label of the node that holds what was invested. */
private const val INVESTED_LABEL = "Invested"

/** The label of the extra node on the right when more came in than went out. */
private const val KEPT_LABEL = "Kept"

/** The label of the extra node on the left when more went out than came in. */
private const val FROM_YOUR_BALANCES_LABEL = "From your balances"

/**
 * One block of the diagram.
 *
 * The website gives each block a CSS color. Here a block that stands for a spending group carries that
 * group's palette slot (see groupPaletteSlot) instead, and the muted blocks have none:
 *   Invested on the website is var(--faint), Kept is var(--axis-line); the screens pick those colors themselves.
 */
data class FlowNode(
    val label: String,
    val value: Double,
    /** The palette slot of a spending group's block; null for money-in blocks and for muted blocks. */
    val paletteSlot: Int? = null,
    /** True for Invested, Kept and From your balances: drawn quietly, and Invested/Kept always sit at the bottom. */
    val muted: Boolean = false,
    /** True only for the Kept block. */
    val kept: Boolean = false,
    /** True only for One-time and Housing: drawn with diagonal stripes so it reads as apart from the regular groups. */
    val hatched: Boolean = false,
)

/** The diagram: sources on the left, uses on the right, and the height of the tallest side. */
data class MoneyFlow(
    val sources: List<FlowNode>,
    val uses: List<FlowNode>,
    val total: Double,
    /** Regular spending, one-time purchases and housing, for the "spending $X + $Y one-time + $Z housing" line. */
    val spent: Double,
    val oneTime: Double,
    val housing: Double,
)

/** Where a block sits among the uses: regular groups first, then One-time and Housing, then muted blocks at the bottom. */
private fun sortRank(use: FlowNode): Int {
    if (use.muted) return 2
    if (use.hatched) return 1
    return 0
}

/**
 * Sources are money in by category. Uses are spending by group, then one-time purchases and housing (hatched, so
 * they read as apart from the regular groups), then investing.
 * The two sides rarely match, so one extra node balances them:
 *   more came in than went out → "Kept" on the right
 *   more went out than came in → "From your balances" on the left
 */
fun moneyFlow(database: Database, transactions: List<Transaction>): MoneyFlow {
    val totals = summarizeTransactions(database, transactions)

    val sources = mutableListOf<FlowNode>()
    for ((category, amount) in totals.moneyInByCategory) {
        if (amount > TOO_SMALL_TO_DRAW) sources.add(FlowNode(label = category, value = roundToCents(amount)))
    }

    val uses = mutableListOf<FlowNode>()
    for ((group, amount) in totals.spentByGroup) {
        if (amount > TOO_SMALL_TO_DRAW) {
            uses.add(FlowNode(label = group, value = roundToCents(amount), paletteSlot = groupPaletteSlot(group)))
        }
    }
    if (totals.oneTime > TOO_SMALL_TO_DRAW) {
        uses.add(FlowNode(label = ONE_TIME_GROUP, value = roundToCents(totals.oneTime), paletteSlot = groupPaletteSlot(ONE_TIME_GROUP), hatched = true))
    }
    if (totals.housing > TOO_SMALL_TO_DRAW) {
        uses.add(FlowNode(label = HOUSING_CATEGORY, value = roundToCents(totals.housing), paletteSlot = groupPaletteSlot(HOUSING_CATEGORY), hatched = true))
    }
    if (totals.invested > TOO_SMALL_TO_DRAW) {
        uses.add(FlowNode(label = INVESTED_LABEL, value = totals.invested, muted = true))
    }

    // Biggest first. The sorts are stable, so equal values stay in the order they were found.
    val sourcesBiggestFirst = sources.sortedByDescending { source -> source.value }.toMutableList()
    // Biggest first, but One-time and Housing sit after the regular groups and muted nodes (Invested) always sit at the bottom.
    val usesBiggestFirst = uses
        .sortedWith(compareBy<FlowNode> { use -> sortRank(use) }.thenByDescending { use -> use.value })
        .toMutableList()

    var totalUsed = 0.0
    for (use in usesBiggestFirst) totalUsed += use.value
    totalUsed = roundToCents(totalUsed)

    var totalIn = 0.0
    for (source in sourcesBiggestFirst) totalIn += source.value
    totalIn = roundToCents(totalIn)

    if (totalIn > totalUsed + TOO_SMALL_TO_DRAW) {
        usesBiggestFirst.add(FlowNode(label = KEPT_LABEL, value = roundToCents(totalIn - totalUsed), muted = true, kept = true))
    }
    if (totalUsed > totalIn + TOO_SMALL_TO_DRAW) {
        sourcesBiggestFirst.add(FlowNode(label = FROM_YOUR_BALANCES_LABEL, value = roundToCents(totalUsed - totalIn), muted = true))
    }

    return MoneyFlow(sources = sourcesBiggestFirst, uses = usesBiggestFirst, total = maxOf(totalIn, totalUsed), spent = totals.spent, oneTime = totals.oneTime, housing = totals.housing)
}
