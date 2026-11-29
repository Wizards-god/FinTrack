// How One-time purchases look: drawn with diagonal stripes wherever bars and dots are drawn, so they read as
// apart from the regular spending groups, and the quiet "+ $389.00 one-time" line that sits under a total.
// The same as the website's .hatched styles and .one-time-line (public/css/app.css).

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** The distance between two stripes, and how thick each is. */
private val STRIPE_SPACING = 4.dp
private val STRIPE_WIDTH = 2.dp

/**
 * Fills a rounded rectangle with diagonal stripes in [stripeColor] over [backgroundColor]. The stripes are
 * clipped to the rounded shape, so a bar keeps its round ends.
 */
fun DrawScope.drawHatchedRoundRect(
    stripeColor: Color,
    backgroundColor: Color,
    topLeft: Offset,
    size: Size,
    cornerRadius: CornerRadius,
) {
    val shape = Path().apply { addRoundRect(RoundRect(Rect(topLeft, size), cornerRadius)) }
    clipPath(shape) {
        drawRect(color = backgroundColor, topLeft = topLeft, size = size)

        // Each stripe rises from the bottom-left to the top-right, as long as the bar is tall. Starting one
        // bar-height to the left of the bar means the first stripes still cross its left end.
        val spacing = STRIPE_SPACING.toPx()
        val stripeEndX = topLeft.x + size.width
        var x = topLeft.x - size.height
        while (x < stripeEndX) {
            drawLine(
                color = stripeColor,
                start = Offset(x, topLeft.y + size.height),
                end = Offset(x + size.height, topLeft.y),
                strokeWidth = STRIPE_WIDTH.toPx(),
            )
            x += spacing
        }
    }
}

/** The small round dot in front of "One-time", striped like its bar. */
@Composable
fun HatchedDot(color: Color, modifier: Modifier = Modifier) {
    val trackColor = FinTrackTheme.colors.track
    Canvas(modifier = modifier.size(8.dp)) {
        drawHatchedRoundRect(
            stripeColor = color,
            backgroundColor = trackColor,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(size.height / 2),
        )
    }
}

/**
 * "+ $389.00 one-time": a quiet line under a total. One-time purchases are left out of the number above
 * it, so this says they exist. It is a link (to the purchases) when [onClick] is given.
 */
@Composable
fun OneTimeLine(
    amount: Double,
    modifier: Modifier = Modifier,
    style: TextStyle = FinTrackTheme.type.secondary,
    onClick: (() -> Unit)? = null,
) {
    val tappable = if (onClick != null) {
        Modifier.clip(Shapes.inner).pressable(onClickLabel = "Show the one-time purchases", onClick = onClick)
    } else {
        Modifier
    }
    SentenceWithAmounts(
        parts = listOf(SentencePart("+ "), SentencePart(formatMoney(amount), isAmount = true), SentencePart(" one-time")),
        style = style,
        color = FinTrackTheme.colors.muted,
        modifier = modifier.then(tappable),
        horizontalArrangement = Arrangement.Start,
    )
}
