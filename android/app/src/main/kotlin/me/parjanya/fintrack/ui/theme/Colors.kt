// Every color in the app, defined once per theme, so no screen ever names a hex value and light and
// dark mode can't drift apart.
//
// The palette is FinTrack's own (the charcoal and warm paper of parjanya.me with a gold accent, the
// same tokens as public/css/app.css) laid out the One UI way: a flat background with rounded cards
// floating on it. Dark mode sits on a deep charcoal rather than true black, with a softer gold: gold
// on pure black was too stark to read comfortably.

package me.parjanya.fintrack.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class FinTrackColors(
    val isDark: Boolean,

    /** The page behind everything. */
    val background: Color,
    /** Cards. */
    val surface: Color,
    /** Things that sit on a card or float above the page: sheets, the tab bar, pressed rows, inset boxes. */
    val surfaceRaised: Color,
    /** Hairlines: card dividers and outlines. */
    val border: Color,

    val text: Color,
    /** Secondary text: labels and details. */
    val muted: Color,
    /** Tertiary text: captions and hints. */
    val faint: Color,

    /** The gold accent, or the wallpaper's color when "Match wallpaper colors" is on. */
    val accent: Color,
    /** Text and icons drawn on top of the accent. */
    val onAccent: Color,
    /** A wash of the accent, behind selected things. */
    val accentTint: Color,

    /** Money in, and "you spent less". */
    val positive: Color,
    /** Things that need a look. */
    val warning: Color,
    /** Destructive actions and "over budget". */
    val negative: Color,

    /** The empty part of a progress bar. */
    val track: Color,
    val gridLine: Color,
    val axisLine: Color,
    /** The dimming behind a sheet or dialog. */
    val scrim: Color,

    /**
     * Chart colors, one slot per spending group (see core finance/Kinds.kt, groupPaletteSlot).
     * Slot 0 is the neutral gray for anything that isn't a spending group.
     */
    val palette: List<Color>,
) {
    /** The color for a spending group's palette slot (0 to 8). */
    fun paletteColor(slot: Int): Color = palette.getOrElse(slot) { palette[0] }
}

val DarkColors = FinTrackColors(
    isDark = true,
    // Between true black and the website's #1C1C1B: still dark on an AMOLED screen, but not so stark.
    background = Color(0xFF121211),
    surface = Color(0xFF1D1D1B),
    surfaceRaised = Color(0xFF282826),
    border = Color(0xFF33322F),
    text = Color(0xFFEBE9E4),
    muted = Color(0xFFAEACA6),
    faint = Color(0xFF928F89),
    // A less saturated gold than before, so it doesn't glare against the dark page.
    accent = Color(0xFFBFA16C),
    onAccent = Color(0xFF1C1C1B),
    accentTint = Color(0x24BFA16C),
    positive = Color(0xFF7CC795),
    warning = Color(0xFFFAB219),
    negative = Color(0xFFF07F78),
    track = Color(0xFF2F2F2D),
    gridLine = Color(0xFF2C2C2A),
    axisLine = Color(0xFF4A4946),
    scrim = Color(0x99000000),
    palette = listOf(
        Color(0xFF6F6C66), // 0 neutral
        Color(0xFF3987E5), // 1 Shopping
        Color(0xFFD95926), // 2 Food
        Color(0xFF199E70), // 3 Living
        Color(0xFFC98500), // 4 Getting Around
        Color(0xFFD55181), // 5 Fun
        Color(0xFF2E9E2E), // 6 Health
        Color(0xFF9085E9), // 7 Education
        Color(0xFFE66767), // 8 Fees
    ),
)

val LightColors = FinTrackColors(
    isDark = false,
    background = Color(0xFFF5F4F1),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFF6F5F1),
    border = Color(0xFFE6E4DD),
    text = Color(0xFF1C1C1B),
    muted = Color(0xFF5C5A55),
    faint = Color(0xFF6E6C66),
    accent = Color(0xFF8A6528),
    onAccent = Color(0xFFFFFFFF),
    accentTint = Color(0x1A8A6528),
    positive = Color(0xFF1F7A3A),
    warning = Color(0xFFB77800),
    negative = Color(0xFFC0392B),
    track = Color(0xFFEFEDE7),
    gridLine = Color(0xFFEBE9E3),
    axisLine = Color(0xFFC9C6BE),
    scrim = Color(0x591C1C1B),
    palette = listOf(
        Color(0xFFA8A59D), // 0 neutral
        Color(0xFF2A78D6), // 1 Shopping
        Color(0xFFEB6834), // 2 Food
        Color(0xFF1BAF7A), // 3 Living
        Color(0xFFEDA100), // 4 Getting Around
        Color(0xFFE87BA4), // 5 Fun
        Color(0xFF008300), // 6 Health
        Color(0xFF6250D6), // 7 Education
        Color(0xFFE34948), // 8 Fees
    ),
)

/** The colors of the theme in use. Read them as `FinTrackTheme.colors`. */
val LocalFinTrackColors = staticCompositionLocalOf { LightColors }
