// The Spendable tile in the pull-down shade (Quick Settings): what its second line says, and what a tap does.
// The figure is the Spendable widget's, formatted the same way. The shade can be pulled down over the lock
// screen, where anyone holding the phone can read it, so no amount shows there; none shows while Hide amounts
// is on either. The words are the app's own; the website has no tile.
//
// Also the short message Accounts shows after asking Android to add the tile ("Add to Quick Settings").

package me.parjanya.fintrack.core.format

/** The tile's name, under its icon. */
const val SPENDABLE_TILE_LABEL = "Spendable"

/**
 * What the tile shows and does.
 *
 * @param subtitle the second line: "$1,234.56", the hidden-amount stand-in, "Unlock to see" or "Not connected"
 * @param isActive whether the tile is drawn lit (it is whenever there is data behind it)
 * @param opensNote a tap opens Note for tonight; false (nothing connected) opens the app's start instead
 */
data class SpendableTileText(val subtitle: String, val isActive: Boolean, val opensNote: Boolean)

/**
 * The tile for what you can spend right now.
 *
 * @param spendable the Spendable widget's figure, or null when nothing is connected (no data, no saved copy, no demo)
 * @param isPhoneLocked the lock screen is showing, so the shade is open to anyone
 * @param amountsHidden Hide amounts is on
 * @param hiddenAmount what stands in for an amount while Hide amounts is on (the app's "•••••")
 */
fun spendableTileText(
    spendable: Double?,
    isPhoneLocked: Boolean,
    amountsHidden: Boolean,
    hiddenAmount: String,
): SpendableTileText = when {
    // Saying nothing is connected gives nothing away, locked or not.
    spendable == null -> SpendableTileText(subtitle = "Not connected", isActive = false, opensNote = false)
    isPhoneLocked -> SpendableTileText(subtitle = "Unlock to see", isActive = true, opensNote = true)
    amountsHidden -> SpendableTileText(subtitle = hiddenAmount, isActive = true, opensNote = true)
    else -> SpendableTileText(subtitle = formatBalance(spendable), isActive = true, opensNote = true)
}

/**
 * The tile with no figure at all: what to put on it straight away, before the saved copy has loaded, whenever
 * the phone is locked or might be. Android keeps the last tile it was given, so without this the last amount
 * could stay readable on the lock screen while the load runs.
 */
fun lockedSpendableTileText(): SpendableTileText = spendableTileText(spendable = 0.0, isPhoneLocked = true, amountsHidden = false, hiddenAmount = "")

/** How Android answered "Add Spendable to Quick Settings?". */
enum class AddTileOutcome {
    ADDED,
    ALREADY_ADDED,
    NOT_ADDED,

    /** Android couldn't ask (another request was showing, the app wasn't in front, and so on). */
    FAILED,
}

/** The short message shown after asking. */
fun addTileMessage(outcome: AddTileOutcome): String = when (outcome) {
    AddTileOutcome.ADDED -> "Spendable is in Quick Settings"
    AddTileOutcome.ALREADY_ADDED -> "Spendable is already in Quick Settings"
    AddTileOutcome.NOT_ADDED -> "Not added. You can add it later from Quick Settings' Edit"
    AddTileOutcome.FAILED -> "Couldn't ask just now. Add Spendable from Quick Settings' Edit"
}
