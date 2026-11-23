// The sizes and shapes that make the app look like One UI: generous rounded cards with small gaps
// between them, text set well in from the screen edge, and a floating pill-shaped tab bar.
//
// Samsung doesn't publish these numbers for One UI 9. They are best estimates from earlier One UI
// versions, not measurements, and are kept here in one place so they are easy to tune against the
// real phone (put a screenshot of FinTrack next to one of Settings or Samsung Notes and compare).

package me.parjanya.fintrack.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

object Metrics {
    /** From the screen edge to the edge of a card. */
    val screenMargin = 12.dp

    /** From the screen edge to text that isn't inside a card: the page title, section headers. */
    val textMargin = 24.dp

    /** Padding inside a card. */
    val cardPadding = 20.dp

    /** The gap between two cards. */
    val cardGap = 12.dp

    /** The corner radius of a card, a sheet and a dialog: One UI's signature curve. */
    val cardCorner = 26.dp

    /** Smaller boxes inside a card: note boxes, chips with corners. */
    val innerCorner = 16.dp

    /** The height of the top bar, below the status bar. */
    val topBarHeight = 56.dp

    /** The floating tab bar. */
    val tabBarHeight = 66.dp
    val tabBarSideMargin = 14.dp
    val tabBarBottomMargin = 10.dp

    /** The smallest area that reacts to a finger. */
    val touchTarget = 48.dp

    /** A row's leading badge (a merchant's initials). */
    val rowIcon = 40.dp

    /** Content never grows wider than this, so on a tablet or in DeX it sits in a readable column. */
    val maxContentWidth = 640.dp
}

object Shapes {
    val card = RoundedCornerShape(Metrics.cardCorner)
    val inner = RoundedCornerShape(Metrics.innerCorner)
    val sheet = RoundedCornerShape(topStart = Metrics.cardCorner, topEnd = Metrics.cardCorner)

    /** Fully rounded ends: buttons, chips, the tab bar. */
    val pill = RoundedCornerShape(percent = 50)
}
