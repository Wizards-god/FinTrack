// Activity: every transaction, newest first, grouped by day, with search and filters.
// The same page as the website's (public/js/views/activity.js).

package me.parjanya.fintrack.ui.screens.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.matchesSearch
import me.parjanya.fintrack.core.data.parseSearch
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.isInPeriod
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatDayHeading
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.BarIconButton
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.PeriodPicker
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate

/** The "type" filter's choices, and which transaction kinds each one keeps. */
private enum class TypeFilter(val label: String, val kinds: Set<Kind>?) {
    ALL("All types", null),
    SPENDING("Spending", setOf(Kind.SPEND, Kind.REFUND)),
    MONEY_IN("Money in", setOf(Kind.FAMILY, Kind.INCOME)),
    MOVES("Transfers & card payments", setOf(Kind.TRANSFER, Kind.CARD_PAYMENT)),
    TUITION("Tuition", setOf(Kind.TUITION)),
    INVESTED("Invested", setOf(Kind.INVEST)),
    CANCELLED("Cancelled", setOf(Kind.VOID)),
}

/** True when a transaction is in a category, either as a whole or as one part of a split. */
private fun hasCategory(transaction: Transaction, category: String): Boolean {
    return transaction.category == category || transaction.parts.any { part -> part.category == category }
}


/**
 * @param startCategory when Activity is opened from a category's bar on Overview, the category to show
 */
@Composable
fun ActivityScreen(page: PageContext, startCategory: String?) {
    val database = page.database
    val period = page.periodSelection.period

    var search by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf(startCategory) }
    var typeFilterName by rememberSaveable { mutableStateOf(TypeFilter.ALL.name) }
    var flaggedOnly by rememberSaveable { mutableStateOf(false) }
    var hideTransfers by rememberSaveable { mutableStateOf(false) }
    val typeFilter = TypeFilter.valueOf(typeFilterName)

    // The search box speaks the website's search language: words, "phrases", cat:food, >50, on:2026-09-05…
    val parsedSearch = remember(search) { parseSearch(search) }

    val shown = remember(database, period, parsedSearch, category, typeFilter, flaggedOnly, hideTransfers) {
        database.transactions.filter { transaction ->
            // A search with a date in it (on:, from:, to:, month:) looks through every month.
            (parsedSearch.usesDates || isInPeriod(transaction, period)) &&
                (category == null || hasCategory(transaction, category!!)) &&
                (typeFilter.kinds == null || transaction.parts.any { part -> part.kind in typeFilter.kinds }) &&
                (!flaggedOnly || transaction.flag != null) &&
                (!hideTransfers || !transaction.isExcluded) &&
                matchesSearch(transaction, parsedSearch, database)
        }
    }

    // Grouped by day, newest day first (the list already is newest first).
    val days = remember(shown) { shown.groupBy { transaction -> transaction.date }.entries.toList() }
    val spent = remember(shown) { shown.sumOf { transaction -> transaction.parts.filter { it.kind.isSpending }.sumOf { -it.amount } } }

    FinTrackScreen(
        title = "Activity",
        subtitle = "${countOf(shown.size, "transaction")} · ${formatMoney(spent)} spent",
        actions = { StandardBarActions(page) },
    ) {
        item(key = "period") {
            PeriodPicker(page.periodSelection, database, page.realToday, page.actions.selectPeriod)
        }
        item(key = "search") {
            Column {
                SearchField(text = search, onTextChange = { search = it })
                // Anything the search couldn't read is named here and skipped; the rest still works.
                for (problem in parsedSearch.problems) {
                    Text(
                        text = problem,
                        style = FinTrackTheme.type.secondary,
                        color = FinTrackTheme.colors.warning,
                        modifier = Modifier.padding(horizontal = 18.dp).padding(top = 6.dp),
                    )
                }
                if (parsedSearch.usesDates) {
                    Text(
                        text = "Searching every month, because the search has a date in it.",
                        style = FinTrackTheme.type.secondary,
                        color = FinTrackTheme.colors.faint,
                        modifier = Modifier.padding(horizontal = 18.dp).padding(top = 6.dp),
                    )
                }
            }
        }
        item(key = "filters") {
            FilterChips(
                category = category,
                onClearCategory = { category = null },
                typeFilter = typeFilter,
                onNextTypeFilter = {
                    val all = TypeFilter.entries
                    typeFilterName = all[(typeFilter.ordinal + 1) % all.size].name
                },
                flaggedOnly = flaggedOnly,
                onToggleFlagged = { flaggedOnly = !flaggedOnly },
                hideTransfers = hideTransfers,
                onToggleHideTransfers = { hideTransfers = !hideTransfers },
            )
        }

        if (days.isEmpty()) {
            item(key = "empty") {
                Card { EmptyState(title = "Nothing matches", message = "Try another month, or clear a filter.") }
            }
        }

        for ((day, transactions) in days) {
            item(key = "day-$day", contentType = "day") { DayCard(page, database, day, transactions) }
        }
    }
}

/** One day's transactions in a card, under the day's name and what was spent that day. */
@Composable
private fun DayCard(page: PageContext, database: Database, day: LocalDate, transactions: List<Transaction>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val spentThatDay = transactions.sumOf { transaction -> transaction.parts.filter { it.kind.isSpending }.sumOf { -it.amount } }

    Card(contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatDayHeading(day, page.today),
                style = type.secondary.copy(fontWeight = FontWeight.SemiBold),
                color = colors.muted,
                modifier = Modifier.weight(1f),
            )
            if (spentThatDay > 0.004) {
                AmountText(text = formatMoney(spentThatDay), style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.faint)
            }
        }
        for (transaction in transactions) {
            TransactionRow(database, transaction, onClick = { page.actions.openTransaction(transaction) })
        }
    }
}

/** The search box: a pill with a magnifying glass, and a clear button once something is typed. */
@Composable
private fun SearchField(text: String, onTextChange: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val focusManager = LocalFocusManager.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(Shapes.pill)
            .background(colors.surface)
            .padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(FinTrackIcons.Search, contentDescription = null, tint = colors.faint, modifier = Modifier.size(20.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) {
                Text(text = "Search, or try cat:food  >50  on:2026-10-12", style = type.body, color = colors.faint, maxLines = 1)
            }
            BasicTextField(
                value = text,
                onValueChange = onTextChange,
                singleLine = true,
                textStyle = type.body.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (text.isNotEmpty()) {
            BarIconButton(icon = FinTrackIcons.Close, label = "Clear search", tint = colors.muted, onClick = { onTextChange("") })
        }
    }
}

/** The row of filter chips under the search box. It scrolls sideways when it doesn't fit. */
@Composable
private fun FilterChips(
    category: String?,
    onClearCategory: () -> Unit,
    typeFilter: TypeFilter,
    onNextTypeFilter: () -> Unit,
    flaggedOnly: Boolean,
    onToggleFlagged: () -> Unit,
    hideTransfers: Boolean,
    onToggleHideTransfers: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (category != null) {
            Chip(text = category, icon = FinTrackIcons.Close, isSelected = true, onClick = onClearCategory)
        }
        Chip(text = typeFilter.label, isSelected = typeFilter != TypeFilter.ALL, onClick = onNextTypeFilter)
        Chip(text = "Flagged", icon = FinTrackIcons.Review, isSelected = flaggedOnly, onClick = onToggleFlagged)
        Chip(text = "Hide transfers", isSelected = hideTransfers, onClick = onToggleHideTransfers)
    }
}
