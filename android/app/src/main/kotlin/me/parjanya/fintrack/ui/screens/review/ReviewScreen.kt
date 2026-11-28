// Review: flagged transactions, unusual activity, card stretches no screenshot covers, receipts waiting
// for a match, how to correct things, standing rules, and the sync log. The same page as the website's (public/js/views/review.js).

package me.parjanya.fintrack.ui.screens.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.CardGap
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.PendingReceipt
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.finance.UNUSUAL_WINDOW_DAYS
import me.parjanya.fintrack.core.finance.cardCoverage
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatTimeAgo
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.core.format.splitAmounts
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.BannerStack
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.ConfirmAction
import me.parjanya.fintrack.ui.components.ConfirmSheet
import me.parjanya.fintrack.ui.components.CountBadge
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FlaggedRow
import me.parjanya.fintrack.ui.components.rememberWaitingOnPhoneBanner
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.navigation.ExportBarAction
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.screens.insights.MarkedFineFold
import me.parjanya.fintrack.ui.screens.insights.UnusualActivity
import me.parjanya.fintrack.ui.screens.insights.UnusualItem
import me.parjanya.fintrack.ui.screens.insights.rememberUnusualActivity
import me.parjanya.fintrack.ui.screens.spendable.gapText
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import java.time.Instant
import kotlin.math.abs

/** How many runs the sync log shows, newest first. */
private const val LOG_ENTRIES_SHOWN = 12

/** One kind of "needs a look" flag the nightly sync can put on a transaction, and how it is explained. */
private data class FlagType(
    val type: String,
    val title: String,
    val hint: String,
)

private val FLAG_TYPES = listOf(
    FlagType(
        "needs_receipt",
        "Needs a receipt",
        "Upload the receipt (photo, screenshot or PDF) to your FinTrack folder. Claude matches it by amount and date, and writes what you bought onto the transaction.",
    ),
    // The website's hint also mentions its "Copy note line" button. The app has no such button, so this keeps the shorter wording.
    FlagType("unclear", "Unclear", "Claude couldn't tell what this was. Add a note saying what it was, as a .txt in your FinTrack folder."),
    FlagType("check", "Check my guess", "Probably right, but worth a glance. Only write a note if the guess is wrong."),
    FlagType("unmatched", "Unmatched", "Something that didn't line up during the sync."),
)

/** Makes sure a note ends like a sentence before another sentence follows it. */
internal fun asSentence(text: String): String {
    val trimmed = text.trim()
    return if (trimmed.endsWith('.') || trimmed.endsWith('!') || trimmed.endsWith('?')) trimmed else "$trimmed."
}

@Composable
fun ReviewScreen(page: PageContext) {
    val database = page.database
    val flagged = remember(database) { database.transactions.filter { transaction -> transaction.flag != null } }
    val gaps = database.card?.gaps.orEmpty()
    val pendingReceipts = database.pendingReceipts
    val unusual = rememberUnusualActivity(page)
    val refused = page.failedEdits
    val nothingWaiting = flagged.isEmpty() && pendingReceipts.isEmpty() && gaps.isEmpty() && unusual.needsALook.isEmpty() && refused.isEmpty()

    // Write a note is open when this text is not null ("" is an empty note). Redo on a refused note, the
    // "Note for tonight" shortcut and text shared to FinTrack all open it with their text.
    var noteSheetText by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(page.noteRequest) {
        val requested = page.noteRequest ?: return@LaunchedEffect
        noteSheetText = requested
        page.actions.noteRequestHandled()
    }

    // The question before marking a whole list as right: the flag type's items waiting for a yes.
    var markingAsRight by remember { mutableStateOf<List<Transaction>?>(null) }

    val waitingOnPhoneNotice = rememberWaitingOnPhoneBanner(page)

    // "1 change couldn’t be applied · 2 transactions need a quick look · 3 unusual things to check"
    val waiting = mutableListOf<String>()
    if (refused.isNotEmpty()) waiting.add("${countOf(refused.size, "change")} couldn’t be applied")
    if (flagged.isNotEmpty()) waiting.add("${countOf(flagged.size, "transaction")} need${if (flagged.size == 1) "s" else ""} a quick look")
    if (unusual.needsALook.isNotEmpty()) waiting.add("${countOf(unusual.needsALook.size, "unusual thing")} to check")
    val subtitle = if (waiting.isNotEmpty()) waiting.joinToString(" · ") else "Nothing waiting on you"

    FinTrackScreen(title = "Review", subtitle = subtitle, onBack = page.actions.goBack, actions = { ExportBarAction(page) }) {
        if (waitingOnPhoneNotice != null) {
            item(key = "waiting-on-phone") { BannerStack(listOf(waitingOnPhoneNotice)) }
        }
        if (nothingWaiting) {
            item(key = "all-clear") {
                Card {
                    EmptyState(title = "All clear", message = "Nothing needs you right now. Claude flags anything it can't sort out on its own.")
                }
            }
        }

        // What the nightly sync couldn't apply comes before everything else: something you did didn't work.
        if (refused.isNotEmpty()) {
            item(key = "couldnt-apply") { CouldntApplyCard(page, onWriteNote = { text -> noteSheetText = text }) }
        }

        // Notes come next: it's where you tell Claude what to fix.
        item(key = "notes") { NotesCard(page, onWriteNote = { noteSheetText = "" }) }
        item(key = "waiting-changes") { WaitingChangesCard(page) }

        if (gaps.isNotEmpty()) {
            item(key = "gaps") { MissingScreenshotsCard(database, gaps) }
        }

        // Unusual activity only has a card when there's something to look at or something marked as fine.
        if (unusual.needsALook.isNotEmpty() || unusual.markedFine.isNotEmpty()) {
            item(key = "unusual") { UnusualActivityReviewCard(page, unusual) }
        }

        for (flagType in FLAG_TYPES) {
            val items = flagged.filter { transaction -> transaction.flag?.type == flagType.type }
            if (items.isNotEmpty()) {
                item(key = "flag-${flagType.type}") { FlaggedCard(page, flagType, items, onMarkAllAsRight = { markingAsRight = items }) }
            }
        }

        // Flags of a kind this version doesn't know still need to be seen.
        val otherFlagged = flagged.filter { transaction -> FLAG_TYPES.none { flagType -> flagType.type == transaction.flag?.type } }
        if (otherFlagged.isNotEmpty()) {
            item(key = "flag-other") {
                FlaggedCard(page, FlagType("", "Review", "Something the nightly sync wants you to look at."), otherFlagged, onMarkAllAsRight = { markingAsRight = otherFlagged })
            }
        }

        if (pendingReceipts.isNotEmpty()) {
            item(key = "receipts") { PendingReceiptsCard(pendingReceipts) }
        }

        item(key = "how-to-correct") { HowToCorrectCard() }
        item(key = "log") { SyncLogCard(database) }
        if (database.rules.isNotEmpty()) {
            item(key = "rules") { StandingRulesCard(database) }
        }
    }

    noteSheetText?.let { startingText ->
        NoteSheet(
            startingText = startingText,
            onSave = { text ->
                page.actions.addNote(text)
                noteSheetText = null
            },
            onDismiss = { noteSheetText = null },
        )
    }

    markingAsRight?.let { transactions ->
        ConfirmSheet(
            title = "Mark ${transactions.size} as right?",
            message = "${countOf(transactions.size, "transaction")} will be marked as looking right and leave Review. Undo is in the waiting notice until tonight's sync applies it.",
            actions = listOf(
                ConfirmAction(
                    text = "Mark ${transactions.size} as right",
                    style = ButtonStyle.PRIMARY,
                    icon = FinTrackIcons.Check,
                    onClick = { markAllAsRight(page, transactions) },
                ),
                ConfirmAction("Cancel", ButtonStyle.TEXT, onClick = {}),
            ),
            onDismiss = { markingAsRight = null },
        )
    }
}

/**
 * Marks every transaction in a list as looking right: one change with one "looks right" line each, so a
 * single Undo takes them all back (the website's markAllRight).
 */
private fun markAllAsRight(page: PageContext, transactions: List<Transaction>) {
    val problem = page.actions.saveEdits(transactions.map { transaction -> Edit.looksRight(transaction.id) })
    page.actions.showMessage(problem.ifEmpty { "Marked ${transactions.size} as right" })
}

/** A card heading with a count badge beside it, e.g. "Needs a receipt ③". */
@Composable
internal fun TitleWithCount(title: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = title, style = FinTrackTheme.type.cardTitle, color = FinTrackTheme.colors.text)
        CountBadge(count)
    }
}

/** Card date ranges no screenshot covers yet, and how much spending that probably hides. */
@Composable
private fun MissingScreenshotsCard(database: Database, gaps: List<CardGap>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val coverage = remember(database) { cardCoverage(database) }

    Card {
        TitleWithCount("Card screenshots missing", gaps.size)
        Text(
            text = "The card balance is exact, but these stretches of card history haven't been itemized.",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )
        if (coverage != null && coverage.notItemizedYet > 1) {
            AmountText(text = "${formatMoney(coverage.notItemizedYet)} not itemized yet", style = type.secondary.copy(fontWeight = FontWeight.SemiBold), color = colors.muted)
        }
        for (gap in gaps) {
            Column(modifier = Modifier.padding(top = 10.dp)) {
                Text(text = gapText(gap.from, gap.to), style = type.bodyStrong, color = colors.text)
                Text(
                    text = asSentence(gap.note.ifEmpty { "No screenshot covers this stretch" }) +
                        " In your card app, scroll to these dates, screenshot them with a little overlap, and drop them in your FinTrack folder.",
                    style = type.secondary,
                    color = colors.muted,
                )
            }
        }
    }
}

/**
 * One card per kind of flag, e.g. "Needs a receipt (3)", listing those transactions, each with "Looks right".
 * With two or more there is "Mark all as right" too, which asks first.
 */
@Composable
private fun FlaggedCard(page: PageContext, flagType: FlagType, items: List<Transaction>, onMarkAllAsRight: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val total = items.sumOf { transaction -> abs(transaction.amount) }

    Card(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 10.dp)) {
        Column(modifier = Modifier.padding(horizontal = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TitleWithCount(flagType.title, items.size, modifier = Modifier.weight(1f))
                AmountText(text = formatMoney(total), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.muted)
            }
            Text(text = flagType.hint, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
            if (items.size >= 2) {
                Chip(text = "Mark all as right", icon = FinTrackIcons.Check, onClick = onMarkAllAsRight, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
        for (transaction in items) {
            FlaggedRow(page, transaction)
        }
    }
}

/** Receipts that were read but haven't matched a transaction yet. */
@Composable
private fun PendingReceiptsCard(pendingReceipts: List<PendingReceipt>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(
        title = "Receipts waiting for a match",
        subtitle = "Read and remembered. Claude retries the match every night as new transactions arrive.",
    ) {
        pendingReceipts.forEachIndexed { index, receipt ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            val date = parseDateOrNull(receipt.date)?.let(::formatShortDate) ?: "no date"
            val waiting = parseDateOrNull(receipt.waitingSince)?.let { since -> " · waiting since ${formatShortDate(since)}" }.orEmpty()

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = receipt.merchant.ifEmpty { receipt.fileName }, style = type.rowTitle, color = colors.text)
                    Text(text = "$date$waiting", style = type.secondary, color = colors.muted)
                    if (receipt.summary.isNotEmpty()) {
                        Text(text = receipt.summary, style = type.secondary, color = colors.faint, modifier = Modifier.hiddenWhenPrivate())
                    }
                }
                val amount = receipt.amount
                if (amount != null) AmountText(text = formatMoney(amount))
            }
        }
    }
}

/**
 * Unusual activity with the transactions behind each item and a "Looks fine" button, and the items you
 * already marked as fine folded away with Restore. The same card as the website's unusualActivityCard.
 */
@Composable
private fun UnusualActivityReviewCard(page: PageContext, unusual: UnusualActivity) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(
        title = "Unusual activity",
        subtitle = "Spending from the last $UNUSUAL_WINDOW_DAYS days that stands out. If it's what you expected, mark it as fine.",
        action = { CardLink("Insights", onClick = { page.actions.open(Route.Insights) }) },
    ) {
        if (unusual.needsALook.isNotEmpty()) {
            Row(modifier = Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CountBadge(unusual.needsALook.size)
            }
        }
        unusual.needsALook.forEachIndexed { index, anomaly ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 12.dp))
            UnusualItem(page = page, anomaly = anomaly, showTransactions = true)
        }
        if (unusual.needsALook.isEmpty()) {
            Text(
                text = "Nothing new. Anything else that looks out of the ordinary will show up here.",
                style = type.secondary,
                color = colors.faint,
            )
        }

        if (unusual.markedFine.isNotEmpty()) {
            RowDivider(Modifier.padding(top = 10.dp))
            MarkedFineFold(page = page, markedFine = unusual.markedFine)
        }
    }
}

/** How to correct things: what to tap, and what a note to the nightly sync looks like. */
@Composable
private fun HowToCorrectCard() {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(
        title = "How to correct things",
        subtitle = "Open any transaction and tap Edit to change its category or add a note. Notes dropped in your FinTrack folder still work too: a .txt file, one instruction per line, in plain English.",
    ) {
        NoteBox {
            Text(
                text = "Aug 31 · Alex (Zelle) · +$28.00 → paying me back for dinner\n" +
                    "The cash deposit on Aug 17 was money from home, count it as Family Support\n" +
                    "Always put Walmart under Groceries and don't ask for a receipt\n" +
                    "The campus shop charge on Aug 24 was school supplies (Education)",
                style = type.secondary,
                color = colors.text,
            )
        }
        Text(
            text = "\"Always…\" lines become standing rules. Everything else is applied once. Processed notes, screenshots and receipts move to FinTrack/Processed so they're never read twice.",
            style = type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

@Composable
private fun SyncLogCard(database: Database) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val newestFirst = database.syncLog.asReversed().take(LOG_ENTRIES_SHOWN)
    val now = Instant.now()

    Card(title = "Sync log") {
        if (newestFirst.isEmpty()) {
            Text(text = "No runs yet", style = type.secondary, color = colors.faint)
        }
        newestFirst.forEachIndexed { index, entry ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            Text(text = "${formatTimeAgo(entry.at, now)} · ${entry.by}", style = type.caption, color = colors.faint)
            // The amounts in a summary blur under Hide amounts, the words stay readable (as on the website).
            SentenceWithAmounts(
                parts = splitAmounts(entry.summary).map { part -> SentencePart(part.text, isAmount = part.isAmount) },
                style = type.secondary,
                color = colors.muted,
            )
        }
    }
}

@Composable
private fun StandingRulesCard(database: Database) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Standing rules (${database.rules.size})") {
        database.rules.forEachIndexed { index, rule ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            Text(text = if (rule.isYours) "yours" else "default", style = type.caption, color = colors.accent)
            Text(text = rule.whenText, style = type.body, color = colors.text)
            Text(text = "→ ${rule.thenText}", style = type.secondary, color = colors.muted)
        }
    }
}
