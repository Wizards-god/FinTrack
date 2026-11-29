// New since you last looked: the small "New" pill on a transaction that arrived since the app was last open,
// and Overview's quiet "12 new since you last looked" line, which opens Activity with only those.
//
// Which ones are new is worked out in :core (core/data/NewSince.kt) from the list kept on the phone
// (data/SeenTransactionsFile.kt). The app's frame hands the set to every page through LocalNewTransactionIds,
// so any TransactionRow, wherever it is, marks itself.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.newSinceYouLastLookedText
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** The ids of the transactions that are new since you last looked. The app's frame sets it; TransactionRow reads it. */
val LocalNewTransactionIds = compositionLocalOf<Set<String>> { emptySet() }

/** The small "New" pill on a new transaction: the flag pill's shape, in the accent colour. */
@Composable
fun NewPill(modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    Text(
        text = "New",
        style = FinTrackTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
        color = colors.accent,
        maxLines = 1,
        modifier = modifier
            .clip(Shapes.pill)
            .background(colors.accentTint)
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/**
 * Overview's "12 new since you last looked": a quiet line near the top that opens the new ones in Activity.
 * Draws nothing when nothing is new.
 */
@Composable
fun NewSinceYouLastLookedLine(count: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (count <= 0) return
    val colors = FinTrackTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClickLabel = "Show the new transactions", onClick = onOpen)
            .padding(horizontal = 18.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NewPill()
        Text(
            text = newSinceYouLastLookedText(count),
            style = FinTrackTheme.type.secondary,
            color = colors.muted,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Icon(imageVector = FinTrackIcons.Next, contentDescription = null, tint = colors.faint, modifier = Modifier.size(16.dp))
    }
}
