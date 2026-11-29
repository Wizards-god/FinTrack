// The figure behind the Spendable tile, from the same place the Spendable widget's comes from: the data on
// screen in the app, else the copy saved on the phone, else the demo (loadWidgetInput in widget/WidgetStyle.kt).
// Kept apart from SpendableTileService.kt, which uses only Android's own classes.

package me.parjanya.fintrack.tile

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.widget.HIDDEN_AMOUNT
import me.parjanya.fintrack.widget.loadWidgetInput

/**
 * What the tile needs to know.
 *
 * @param spendable what you can spend right now (the Spendable widget's figure), or null when nothing is connected
 * @param amountsHidden Hide amounts is on
 * @param hiddenAmount what stands in for an amount while it is
 */
class SpendableTileInput(
    val spendable: Double?,
    val amountsHidden: Boolean,
    val hiddenAmount: String = HIDDEN_AMOUNT,
)

/** Reads the saved copy (or the data on screen) and works out Spendable, off the main thread. */
suspend fun loadSpendableTileInput(context: Context): SpendableTileInput = withContext(Dispatchers.IO) {
    val input = loadWidgetInput(context)
    SpendableTileInput(
        spendable = input.data?.let { data -> spendableMoney(data.database).spendable },
        amountsHidden = input.amountsHidden,
    )
}
