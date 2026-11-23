// Review: flagged transactions, card stretches no screenshot covers, receipts waiting for a match,
// standing rules, and the sync log. The same page as the website's (public/js/views/review.js).

package me.parjanya.fintrack.ui.screens.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.CardGap
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.PendingReceipt
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.finance.cardCoverage
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatTimeAgo
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CountBadge
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.navigation.PageContext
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
    FlagType("unclear", "Unclear", "Claude couldn't tell what this was. Add a note saying what it was, as a .txt in your FinTrack folder."),
    FlagType("check", "Check my guess", "Probably right, but worth a glance. Only write a note if the guess is wrong."),
    FlagType("unmatched", "Unmatched", "Something that didn't line up during the sync."),
)

/** Makes sure a note ends like a sentence before another sentence follows it. */
private fun asSentence(text: String): String {
    val trimmed = text.trim()
    return if (trimmed.endsWith('.') || trimmed.endsWith('!') || trimmed.endsWith('?')) trimmed else "$trimmed."
}

@Composable
fun ReviewScreen(page: PageContext) {
    val database = page.database
    val flagged = remember(database) { database.transactions.filter { transaction -> transaction.flag != null } }
    val gaps = database.card?.gaps.orEmpty()
    val pendingReceipts = database.pendingReceipts
    val nothingWaiting = flagged.isEmpty() && pendingReceipts.isEmpty() && gaps.isEmpty()

    val subtitle = if (flagged.isNotEmpty()) {
        "${countOf(flagged.size, "transaction")} need${if (flagged.size == 1) "s" else ""} a quick look"
    } else {
        "Nothing waiting on you"
    }

    FinTrackScreen(title = "Review", subtitle = subtitle, onBack = page.actions.goBack) {
        if (nothingWaiting) {
            item(key = "all-clear") {
                Card {
                    EmptyState(title = "All clear", message = "Nothing needs you right now. Claude flags anything it can't sort out on its own.")
                }
            }
        }

        // Notes come first: it's where you tell Claude what to fix.
        item(key = "notes") { NotesCard(page) }

        if (gaps.isNotEmpty()) {
            item(key = "gaps") { MissingScreenshotsCard(database, gaps) }
        }

        for (flagType in FLAG_TYPES) {
            val items = flagged.filter { transaction -> transaction.flag?.type == flagType.type }
            if (items.isNotEmpty()) {
                item(key = "flag-${flagType.type}") { FlaggedCard(page, flagType, items) }
            }
        }

        // Flags of a kind this version doesn't know still need to be seen.
        val otherFlagged = flagged.filter { transaction -> FLAG_TYPES.none { flagType -> flagType.type == transaction.flag?.type } }
        if (otherFlagged.isNotEmpty()) {
            item(key = "flag-other") { FlaggedCard(page, FlagType("", "Review", "Something the nightly sync wants you to look at."), otherFlagged) }
        }

        if (pendingReceipts.isNotEmpty()) {
            item(key = "receipts") { PendingReceiptsCard(pendingReceipts) }
        }

        item(key = "log") { SyncLogCard(database) }
        if (database.rules.isNotEmpty()) {
            item(key = "rules") { StandingRulesCard(database) }
        }
    }
}

/** A card heading with a count badge beside it, e.g. "Needs a receipt ③". */
@Composable
private fun TitleWithCount(title: String, count: Int, modifier: Modifier = Modifier) {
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
                        " In your card app, scroll back to these dates, take screenshots, and add them to your FinTrack folder.",
                    style = type.secondary,
                    color = colors.muted,
                )
            }
        }
    }
}

/** One card per kind of flag, e.g. "Needs a receipt (3)", listing those transactions. */
@Composable
private fun FlaggedCard(page: PageContext, flagType: FlagType, items: List<Transaction>) {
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
        }
        for (transaction in items) {
            TransactionRow(
                database = page.database,
                transaction = transaction,
                onClick = { page.actions.openTransaction(transaction) },
                showDate = true,
                showFlagReason = true,
            )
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
            Text(text = entry.summary, style = type.secondary, color = colors.muted, modifier = Modifier.hiddenWhenPrivate())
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
