// Pills: small tinted labels that sit next to a name ("Keep", "Price up 8%", "New").
// The website's .pill, in its colours: neutral, accent, positive and warning.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** How see-through the wash behind a pill is. */
private const val PILL_WASH_OPACITY = 0.16f

/**
 * A small tinted label next to a merchant's name: the text in [color] over a faint wash of the same
 * colour. Pass FinTrackTheme.colors.warning, positive, accent or muted to match the website's pill kinds.
 */
@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = FinTrackTheme.type.caption.copy(fontWeight = FontWeight.Medium),
        color = color,
        maxLines = 1,
        modifier = modifier
            .clip(Shapes.pill)
            .background(color.copy(alpha = PILL_WASH_OPACITY))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
