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

/** Width taken by a widget card's own padding (20dp each side), which the note text can't use. */
private const val WIDGET_SIDE_PADDING_DP = 40

/** What one character of the 13sp note text needs, with a little to spare, so a line is never cut off. */
private const val DP_PER_NOTE_CHARACTER = 6.5

/**
 * The quiet lines a widget shows under its number to say what is set apart from it: "+ $389.00 one-time" and
 * "+ $1,200.00 housing" (each already written, with its amount marked for Hide amounts, or null when there is none).
 * Housing goes beside the one-time line only when the widget is wide enough for the whole joined text, otherwise on
 * a line of its own. At most [maxLines] lines are given, so a short widget keeps to what it showed before; when only
 * one fits and both exist, housing is kept (it is usually the larger amount). [suffix] ends the last line.
 */
fun setApartWidgetLines(oneTime: String?, housing: String?, widthDp: Int, maxLines: Int, suffix: String = ""): List<String> {
    val lines = when {
        oneTime != null && housing != null -> {
            val joined = "$oneTime  $housing$suffix"
            val neededDp = WIDGET_SIDE_PADDING_DP + joined.length * DP_PER_NOTE_CHARACTER
            if (widthDp >= neededDp) listOf(joined) else listOf(oneTime, "$housing$suffix")
        }
        oneTime != null -> listOf("$oneTime$suffix")
        housing != null -> listOf("$housing$suffix")
        else -> emptyList()
    }
    // Two lines cut to one keep the later (housing) line, not the first.
    return lines.takeLast(maxOf(maxLines, 0))
}
