// Words for the money that is kept apart from regular spending: one-time purchases and housing (see Kinds.kt).
// Every place that says "+ $389.00 one-time" learns about housing through here, so they all read the same.
// The same as public/js/finance/set-apart.js.

package me.parjanya.fintrack.core.finance

/** Amounts under half a cent are rounding noise, not money. */
private const val NOTHING = 0.004

/**
 * The parts above zero as a phrase: "$389.00 one-time", "$1,200.00 housing" or "$389.00 one-time and $1,200.00 housing".
 * Empty when there is neither. [formatAmount] turns dollars into text; screens may pass one that marks each amount for
 * "Hide amounts", notifications and the PDF pass plain formatMoney.
 */
fun setApartPhrase(oneTime: Double, housing: Double, formatAmount: (Double) -> String): String {
    val parts = mutableListOf<String>()
    if (oneTime > NOTHING) parts.add("${formatAmount(oneTime)} one-time")
    if (housing > NOTHING) parts.add("${formatAmount(housing)} housing")
    return parts.joinToString(" and ")
}
