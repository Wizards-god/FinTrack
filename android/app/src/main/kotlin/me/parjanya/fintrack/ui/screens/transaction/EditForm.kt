// Editing a transaction from the app: its category, its note, and for purchases "also for every
// purchase at this place". The same choices and the same rules as the website's edit form
// (public/js/ui/transaction-sheet.js and saveEditForm in public/js/data/changes.js).
//
// What's saved shows straight away; the nightly sync makes it permanent. Also here: the notice that
// says a change is waiting, with Undo for each.

package me.parjanya.fintrack.ui.screens.transaction

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import me.parjanya.fintrack.ui.components.rememberSyncedTextFieldState
import me.parjanya.fintrack.ui.components.cutToLength
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.allowedCategoryKinds
import me.parjanya.fintrack.core.data.cleanNote
import me.parjanya.fintrack.core.finance.countsAsSpending
import me.parjanya.fintrack.core.finance.hasHousingPart
import me.parjanya.fintrack.core.format.formatLongDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.SwitchRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes

/** The website's limit on a note's length. */
private const val LONGEST_NOTE = 300

/** True when the Edit button is offered: a cancelled-out ("void") transaction can't be changed. */
fun canEdit(transaction: Transaction): Boolean = transaction.kind != Kind.VOID

/**
 * The edits that would save what's in the form, the way the website works them out: only what
 * actually changed, plus "Looks right" when a flagged transaction's category is changed (that
 * answers the flag).
 */
fun editsFromForm(database: Database, transaction: Transaction, chosenCategory: String, typedNote: String, alwaysForMerchant: Boolean): List<Edit> {
    val edits = mutableListOf<Edit>()
    val categoryChanged = chosenCategory.isNotEmpty() && chosenCategory != transaction.category
    val note = cleanNote(typedNote)
    if (categoryChanged) edits.add(Edit.category(transaction.id, chosenCategory))
    if (note != transaction.note) edits.add(Edit.note(transaction.id, note))
    // A standing rule is for spending categories only, so it is never saved while One-time is chosen.
    val chosenCategoryKind = database.categories[chosenCategory.ifEmpty { transaction.category }]?.kind
    if (alwaysForMerchant && chosenCategoryKind == Kind.SPEND) {
        edits.add(Edit.merchantCategory(transaction.merchant, chosenCategory.ifEmpty { transaction.category }))
    }
    if (categoryChanged && transaction.flag != null) edits.add(Edit.looksRight(transaction.id))
    return edits
}

/**
 * The categories this transaction may move to, by group, in the database's own order. Its current
 * category is always among them, so the form opens with it chosen.
 */
private fun categoryChoices(database: Database, transaction: Transaction): Map<String, List<String>> {
    val allowedKinds = allowedCategoryKinds(transaction)
    val byGroup = LinkedHashMap<String, MutableList<String>>()
    for (category in database.categories.values) {
        val isCurrent = category.name == transaction.category
        if (category.kind !in allowedKinds && !isCurrent) continue
        byGroup.getOrPut(category.group) { mutableListOf() }.add(category.name)
    }
    return byGroup
}

/**
 * The form. [onSave] gets the edits and answers why they can't be saved ("" when they were); the
 * sheet goes back to the details by itself once they are.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditForm(
    database: Database,
    transaction: Transaction,
    onSave: (List<Edit>) -> String,
    onCancel: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val canChangeCategory = allowedCategoryKinds(transaction).isNotEmpty()

    var chosenCategory by rememberSaveable(transaction.id) { mutableStateOf(transaction.category) }
    var typedNote by rememberSaveable(transaction.id) { mutableStateOf(transaction.note) }
    val noteState = rememberSyncedTextFieldState(typedNote) { typed -> typedNote = typed }
    var alwaysForMerchant by rememberSaveable(transaction.id) { mutableStateOf(false) }
    var problem by rememberSaveable(transaction.id) { mutableStateOf("") }

    fun save() {
        val edits = editsFromForm(database, transaction, if (canChangeCategory) chosenCategory else "", typedNote, alwaysForMerchant)
        problem = if (edits.isEmpty()) "Nothing changed." else onSave(edits)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Save sits beside the title, so the keyboard can never cover it (as in the note sheet).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = "Edit transaction", style = type.cardTitle, color = colors.text, modifier = Modifier.weight(1f).semantics { heading() })
            FinTrackButton(text = "Cancel", style = ButtonStyle.TEXT, onClick = onCancel)
            FinTrackButton(text = "Save", icon = FinTrackIcons.Check, style = ButtonStyle.PRIMARY, onClick = ::save)
        }
        // Only the amount hides under Hide amounts, as on the website.
        FlowRow {
            Text(text = "${transaction.merchant} · ", style = type.secondary, color = colors.muted)
            AmountText(text = formatSignedMoney(transaction.amount), style = type.secondary, color = colors.muted)
            Text(text = " · ${formatLongDate(transaction.date)}", style = type.secondary, color = colors.muted)
        }
        if (problem.isNotEmpty()) {
            Text(text = problem, style = type.secondary, color = colors.negative, modifier = Modifier.padding(top = 4.dp))
        }

        FieldLabel("Category")
        // "Was Travel" and a button to move it back, for a one-time purchase that remembers where it came from.
        val wasCategory = transaction.wasCategory
        if (canChangeCategory && transaction.kind == Kind.ONE_OFF && wasCategory in database.categories) {
            Text(text = "Was $wasCategory", style = type.caption, color = colors.faint)
            FinTrackButton(text = "Move back to $wasCategory", style = ButtonStyle.TONAL, onClick = { chosenCategory = wasCategory })
        }
        if (canChangeCategory) {
            for ((group, names) in categoryChoices(database, transaction)) {
                Text(text = group, style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.faint, modifier = Modifier.padding(top = 6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (name in names) {
                        // A one-time purchase suggests the category it came from, so moving it back is one tap.
                        val isSuggestion = transaction.kind == Kind.ONE_OFF && name == transaction.wasCategory && name != chosenCategory
                        Chip(
                            text = if (isSuggestion) "$name (was)" else name,
                            isSelected = name == chosenCategory,
                            icon = if (name == chosenCategory) FinTrackIcons.Check else null,
                            onClick = { chosenCategory = name },
                        )
                    }
                }
            }
        } else {
            Text(text = transaction.category.ifEmpty { "—" }, style = type.body, color = colors.text)
            val reason = if (transaction.split != null) "This transaction is split across categories. Ask in a note to change it." else "Ask in a note to change this."
            Text(text = reason, style = type.caption, color = colors.faint)
        }

        FieldLabel("Note")
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Shapes.inner)
                .background(colors.surfaceRaised)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (typedNote.isEmpty()) Text(text = "Add a note", style = type.body, color = colors.faint)
            BasicTextField(
                state = noteState,
                inputTransformation = cutToLength(LONGEST_NOTE),
                textStyle = type.body.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                // Not hidden under Hide amounts: you need to read what you're typing.
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // A standing rule, offered for purchases and refunds only, and not while One-time is chosen
        // (standing rules are for spending categories).
        val chosenIsOneTime = database.categories[chosenCategory]?.kind == Kind.ONE_OFF
        if (canChangeCategory && (countsAsSpending(transaction) || hasHousingPart(transaction)) && !chosenIsOneTime) {
            SwitchRow(
                title = "Also for every purchase at ${transaction.merchant}, now and from now on",
                detail = "Past purchases change tonight, and new ones are sorted the same way.",
                isOn = alwaysForMerchant,
                onChange = { isOn -> alwaysForMerchant = isOn },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.sectionHeader,
        color = FinTrackTheme.colors.accent,
        modifier = Modifier.padding(top = 16.dp).semantics { heading() },
    )
}

/**
 * "Saved — applies at tonight's sync", with what was changed and an Undo for each change. Shown
 * while a change you made hasn't been applied by the nightly sync yet.
 */
@Composable
fun PendingNotice(database: Database, transaction: Transaction, onUndo: (changeId: String, isUnsent: Boolean) -> Unit) {
    if (transaction.pendingChanges.isEmpty()) return
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val isOnlyOnThisPhone = transaction.pendingChanges.any { pending -> pending.unsent }
    val title = when {
        // The website's wording, with "phone" for its "device".
        !isOnlyOnThisPhone -> "Saved — applies at tonight’s sync"
        database.source == DataSource.DEMO -> "Saved — in the demo, changes stay on this phone"
        else -> "Saved on this phone — sent when you next sync"
    }

    NoteBox(modifier = Modifier.padding(top = 16.dp), color = colors.accentTint) {
        Text(text = title, style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.accent)
        for (pending in transaction.pendingChanges) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = pending.describe, style = type.secondary, color = colors.text, modifier = Modifier.weight(1f).hiddenWhenPrivate())
                FinTrackButton(text = "Undo", icon = FinTrackIcons.Undo, style = ButtonStyle.TEXT, onClick = { onUndo(pending.changeId, pending.unsent) })
            }
        }
    }
}
