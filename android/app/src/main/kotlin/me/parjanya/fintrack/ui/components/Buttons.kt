// Buttons and chips, in One UI's shape: fully rounded ends, comfortable to hit with a thumb.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** How a button is drawn. */
enum class ButtonStyle {
    /** Filled with the accent color: the one main action on a screen. */
    PRIMARY,

    /** A quiet gray fill: everything else. */
    TONAL,

    /** Just text in the accent color: the least important action. */
    TEXT,

    /** Just text in red: an action that deletes something ("Sign out anyway"). */
    DANGER,
}

private const val DISABLED_ALPHA = 0.45f

@Composable
fun FinTrackButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.TONAL,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = FinTrackTheme.colors

    val background = when (style) {
        ButtonStyle.PRIMARY -> colors.accent
        ButtonStyle.TONAL -> colors.surfaceRaised
        ButtonStyle.TEXT, ButtonStyle.DANGER -> Color.Transparent
    }
    val contentColor = when (style) {
        ButtonStyle.PRIMARY -> colors.onAccent
        ButtonStyle.TONAL -> colors.text
        ButtonStyle.TEXT -> colors.accent
        ButtonStyle.DANGER -> colors.negative
    }

    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .defaultMinSize(minHeight = 46.dp)
            .clip(Shapes.pill)
            .background(background)
            .pressable(enabled = enabled, sinkOnPress = true, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        }
        Text(text = text, style = FinTrackTheme.type.button, color = contentColor, maxLines = 1)
    }
}

/**
 * A chip: a small pill that is either on or off (a filter), or just a quick choice.
 * While selected it is outlined and washed with the accent color.
 */
@Composable
fun Chip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = FinTrackTheme.colors
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(Shapes.pill)
            .background(if (isSelected) colors.accentTint else colors.surface)
            .border(1.dp, if (isSelected) colors.accent else colors.border, Shapes.pill)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = if (isSelected) colors.accent else colors.muted, modifier = Modifier.size(16.dp))
        }
        Text(
            text = text,
            style = FinTrackTheme.type.secondary.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            color = if (isSelected) colors.text else colors.muted,
            maxLines = 1,
        )
    }
}
