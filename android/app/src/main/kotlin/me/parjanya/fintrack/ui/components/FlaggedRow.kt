// A flagged transaction's row with "Looks right" under it, so a glance is enough to clear it. Used by
// Review's flag lists and by Overview's "Needs a look" card; the website's two lists have the same button
// (flaggedRow in public/js/views/overview.js, flaggedItem in review.js).
//
// "Looks right" is the same change the transaction's sheet makes (an edit of type looks-right), so it is
// kept, sent and undone like any other: the waiting notice on Review has its Undo.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.theme.Metrics

/** The row's own padding at its left (8dp) plus the round badge and the gap after it: where the merchant's name starts. */
private val BUTTON_INDENT = 8.dp + Metrics.rowIcon + 12.dp

/** The toast after "Looks right", and after "Mark all as right" says how many. */
private const val MARKED_AS_RIGHT = "Marked as right"

/** A flagged transaction as a row, with its "Looks right" button below. */
@Composable
fun FlaggedRow(page: PageContext, transaction: Transaction) {
    Column {
        TransactionRow(
            database = page.database,
            transaction = transaction,
            onClick = { page.actions.openTransaction(transaction) },
            showDate = true,
            showFlagReason = true,
        )
        Chip(
            text = "Looks right",
            icon = FinTrackIcons.Check,
            onClick = {
                val problem = page.actions.saveEdits(listOf(Edit.looksRight(transaction.id)))
                page.actions.showMessage(problem.ifEmpty { MARKED_AS_RIGHT })
            },
            modifier = Modifier.padding(start = BUTTON_INDENT, bottom = 8.dp),
        )
    }
}