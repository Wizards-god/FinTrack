// How the heatmaps shade a square: the darker the square, the more was spent.
// The same shading as the website's heatmaps (public/js/ui/charts/heatmap.js): five levels, from
// "nothing spent" (the empty-track gray) to the full accent color.

package me.parjanya.fintrack.ui.screens.patterns

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * How much of the accent color each level mixes into the empty-square gray, from level 0 (nothing
 * spent) to level 4 (the busiest squares). The steps aren't even on purpose: levels 1 to 3 stay light
 * enough for ordinary text on top, and level 4 is the full accent, which takes its text in the
 * "on accent" color instead.
 */
private val ACCENT_SHARE_BY_LEVEL = floatArrayOf(0f, 0.20f, 0.35f, 0.50f, 1f)

/** The darkest level. */
private val DARKEST_LEVEL = ACCENT_SHARE_BY_LEVEL.size - 1

/** How many levels there are, for drawing the legend. */
val HEAT_LEVEL_COUNT: Int = ACCENT_SHARE_BY_LEVEL.size

/**
 * Which shade (0 to 4) a value gets on a scale where [scaleMax] is the darkest. Nothing spent is 0.
 * Above that, the level follows the square root of the value's share of [scaleMax], so a few big
 * squares don't wash all the others out: a quarter of the biggest value already reaches level 2.
 */
fun shadeLevel(value: Double, scaleMax: Double): Int {
    if (!(value > 0) || !(scaleMax > 0)) return 0
    val share = minOf(value / scaleMax, 1.0)
    return maxOf(1, ceil(sqrt(share) * DARKEST_LEVEL).toInt())
}

/** The background of a square at a shade level: the empty-track gray with some accent mixed in. */
@Composable
fun shadeColor(level: Int): Color {
    val colors = FinTrackTheme.colors
    return lerp(colors.track, colors.accent, ACCENT_SHARE_BY_LEVEL[level.coerceIn(0, DARKEST_LEVEL)])
}

/** The color of text drawn on a square at a shade level: dark squares need light text, and the other way round. */
@Composable
fun textOnShade(level: Int): Color {
    val colors = FinTrackTheme.colors
    return if (level >= DARKEST_LEVEL) colors.onAccent else colors.text
}
