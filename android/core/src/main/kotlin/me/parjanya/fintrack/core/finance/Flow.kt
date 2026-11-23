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
)

/** The diagram: sources on the left, uses on the right, and the height of the tallest side. */
data class MoneyFlow(
    val sources: List<FlowNode>,
    val uses: List<FlowNode>,
    val total: Double,
)

/**
 * Sources are money in by category. Uses are spending by group, then investing.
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
    if (totals.invested > TOO_SMALL_TO_DRAW) {
        uses.add(FlowNode(label = INVESTED_LABEL, value = totals.invested, muted = true))
    }

    // Biggest first. The sorts are stable, so equal values stay in the order they were found.
    val sourcesBiggestFirst = sources.sortedByDescending { source -> source.value }.toMutableList()
    // Biggest first, but muted nodes (Invested) always sit at the bottom.
    val usesBiggestFirst = uses
        .sortedWith(compareBy<FlowNode> { use -> use.muted }.thenByDescending { use -> use.value })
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

    return MoneyFlow(sources = sourcesBiggestFirst, uses = usesBiggestFirst, total = maxOf(totalIn, totalUsed))
}
