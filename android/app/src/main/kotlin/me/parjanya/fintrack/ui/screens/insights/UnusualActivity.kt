// Unusual activity, shared by Insights, Review and Overview: the list of unusual items, one item laid
// out with its buttons ("Looks fine", "Restore"), the "Marked as fine" fold, and the one-line summary
// Overview shows. The same pieces as the website's unusualActivity, unusualItemHtml and
// markedFineList (public/js/views/insights.js and review.js) and unusualSummaryText (overview.js).

package me.parjanya.fintrack.ui.screens.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.allowedCategoryKinds
import me.parjanya.fintrack.core.data.dismissChange
import me.parjanya.fintrack.core.data.restoreChange
import me.parjanya.fintrack.core.finance.Anomaly
import me.parjanya.fintrack.core.finance.AnomalyType
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
import me.parjanya.fintrack.core.finance.dismissalChecker
import me.parjanya.fintrack.core.finance.dismissedIds
import me.parjanya.fintrack.core.finance.entriesToDismiss
import me.parjanya.fintrack.core.finance.findAnomalies
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.screens.activity.ActivityFilters
import me.parjanya.fintrack.ui.screens.activity.filtersAsQuery
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import java.time.LocalDate
import java.time.YearMonth

/** Under an unusual item on Review, this many of its transactions are listed; a category running high can have dozens. */
private const val MOST_TRANSACTIONS_LISTED = 4

/**
 * Everything unusual in the last 60 days, split into what still needs a look and what you've already
 * marked as fine. Both lists are newest first.
 */
data class UnusualActivity(
    val needsALook: List<Anomaly>,
    val markedFine: List<Anomaly>,
)

/**
 * Works out the unusual items and sorts them into [UnusualActivity.needsALook] and
 * [UnusualActivity.markedFine]. Both are taken from one findAnomalies call, so the sums are done once.
 *
 * Only the items you marked yourself are in markedFine, since those are the ones Restore can bring
 * back. An item hidden because its purchases were covered by another one you marked comes back when
 * you restore that one.
 *
 * @param today the day the numbers are worked out for (page.today)
 */
fun unusualActivity(database: Database, settings: AppSettings, today: LocalDate): UnusualActivity {
    val isDismissed = dismissalChecker(settings.dismissed)
    val dismissedByYou = dismissedIds(settings.dismissed)
    val everything = findAnomalies(database, today)
    return UnusualActivity(
        needsALook = everything.filter { anomaly -> !isDismissed(anomaly) },
        markedFine = everything.filter { anomaly -> anomaly.id in dismissedByYou },
    )
}

/**
 * Works out [unusualActivity] for a page, only again when the data, the settings or the day change.
 * Call it from a composable; it caches the answer with remember.
 */
@Composable
fun rememberUnusualActivity(page: PageContext): UnusualActivity {
    return remember(page.database, page.settings.dismissed, page.today) {
        unusualActivity(page.database, page.settings, page.today)
    }
}

/**
 * One unusual item: what it is, when and in which category, the amount, the sentence explaining why,
 * and its buttons.
 *
 * @param showTransactions list the transactions involved under the sentence (Review does; Insights keeps it short)
 * @param isMarkedFine an item you've already marked as fine: it gets a Restore button instead
 */
@Composable
fun UnusualItem(
    page: PageContext,
    anomaly: Anomaly,
    modifier: Modifier = Modifier,
    showTransactions: Boolean = false,
    isMarkedFine: Boolean = false,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // A category running high is about the month so far, not one day.
    val whenText = if (anomaly.type == AnomalyType.SURGE) {
        "${formatMonthName(YearMonth.from(anomaly.date))} so far"
    } else {
        formatShortDate(anomaly.date)
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = anomaly.title, style = type.rowTitle, color = colors.text)
                Text(text = "$whenText · ${anomaly.category}", style = type.secondary, color = colors.muted)
            }
            AmountText(text = formatMoney(anomaly.amount))
        }

        // The sentence has amounts in it, so it blurs with Hide amounts.
        Text(text = anomaly.message, style = type.secondary, color = colors.faint, modifier = Modifier.hiddenWhenPrivate())

        if (showTransactions && !isMarkedFine) InvolvedTransactions(page, anomaly)

        UnusualItemButtons(page, anomaly, showTransactions, isMarkedFine)
    }
}

/**
 * The transactions behind an unusual item, in the order the item lists them, with "and 2 more
 * purchases" after the first few.
 */
@Composable
private fun InvolvedTransactions(page: PageContext, anomaly: Anomaly) {
    val colors = FinTrackTheme.colors

    val transactions = anomaly.transactionIds.mapNotNull { transactionId -> page.database.transactionsById[transactionId] }
    val shown = transactions.take(MOST_TRANSACTIONS_LISTED)
    val hiddenCount = transactions.size - shown.size

    Column {
        for (transaction in shown) {
            TransactionRow(
                database = page.database,
                transaction = transaction,
                onClick = { page.actions.openTransaction(transaction) },
                showDate = true,
            )
        }
        if (hiddenCount > 0) {
            Text(
                text = "and ${countOf(hiddenCount, "more purchase")}",
                style = FinTrackTheme.type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/**
 * The buttons under an unusual item:
 *  - a category running high links to that category's purchases in Activity (there's no one
 *    transaction to open);
 *  - any other item opens its first transaction, unless the transactions are listed already;
 *  - an unusually large purchase also gets "Mark as one-time" (changes the purchase's category to One-time),
 *    for a trip or a big one-off buy that isn't part of your normal spending;
 *  - "Looks fine" hides it from now on, and "Restore" brings a hidden one back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnusualItemButtons(page: PageContext, anomaly: Anomaly, showTransactions: Boolean, isMarkedFine: Boolean) {
    FlowRow(
        modifier = Modifier.padding(top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isMarkedFine) {
            FinTrackButton(
                text = "Restore",
                icon = FinTrackIcons.Undo,
                onClick = {
                    page.actions.changeSettings(restoreChange(anomaly.id))
                    page.actions.showMessage("Showing it again")
                },
            )
            return@FlowRow
        }

        if (anomaly.type == AnomalyType.SURGE) {
            FinTrackButton(
                text = "See purchases",
                // The category's purchases in that month, as the website's link (categoryMonthSearchHref).
                onClick = {
                    val month = YearMonth.from(anomaly.date)
                    page.actions.open(Route.Activity(query = filtersAsQuery(ActivityFilters(category = anomaly.category, search = "month:$month"))))
                },
            )
        } else if (!showTransactions) {
            val firstTransaction = anomaly.transactionIds.firstNotNullOfOrNull { transactionId -> page.database.transactionsById[transactionId] }
            if (firstTransaction != null) {
                FinTrackButton(text = "Details", onClick = { page.actions.openTransaction(firstTransaction) })
            }
        }

        // Only when the purchase can be moved: a split has its own categories, so it has no One-time to pick.
        val largeTransaction = anomaly.transactionIds.firstOrNull()?.let { transactionId -> page.database.transactionsById[transactionId] }
        if (anomaly.type == AnomalyType.LARGE && largeTransaction != null && Kind.ONE_OFF in allowedCategoryKinds(largeTransaction)) {
            FinTrackButton(
                text = "Mark as one-time",
                onClick = {
                    // The same category change the edit form makes; Undo is in the notice on the transaction and on Review.
                    val problem = page.actions.saveEdits(listOf(Edit.category(largeTransaction.id, ONE_TIME_CATEGORY)))
                    page.actions.showMessage(problem.ifEmpty { "Marked as one-time" })
                },
            )
        }

        FinTrackButton(
            text = "Looks fine",
            icon = FinTrackIcons.Check,
            style = ButtonStyle.TONAL,
            // The entries remember the item and each purchase it covered, so the same purchase stays hidden
            // if it comes back as a different item later (see Dismissals.kt).
            onClick = {
                page.actions.changeSettings(dismissChange(entriesToDismiss(anomaly.id, page.database, page.today)))
                page.actions.showMessage("Marked as fine")
            },
        )
    }
}

/**
 * "Marked as fine (2)", folded away: the items you dismissed that still apply, each with a Restore
 * button. Nothing when there are none.
 */
@Composable
fun MarkedFineFold(page: PageContext, markedFine: List<Anomaly>, modifier: Modifier = Modifier) {
    if (markedFine.isEmpty()) return

    val colors = FinTrackTheme.colors
    var isOpen by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .pressable(onClickLabel = if (isOpen) "Fold away" else "Show", onClick = { isOpen = !isOpen })
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(text = "Marked as fine (${markedFine.size})", style = FinTrackTheme.type.bodyStrong, color = colors.muted)
            Icon(
                imageVector = if (isOpen) FinTrackIcons.ArrowUp else FinTrackIcons.ChevronDown,
                contentDescription = null,
                tint = colors.faint,
                modifier = Modifier.size(18.dp),
            )
        }

        if (isOpen) {
            markedFine.forEachIndexed { index, anomaly ->
                if (index > 0) RowDivider(Modifier.padding(vertical = 12.dp))
                UnusualItem(page = page, anomaly = anomaly, isMarkedFine = true)
            }
        }
    }
}

/** How Overview names each kind of unusual item: one, then several. */
private val UNUSUAL_TYPE_NAMES = listOf(
    Triple(AnomalyType.DUPLICATE, "possible duplicate", "possible duplicates"),
    Triple(AnomalyType.LARGE, "large purchase", "large purchases"),
    Triple(AnomalyType.SURGE, "category running high", "categories running high"),
)

/** "1 possible duplicate, 1 large purchase and 3 categories running high" */
fun unusualSummaryText(unusual: List<Anomaly>): String {
    val parts = mutableListOf<String>()
    for ((anomalyType, oneName, severalName) in UNUSUAL_TYPE_NAMES) {
        val count = unusual.count { anomaly -> anomaly.type == anomalyType }
        if (count > 0) parts.add("$count ${if (count == 1) oneName else severalName}")
    }
    if (parts.size < 2) return parts.joinToString("")
    return "${parts.dropLast(1).joinToString(", ")} and ${parts.last()}"
}
