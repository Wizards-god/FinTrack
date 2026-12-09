// The detail sheet: everything about one transaction. It slides up from the bottom, and the back
// gesture or a swipe down closes it. The same content as the website's (public/js/ui/transaction-sheet.js).
// Edit turns the sheet into the edit form (EditForm.kt) and back.

package me.parjanya.fintrack.ui.screens.transaction

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.data.drive.DownloadedFile
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.finance.KIND_DESCRIPTIONS
import me.parjanya.fintrack.core.finance.categoryLabel
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.finance.countsAsSpending
import me.parjanya.fintrack.core.finance.hasHousingPart
import me.parjanya.fintrack.core.finance.hasOneTimePart
import me.parjanya.fintrack.core.format.formatClockTime
import me.parjanya.fintrack.core.format.formatLongDate
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.ui.components.ActionRow
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.FlagPill
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/** Where a transaction came from, in plain words. */
private fun sourceName(source: String): String = when {
    source == "cashflow" -> "Bank feed"
    source == "manual" -> "Added by hand"
    source == "override" -> "Your override note"
    source.endsWith("_screenshot") -> "Card app screenshot"
    else -> source.ifEmpty { "—" }
}

/** Who sorted a transaction into its category, in plain words. */
private fun sortedByName(sortedBy: String): String = when (sortedBy) {
    "rule" -> "A standing rule"
    "claude" -> "Claude"
    "override" -> "Your override note"
    "receipt" -> "Matched receipt"
    "user" -> "You"
    else -> sortedBy.ifEmpty { "—" }
}

/** The heading over a flag's explanation. */
private fun flagTitle(flagType: String): String = when (flagType) {
    "needs_receipt" -> "Needs a receipt"
    "unclear" -> "Unclear"
    "check" -> "Check my guess"
    "unmatched" -> "Unmatched"
    else -> "Review"
}

/**
 * @param onOpenTransaction shows another transaction in the sheet: the other half of a transfer or refund
 * @param onSaveEdits saves edits; answers why they can't be saved, or "" when they were
 * @param onUndoChange takes back a change that hasn't been applied yet
 * @param onOpenMerchant opens the page of every purchase at a place
 * @param loadReceipt downloads a receipt file from Drive to show its picture; null when it can't be had
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionSheet(
    database: Database,
    transaction: Transaction,
    onOpenTransaction: (Transaction) -> Unit,
    onSaveEdits: (List<Edit>) -> String,
    onUndoChange: (changeId: String, isUnsent: Boolean) -> Unit,
    onOpenMerchant: (String) -> Unit,
    loadReceipt: suspend (fileId: String) -> DownloadedFile?,
    onDismiss: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    var isEditing by rememberSaveable(transaction.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden),
        shape = Shapes.sheet,
        containerColor = colors.surface,
        contentColor = colors.text,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
        dragHandle = { SheetHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Metrics.textMargin)
                .padding(bottom = 24.dp),
        ) {
            if (isEditing) {
                EditForm(
                    database = database,
                    transaction = transaction,
                    onSave = { edits ->
                        val problem = onSaveEdits(edits)
                        if (problem.isEmpty()) isEditing = false // back to the details, now showing the change
                        problem
                    },
                    onCancel = { isEditing = false },
                )
                return@Column
            }

            SheetHeader(transaction, onEdit = if (canEdit(transaction)) ({ isEditing = true }) else null)
            PendingNotice(database, transaction, onUndoChange)
            FlagSection(
                transaction,
                onLooksRight = {
                    // Saving can't fail for this edit, so the answer (why it couldn't be saved) isn't needed.
                    val _ = onSaveEdits(listOf(Edit.looksRight(transaction.id)))
                },
            )
            NoteSection(transaction)
            SplitSection(transaction)
            ReceiptSection(database, transaction, loadReceipt)
            DetailsSection(database, transaction, onOpenTransaction)
            // Purchases and refunds, one-time and housing ones too.
            if (countsAsSpending(transaction) || hasOneTimePart(transaction) || hasHousingPart(transaction)) {
                ActionRow(
                    title = "All purchases at ${transaction.merchant}",
                    detail = "Every visit, by month",
                    onClick = { onOpenMerchant(transaction.merchant) },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

/** The short bar at the top of a sheet that says "drag me". */
@Composable
private fun SheetHandle() {
    Box(
        modifier = Modifier
            .padding(top = 10.dp, bottom = 14.dp)
            .size(width = 40.dp, height = 4.dp)
            .clip(Shapes.pill)
            .background(FinTrackTheme.colors.axisLine),
    )
}

/**
 * The kind, the amount, the merchant, the day, and what the kind means for the totals.
 *
 * @param onEdit opens the edit form; null when this transaction can't be edited
 */
@Composable
private fun SheetHeader(transaction: Transaction, onEdit: (() -> Unit)?) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // Housing that is set apart says so here, though its saved kind is plain spending (see DatabaseBuilder.kt).
    val shownKind = if (hasHousingPart(transaction) && transaction.split == null) Kind.HOUSING else transaction.kind
    val kind = KIND_DESCRIPTIONS[shownKind]
    val isMoneyIn = transaction.amount > 0
    val time = if (transaction.time != null) " · ${formatClockTime(transaction.time)}" else ""
    val reversed = if (transaction.status == TransactionStatus.REVERSED) " · reversed" else ""
    val pending = if (transaction.status == TransactionStatus.PENDING) " · pending" else ""

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = kind?.label ?: transaction.kind.wireName,
            style = type.caption.copy(fontWeight = FontWeight.SemiBold),
            color = colors.muted,
            modifier = Modifier
                .clip(Shapes.pill)
                .background(colors.surfaceRaised)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        if (onEdit != null) FinTrackButton(text = "Edit", icon = FinTrackIcons.Edit, style = ButtonStyle.TONAL, onClick = onEdit)
    }

    AmountText(
        text = formatSignedMoney(transaction.amount),
        style = type.heroNumber.copy(fontSize = type.heroNumber.fontSize * 0.8f),
        color = if (isMoneyIn && !transaction.isExcluded) colors.positive else colors.text,
        modifier = Modifier.padding(top = 12.dp),
    )
    Text(text = transaction.merchant, style = type.cardTitle, color = colors.text, modifier = Modifier.padding(top = 2.dp).semantics { heading() })
    Text(text = formatLongDate(transaction.date) + time + reversed + pending, style = type.secondary, color = colors.muted, modifier = Modifier.padding(top = 2.dp))

    if (kind != null) {
        Text(text = kind.explanation, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 10.dp))
    }
}

/** Why it was flagged, and "Looks right" for when Claude's guess is fine as it is. */
@Composable
private fun FlagSection(transaction: Transaction, onLooksRight: () -> Unit) {
    val flag = transaction.flag ?: return
    val colors = FinTrackTheme.colors

    NoteBox(modifier = Modifier.padding(top = 16.dp), color = colors.warning.copy(alpha = 0.10f)) {
        FlagPill(flagTitle(flag.type))
        Text(text = flag.message, style = FinTrackTheme.type.secondary, color = colors.text, modifier = Modifier.padding(top = 6.dp).hiddenWhenPrivate())
        FinTrackButton(
            text = "Looks right",
            icon = FinTrackIcons.Check,
            style = ButtonStyle.PRIMARY,
            onClick = onLooksRight,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            text = "Tap Looks right if it's fine as it is, or use Edit to change it.",
            style = FinTrackTheme.type.caption,
            color = colors.faint,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun NoteSection(transaction: Transaction) {
    if (transaction.note.isEmpty()) return
    SectionTitle("Note")
    Text(text = transaction.note, style = FinTrackTheme.type.body, color = FinTrackTheme.colors.text, modifier = Modifier.hiddenWhenPrivate())
}

/** The parts of a transaction that was counted as two kinds. */
@Composable
private fun SplitSection(transaction: Transaction) {
    val split = transaction.split ?: return
    SectionTitle("Split")
    for ((index, part) in split.withIndex()) {
        // The built part says HOUSING when that part is set apart, as the header does for an unsplit payment.
        val shownKind = transaction.parts.getOrNull(index)?.kind ?: part.kind
        val kindLabel = KIND_DESCRIPTIONS[shownKind]?.label ?: shownKind.wireName
        LabelValueRow(label = part.category, detail = kindLabel, value = formatMoney(part.amount), isAmount = true)
    }
}

/** Account, category, where it came from, and the transaction it's linked to. */
@Composable
private fun DetailsSection(database: Database, transaction: Transaction, onOpenTransaction: (Transaction) -> Unit) {
    val account = database.accounts[transaction.accountId]
    val pairedTransaction = if (transaction.pairedId.isNotEmpty()) database.transactionsById[transaction.pairedId] else null
    val counterpartyLabel = if (transaction.amount < 0) "To" else "From"

    SectionTitle("Details")
    val accountDetail = if (account != null && account.mask.isNotEmpty()) "··${account.mask}" else null
    LabelValueRow(label = "Account", value = database.accountName(transaction.accountId), detail = accountDetail)
    if (!transaction.isExcluded && transaction.category.isNotEmpty()) {
        // A one-time purchase says where it came from: "One-time · was Travel". Its group is also called One-time, so it adds nothing.
        val groupDetail = transaction.group.takeIf { group -> group != transaction.category }
        LabelValueRow(label = "Category", value = categoryLabel(transaction), detail = groupDetail)
    }
    if (transaction.counterpartyId.isNotEmpty()) {
        LabelValueRow(label = counterpartyLabel, value = database.accountName(transaction.counterpartyId))
    }
    LabelValueRow(label = "Source", value = sourceName(transaction.source))
    LabelValueRow(label = "Sorted by", value = sortedByName(transaction.sortedBy))
    if (transaction.bankText.isNotEmpty()) {
        LabelValueRow(label = "Bank description", value = transaction.bankText)
    }

    if (pairedTransaction != null) {
        Spacer(Modifier.height(6.dp))
        ActionRow(
            title = "Linked: ${pairedTransaction.merchant}",
            detail = "${formatShortDate(pairedTransaction.date)} · ${database.accountName(pairedTransaction.accountId)}",
            onClick = { onOpenTransaction(pairedTransaction) },
            modifier = Modifier.padding(horizontal = 0.dp),
        )
    }
}

/** The small heading over each part of the sheet. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.sectionHeader,
        color = FinTrackTheme.colors.accent,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() },
    )
}
