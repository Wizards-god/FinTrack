// Cards: the rounded white (or charcoal) boxes every page is made of, and the pieces that go in them.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/**
 * A card.
 *
 * @param title the card's heading, with [subtitle] under it and [action] at its right
 * @param onClick when given, the whole card is tappable and sinks slightly while pressed
 */
@Composable
fun Card(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(Metrics.cardPadding),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = FinTrackTheme.colors
    val tappable = if (onClick != null) Modifier.pressable(sinkOnPress = true, onClick = onClick) else Modifier

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.card)
            .background(colors.surface)
            .then(tappable)
            .padding(contentPadding),
    ) {
        if (title != null) {
            CardHeader(title = title, subtitle = subtitle, action = action)
            Spacer(Modifier.height(14.dp))
        }
        content()
    }
}

/** A card's heading: the title, a gray line under it, and something small at the right (a link). */
@Composable
fun CardHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = type.cardTitle, color = colors.text, modifier = Modifier.semantics { heading() })
            if (subtitle != null) {
                Text(text = subtitle, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (action != null) {
            Spacer(Modifier.width(12.dp))
            action()
        }
    }
}

/** The small "See all ›" link at the right of a card's heading. */
@Composable
fun CardLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    Row(
        modifier = modifier
            .clip(Shapes.pill)
            .pressable(onClick = onClick)
            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, style = FinTrackTheme.type.secondary, color = colors.muted)
        Icon(imageVector = FinTrackIcons.Next, contentDescription = null, tint = colors.faint, modifier = Modifier.size(16.dp))
    }
}

/** The colored heading above a group of cards, set in from the edge like the page title. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = FinTrackTheme.type.sectionHeader,
        color = FinTrackTheme.colors.accent,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Metrics.textMargin - Metrics.screenMargin, end = Metrics.textMargin - Metrics.screenMargin, top = 10.dp, bottom = 0.dp)
            .semantics { heading() },
    )
}

/** A hairline between rows inside a card. [startIndent] lines it up with the rows' text, past their icons. */
@Composable
fun RowDivider(modifier: Modifier = Modifier, startIndent: androidx.compose.ui.unit.Dp = 0.dp) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent)
            .height(1.dp)
            .background(FinTrackTheme.colors.border),
    )
}

/** What a card shows when there is nothing to list: a bold line and a gray one, centered. */
@Composable
fun EmptyState(title: String, message: String, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = title, style = type.bodyStrong, color = colors.text, textAlign = TextAlign.Center)
        Text(text = message, style = type.secondary, color = colors.faint, textAlign = TextAlign.Center)
    }
}

/** The same, for a gray line with an amount in it: written as parts, so only the amount blurs under Hide amounts. */
@Composable
fun EmptyState(title: String, messageParts: List<SentencePart>, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(text = title, style = type.bodyStrong, color = colors.text, textAlign = TextAlign.Center)
        SentenceWithAmounts(parts = messageParts, style = type.secondary, color = colors.faint, horizontalArrangement = Arrangement.Center)
    }
}

/** A tinted box inside a card for a note or an explanation. */
@Composable
fun NoteBox(modifier: Modifier = Modifier, color: Color = FinTrackTheme.colors.surfaceRaised, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .background(color)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        content = content,
    )
}

/** A small round dot in a group's color, in front of a category's name or in a chart's legend. */
@Composable
fun ColorDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(8.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(color),
    )
}
