// "Waiting for tonight's sync" on Review: the changes you made in the app that the nightly sync hasn't
// applied yet, each with an Undo. Once the sync applies one it becomes part of the data and leaves
// this list. The same card as the website's (waitingForSyncCard in public/js/views/review.js).

package me.parjanya.fintrack.ui.screens.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.PendingChangeListEntry
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.theme.FinTrackTheme

@Composable
fun WaitingChangesCard(page: PageContext) {
    val pendingChanges = page.database.pendingChangeList
    if (pendingChanges.isEmpty()) return

    val anyOnlyOnThisPhone = pendingChanges.any { pending -> pending.unsent }
    val subtitle = when {
        !anyOnlyOnThisPhone -> "Saved. The nightly sync applies these tonight."
        page.database.source == DataSource.DEMO -> "In the demo, changes stay on this phone."
        else -> "Some are saved on this phone and will be sent when you next sync."
    }

    // The title carries a count badge, like the other cards on Review.
    Card {
        TitleWithCount("Waiting for tonight's sync", pendingChanges.size)
        Text(text = subtitle, style = FinTrackTheme.type.secondary, color = FinTrackTheme.colors.faint, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
        pendingChanges.forEachIndexed { index, pending ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            WaitingChange(page, pending)
        }
    }
}

/** One change: what it's about, what it does, where it is, and Undo. */
@Composable
private fun WaitingChange(page: PageContext, pending: PendingChangeListEntry) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (line in pending.lines) {
                val transaction = page.database.transactionsById[line.transactionId]
                Column {
                    if (transaction != null) {
                        // Tapping the transaction opens it, as the website's link does.
                        Text(
                            text = transaction.merchant,
                            style = type.rowTitle,
                            color = colors.text,
                            modifier = Modifier.pressable { page.actions.openTransaction(transaction) },
                        )
                        Text(
                            text = "${formatShortDate(transaction.date)} · ${formatSignedMoney(transaction.amount)}",
                            style = type.caption,
                            color = colors.faint,
                            modifier = Modifier.hiddenWhenPrivate(),
                        )
                    } else {
                        Text(text = line.merchant, style = type.rowTitle, color = colors.text)
                        Text(text = "Every purchase here, now and from now on", style = type.caption, color = colors.faint)
                    }
                    Text(text = line.describe, style = type.secondary, color = colors.muted, modifier = Modifier.hiddenWhenPrivate())
                }
            }
            if (pending.unsent) {
                Text(text = "On this phone", style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.accent)
            }
        }
        FinTrackButton(
            text = "Undo",
            icon = FinTrackIcons.Undo,
            style = ButtonStyle.TEXT,
            onClick = { page.actions.undoChange(pending.changeId, pending.unsent) },
        )
    }
}
