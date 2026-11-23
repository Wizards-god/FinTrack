// How things respond to a finger. Tappable cards and buttons sink slightly while pressed and spring
// back on release, and a tap gives a light tick from the phone's haptic motor, the way One UI's own
// controls do.

package me.parjanya.fintrack.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import me.parjanya.fintrack.ui.theme.Motion

/** How far a pressed card shrinks: just enough to feel, not enough to look like it's moving. */
private const val PRESSED_SCALE = 0.975f

/**
 * Makes something tappable, with a ripple, a light haptic tick, and (when [sinkOnPress] is on) a
 * slight sink while the finger is down.
 *
 * Use [sinkOnPress] for free-standing things like cards and buttons. Leave it off for rows inside a
 * card: a row that shrinks would pull away from its neighbours.
 */
fun Modifier.pressable(
    enabled: Boolean = true,
    sinkOnPress: Boolean = false,
    role: Role? = Role.Button,
    onClickLabel: String? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current

    val scaleModifier = if (sinkOnPress) {
        val isPressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(if (isPressed) PRESSED_SCALE else 1f, Motion.press(), label = "press")
        // Read inside graphicsLayer, so a press redraws the card without recomposing it.
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else {
        Modifier
    }

    this
        .then(scaleModifier)
        .clickable(
            interactionSource = interactionSource,
            indication = ripple(),
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = {
                haptics.tick()
                onClick()
            },
        )
}

/** The light tick for an ordinary tap. */
fun HapticFeedback.tick() = performHapticFeedback(HapticFeedbackType.ContextClick)

/** The slightly firmer tick for moving between things: tabs, months. */
fun HapticFeedback.step() = performHapticFeedback(HapticFeedbackType.SegmentTick)

/** The tick for switching something on or off. */
fun HapticFeedback.toggle(isOn: Boolean) {
    performHapticFeedback(if (isOn) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
}
