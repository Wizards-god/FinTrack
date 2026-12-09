// "Notes for tonight's sync" on Review: write a note in plain English, and the next nightly Claude run
// applies it (see data/Notes.kt for how it travels). Each waiting note shows where it is, with Undo.
// Snap a receipt sits under Write a note: a photo of a receipt goes into the same FinTrack folder for the
// same nightly run, the way a screenshot shared to FinTrack does (data/ScreenshotQueue.kt). Under it, a quiet
// "Add to home screen" puts the Note for tonight shortcut there (shortcuts/NoteShortcut.kt); it goes away once
// the shortcut is on the home screen.

package me.parjanya.fintrack.ui.screens.review

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import me.parjanya.fintrack.ui.components.rememberFullHeightSheetState
import me.parjanya.fintrack.ui.components.rememberSyncedTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.data.PendingNote
import me.parjanya.fintrack.shortcuts.addNoteToHomeScreen
import me.parjanya.fintrack.shortcuts.rememberNoteOnHomeScreen
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Nov 17, 9:35 AM": when a note was written. */
private val WRITTEN_AT = DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US)

/** The kinds of line a note can hold, as examples in the sheet. The same as the website's. */
private const val EXAMPLE_LINES = "The cash deposit on Aug 17 was money from home, count it as Family Support\n" +
    "Always put Walmart under Groceries and don't ask for a receipt\n" +
    "The campus shop charge on Aug 24 was school supplies (Education)"

/**
 * @param onWriteNote opens the Write a note sheet. Review owns the sheet, because a refused note's Redo and
 *   the "Note for tonight" shortcut open it too, with their own text.
 */
@Composable
fun NotesCard(page: PageContext, onWriteNote: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val isDemo = page.database.source == DataSource.DEMO
    val context = LocalContext.current
    val isOnHomeScreen = rememberNoteOnHomeScreen()

    Card(
        title = "Notes for tonight's sync",
        subtitle = "Tell Claude what something was, or how to sort things from now on. The next nightly run applies every line.",
    ) {
        page.notes.forEachIndexed { index, note ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            WaitingNote(note = note, isDemo = isDemo, onUndo = { page.actions.undoNote(note) })
        }
        if (page.notes.isNotEmpty()) RowDivider(Modifier.padding(vertical = 12.dp))

        FinTrackButton(
            text = "Write a note",
            icon = FinTrackIcons.Edit,
            style = ButtonStyle.PRIMARY,
            onClick = onWriteNote,
            modifier = Modifier.fillMaxWidth(),
        )
        FinTrackButton(
            text = "Snap a receipt",
            icon = FinTrackIcons.Camera,
            style = ButtonStyle.TONAL,
            onClick = page.actions.snapReceipt,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
        )
        // Quiet, and only until the shortcut is there: one tap on the home screen then opens this sheet.
        if (!isOnHomeScreen) {
            FinTrackButton(
                text = "Add to home screen",
                style = ButtonStyle.TEXT,
                onClick = { addNoteToHomeScreen(context, page.actions.showMessage) },
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
        if (isDemo) {
            Text(
                text = "In the demo, notes stay on this phone and receipts aren't uploaded.",
                style = type.caption,
                color = colors.faint,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/** One note that hasn't been applied yet: its text, where it is, and Undo. */
@Composable
private fun WaitingNote(note: PendingNote, isDemo: Boolean, onUndo: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val writtenAt = runCatching { LocalDateTime.parse(note.writtenAt).format(WRITTEN_AT) }.getOrDefault("")
    val whereItIs = when {
        isDemo -> "Demo: stays on this phone"
        note.isSent -> "In your FinTrack folder · applies tonight"
        else -> "On this phone · sent at the next sync"
    }

    Row(verticalAlignment = Alignment.Top) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = note.text, style = type.body, color = colors.text, maxLines = 4, modifier = Modifier.hiddenWhenPrivate())
            Text(text = "$writtenAt · $whereItIs", style = type.caption, color = colors.faint)
        }
        FinTrackButton(text = "Undo", icon = FinTrackIcons.Undo, style = ButtonStyle.TEXT, onClick = onUndo)
    }
}

/** The sheet a note is written in: a big text box, examples, and Save. [startingText] fills the box (Redo, or text shared to FinTrack). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteSheet(startingText: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    var text by rememberSaveable { mutableStateOf(startingText) }
    val focus = remember { FocusRequester() }
    val fieldState = rememberSyncedTextFieldState(text) { typed -> text = typed }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberFullHeightSheetState(),
        shape = Shapes.sheet,
        containerColor = colors.surface,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Metrics.textMargin)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Save sits beside the title, so the keyboard can never cover it.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = "A note for Claude", style = type.cardTitle, color = colors.text, modifier = Modifier.weight(1f))
                FinTrackButton(
                    text = "Save",
                    icon = FinTrackIcons.Check,
                    style = ButtonStyle.PRIMARY,
                    enabled = text.isNotBlank(),
                    onClick = { onSave(text) },
                )
            }
            Text(
                text = "One instruction per line, in plain English. \"Always…\" lines become standing rules; everything else is applied once.",
                style = type.secondary,
                color = colors.muted,
            )

            // The text box: a soft rounded field, like One UI's.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 140.dp)
                    .clip(Shapes.inner)
                    .background(colors.surfaceRaised)
                    .padding(14.dp),
            ) {
                if (text.isEmpty()) {
                    Text(text = "The \$40 Zelle from Jordan on Oct 3 was paying me back for dinner", style = type.body, color = colors.faint)
                }
                BasicTextField(
                    state = fieldState,
                    textStyle = type.body.copy(color = colors.text),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 112.dp)
                        .focusRequester(focus),
                )
            }

            NoteBox {
                Text(text = "For example", style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.muted)
                Text(text = EXAMPLE_LINES, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }

    // Open with the keyboard up, ready to type.
    LaunchedEffect(Unit) {
        try {
            focus.requestFocus()
        } catch (_: IllegalStateException) {
            // The field isn't on screen yet or any more; there is nothing to focus.
        }
    }
}
