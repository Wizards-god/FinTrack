// How things move. One UI's motion is quick to start and soft to land; nothing bounces hard and
// nothing lingers. Every animation in the app takes its timing from here so they all feel related.

package me.parjanya.fintrack.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

object Motion {
    /** The standard curve: leaves quickly, settles gently. Close to One UI's "sine in-out 90". */
    val standard = CubicBezierEasing(0.33f, 0f, 0.1f, 1f)

    /** For things arriving on screen: already moving, easing to a stop. */
    val enter = CubicBezierEasing(0.17f, 0.17f, 0.2f, 1f)

    /** For things leaving: a short, plain fade. */
    val exit = CubicBezierEasing(0.33f, 0f, 0.67f, 1f)

    /** A tap's feedback: a press, a toggle. */
    const val QUICK_MS = 150

    /** Switching tabs; small things appearing. */
    const val SHORT_MS = 220

    /** Opening a page; charts drawing themselves in. */
    const val MEDIUM_MS = 380

    /** A long, calm draw-in for the big chart on a page. */
    const val LONG_MS = 650

    fun <T> quick(): FiniteAnimationSpec<T> = tween(QUICK_MS, easing = standard)
    fun <T> short(): FiniteAnimationSpec<T> = tween(SHORT_MS, easing = standard)
    fun <T> medium(): FiniteAnimationSpec<T> = tween(MEDIUM_MS, easing = standard)

    /** A spring for things that follow a finger or slide between places, like the tab bar's highlight. */
    fun <T> glide(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)

    /** A firmer spring for a press: down fast, back without a wobble. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
}
