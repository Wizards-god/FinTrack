// "Couldn’t apply" on Review: changes and notes the nightly sync read but couldn't apply, with what each was,
// why, and Redo or Dismiss. The same card as the website's couldntApplyCard (public/js/views/review.js);
// where the refusals come from is explained in core data/FailedEdits.kt.
//
// Redo sends a change again (queued like any edit); for a note it opens Write a note with its text, so you
// can fix the line before it goes. Dismiss hides the card on this phone.

package me.parjanya.fintrack.ui.screens.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.FailedEdit
import me.parjanya.fintrack.core.data.FailedKind
import me.parjanya.fintrack.core.format.splitAmounts
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/**
 * @param onWriteNote opens Write a note with this text in it (Redo on a refused note)
 */
@Composable
fun CouldntApplyCard(page: PageContext, onWriteNote: (String) -> Unit) {
    val refused = page.failedEdits
    if (refused.isEmpty()) return

    Card {
        TitleWithCount("Couldn’t apply", refused.size)
        Text(
            text = "The nightly sync read these but couldn’t apply them. Redo sends one again; Dismiss hides it on this phone.",
            style = FinTrackTheme.type.secondary,
            color = FinTrackTheme.colors.faint,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        refused.forEachIndexed { index, failed ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            RefusedItem(page, failed, onWriteNote)
        }
    }
}

/** One refusal: what it was, why, and its buttons. */
@Composable
private fun RefusedItem(page: PageContext, failed: FailedEdit, onWriteNote: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // A refusal the phone doesn't remember (sent from the website, say) can't be redone, only dismissed.
    val canRedo = when (failed.kind) {
        FailedKind.CHANGE -> failed.change != null
        FailedKind.NOTE -> true
        FailedKind.UNKNOWN -> false
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = failed.title, style = type.rowTitle, color = colors.text)
        // Amounts in the reason blur under Hide amounts, like amounts in every other sentence.
        SentenceWithAmounts(
            parts = splitAmounts(asSentence(failed.reason)).map { part -> SentencePart(part.text, part.isAmount) },
            style = type.secondary,
            color = colors.muted,
        )
        Row(modifier = Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canRedo) {
                FinTrackButton(
                    text = "Redo",
                    icon = FinTrackIcons.Sync,
                    onClick = {
                        if (failed.kind == FailedKind.NOTE) {
                            page.actions.dismissFailed(failed.fileId) // answered: its text is in the note box now
                            onWriteNote(failed.text)
                        } else {
                            val problem = page.actions.redoFailedChange(failed)
                            if (problem.isNotEmpty()) page.actions.showMessage(problem)
                        }
                    },
                )
            }
            FinTrackButton(text = "Dismiss", style = ButtonStyle.TEXT, onClick = { page.actions.dismissFailed(failed.fileId) })
        }
    }
}