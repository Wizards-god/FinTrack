// The app's text styles, in whichever typeface is picked in Accounts (see Fonts.kt).
//
// By default that's the phone's own font: One UI Sans on a Galaxy, or the font picked in
// Settings > Display > Font size and style. That's what makes the app read like part of the phone.
//
// Sizes follow One UI: a big page title on the bar's line that shrinks into the bar as you scroll,
// 16sp for the main line of a row, 13sp for the gray line under it.

package me.parjanya.fintrack.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Digits of equal width, so amounts line up in columns and don't jiggle while they change. */
private const val TABULAR_NUMBERS = "tnum"

@Immutable
data class FinTrackTypography(
    /** The page title while the page is scrolled to the top. */
    val largeTitle: TextStyle,
    /** The page title once it has moved into the top bar. */
    val barTitle: TextStyle,
    /** A card's heading. */
    val cardTitle: TextStyle,
    /** The main line of a row. */
    val rowTitle: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    /** The gray line under a row's title; card subtitles. */
    val secondary: TextStyle,
    /** The smallest text: captions, chart labels. */
    val caption: TextStyle,
    /** The colored heading above a group of cards. */
    val sectionHeader: TextStyle,
    /** Button labels. */
    val button: TextStyle,
    /** The label under a tab's icon. */
    val tab: TextStyle,
    /** The one big number at the top of a page. */
    val heroNumber: TextStyle,
    /** The cents after the big number. */
    val heroCents: TextStyle,
    /** A figure in a small stat tile. */
    val statNumber: TextStyle,
    /** An amount in a row. */
    val rowNumber: TextStyle,
)

/** Every text style, set in [fontFamily]. */
fun typographyFor(fontFamily: FontFamily): FinTrackTypography {
    val base = TextStyle(fontFamily = fontFamily)
    return FinTrackTypography(
        largeTitle = base.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.02).em),
        barTitle = base.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        cardTitle = base.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.005).em),
        rowTitle = base.copy(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
        body = base.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal),
        bodyStrong = base.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
        secondary = base.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal),
        caption = base.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
        sectionHeader = base.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
        button = base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
        tab = base.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.01).em),
        heroNumber = base.copy(
            fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.03).em,
            fontFeatureSettings = TABULAR_NUMBERS,
        ),
        heroCents = base.copy(
            fontSize = 23.sp, lineHeight = 50.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em,
            fontFeatureSettings = TABULAR_NUMBERS,
        ),
        statNumber = base.copy(
            fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.02).em,
            fontFeatureSettings = TABULAR_NUMBERS,
        ),
        rowNumber = base.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR_NUMBERS),
    )
}

/** The styles in the phone's own font, the default. */
val DefaultTypography = typographyFor(FontFamily.Default)

/** The text styles in use. Read them as `FinTrackTheme.type`. */
val LocalFinTrackTypography = staticCompositionLocalOf { DefaultTypography }
