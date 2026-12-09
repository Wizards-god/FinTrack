// Activity: every transaction, newest first, grouped by day, with search, filters and saved searches
// (SavedSearches.kt). The same page as the website's (public/js/views/activity.js).
//
// Opened from Overview's "12 new since you last looked", it shows only those (from every month), with a
// "New since you last looked" chip that goes back to everything. The website has no such list.

package me.parjanya.fintrack.ui.screens.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import me.parjanya.fintrack.ui.components.rememberSyncedTextFieldState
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
import me.parjanya.fintrack.core.data.SearchField
import me.parjanya.fintrack.core.data.matchesSearch
import me.parjanya.fintrack.core.data.parseSearch
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.deleteSearchChange
import me.parjanya.fintrack.core.data.saveSearchChange
import me.parjanya.fintrack.core.finance.EXCLUDED_KINDS
import me.parjanya.fintrack.core.finance.Period
import me.parjanya.fintrack.core.finance.isInPeriod
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatDayHeading
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.BarIconButton
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.LocalNewTransactionIds
import me.parjanya.fintrack.ui.components.PeriodPicker
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.TransactionRow
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate

/**
 * The "type" filter's choices, and which transaction kinds each one keeps. [key] is the short name the
 * website uses in a saved search ("type=spend").
 */
private enum class TypeFilter(val key: String, val label: String, val kinds: Set<Kind>?) {
    ALL("", "All types", null),
    SPENDING("spend", "Spending", setOf(Kind.SPEND, Kind.REFUND)),
    MONEY_IN("in", "Money in", setOf(Kind.FAMILY, Kind.INCOME)),
    MOVES("moves", "Transfers & card payments", setOf(Kind.TRANSFER, Kind.CARD_PAYMENT)),
    TUITION("tuition", "Tuition", setOf(Kind.TUITION)),
    INVESTED("invest", "Invested", setOf(Kind.INVEST)),
    CANCELLED("void", "Cancelled", setOf(Kind.VOID)),
    ONE_TIME("onetime", "One-time", setOf(Kind.ONE_OFF)),

    /** Finds nothing while housing counts as regular spending (its rows are plain spending then). */
    HOUSING("housing", "Housing", setOf(Kind.HOUSING));

    companion object {
        /** The filter a saved search names; one this version doesn't know shows everything. */
        fun forKey(key: String): TypeFilter = entries.firstOrNull { filter -> filter.key == key } ?: ALL
    }
}

/** Which list is open: the account one or the category one (kept as text so it survives rotation). */
private const val PICK_ACCOUNT = "account"
private const val PICK_CATEGORY = "category"

/** Words a question starts with. "how much did I spend on coffee" is a question for Ask, not a search. */
private val QUESTION_OPENERS = Regex("^(?:how|what|when|where|why|which|did|am|compare)\\b", RegexOption.IGNORE_CASE)

/** True when the search box holds something that reads like a question ("how much on uber", "uber?"). */
private fun readsLikeAQuestion(text: String): Boolean {
    val trimmed = text.trim()
    return QUESTION_OPENERS.containsMatchIn(trimmed) || trimmed.endsWith("?")
}

/** True when a transaction is in a category, either as a whole or as one part of a split. */
private fun hasCategory(transaction: Transaction, category: String): Boolean {
    return transaction.category == category || transaction.parts.any { part -> part.category == category }
}


/**
 * @param startCategory when Activity is opened from a category's bar on Overview, the category to show
 * @param startQuery when Activity is opened from a link (an Ask answer, a merchant's page…), its filters
 *   as the website writes them ("cat=Shopping&q=month%3A2026-10"); it wins over [startCategory]
 * @param startOnlyNew opened from "12 new since you last looked": only the new transactions, from every month
 */
@Composable
fun ActivityScreen(page: PageContext, startCategory: String?, startQuery: String? = null, startOnlyNew: Boolean = false) {
    val database = page.database
    val period = page.periodSelection.period

    // Only the transactions that are new since you last looked, before any other filter. Not part of the
    // website's query text (the website has no such list), so it is never in a saved search.
    var onlyNew by rememberSaveable { mutableStateOf(startOnlyNew) }
    val newIds = LocalNewTransactionIds.current

    // Every filter, kept as the website's query text so it survives rotation and matches saved searches.
    var filtersQuery by rememberSaveable {
        val startFilters = startQuery?.let(::filtersFromQuery) ?: ActivityFilters(category = startCategory.orEmpty())
        mutableStateOf(filtersAsQuery(startFilters))
    }
    val filters = remember(filtersQuery) { filtersFromQuery(filtersQuery) }
    val setFilters = { changed: ActivityFilters -> filtersQuery = filtersAsQuery(changed) }
    // The search box keeps exactly what was typed (the query text tidies spaces away).
    var search by rememberSaveable { mutableStateOf(filters.search) }
    val category = filters.category.ifEmpty { null }
    val typeFilter = TypeFilter.forKey(filters.type)
    val flaggedOnly = filters.flaggedOnly
    val hideTransfers = filters.hideTransfers
    val accountId = filters.accountId
    var isSavingSearch by rememberSaveable { mutableStateOf(false) }

    // The search box speaks the website's search language: words, "phrases", cat:food, >50, on:2026-09-05…
    val parsedSearch = remember(search) { parseSearch(search) }

    val shown = remember(database, period, parsedSearch, category, typeFilter, flaggedOnly, hideTransfers, accountId, onlyNew, newIds) {
        database.transactions.filter { transaction ->
            (!onlyNew || transaction.id in newIds) &&
                // A search with a date in it (on:, from:, to:, month:) looks through every month, and so do
                // the new ones (yesterday's can be last month's on the 1st).
                (onlyNew || parsedSearch.usesDates || isInPeriod(transaction, period)) &&
                (accountId.isEmpty() || transaction.accountId == accountId) &&
                (category == null || hasCategory(transaction, category)) &&
                (typeFilter.kinds == null || transaction.parts.any { part -> part.kind in typeFilter.kinds }) &&
                (!flaggedOnly || transaction.flag != null) &&
                (!hideTransfers || !transaction.isExcluded) &&
                matchesSearch(transaction, parsedSearch, database)
        }
    }

    // Grouped by day, newest day first (the list already is newest first).
    val days = remember(shown) { shown.groupBy { transaction -> transaction.date }.entries.toList() }
    val totals = remember(database, shown) { summarizeTransactions(database, shown) }

    // Every account, and every category that isn't a move of money, in the order the website lists them.
    val accountChoices = remember(database) { database.accounts.values.map { account -> PickerChoice(account.id, account.name) } }
    val categoryChoices = remember(database) {
        database.categories.values.filter { category -> category.kind !in EXCLUDED_KINDS }.map { category -> PickerChoice(category.name, category.name) }
    }
    var openPicker by rememberSaveable { mutableStateOf<String?>(null) }

    FinTrackScreen(
        title = "Activity",
        subtitle = when (period) {
            is Period.Month -> formatMonthAndYear(period.month)
            is Period.AllTime -> "All time"
        },
        actions = { StandardBarActions(page) },
    ) {
        item(key = "period") {
            PeriodPicker(page.periodSelection, database, page.realToday, page.actions.selectPeriod)
        }
        item(key = "search") {
            Column {
                SearchField(
                    text = search,
                    onTextChange = { typed ->
                        search = typed
                        setFilters(filters.copy(search = typed))
                    },
                )
                // A question belongs on Ask, which can answer it.
                if (readsLikeAQuestion(search)) {
                    Text(
                        text = "Ask this instead →",
                        style = FinTrackTheme.type.secondary.copy(fontWeight = FontWeight.SemiBold),
                        color = FinTrackTheme.colors.accent,
                        modifier = Modifier
                            .padding(horizontal = 18.dp)
                            .padding(top = 8.dp)
                            .pressable { page.actions.open(Route.Ask(search.trim())) },
                    )
                }
                // Anything the search couldn't read is named here and skipped; the rest still works.
                for (problem in parsedSearch.problems) {
                    Text(
                        text = problem,
                        style = FinTrackTheme.type.secondary,
                        color = FinTrackTheme.colors.warning,
                        modifier = Modifier.padding(horizontal = 18.dp).padding(top = 6.dp),
                    )
                }
            }
        }
        item(key = "search-tips") { SearchTipsCard() }
        item(key = "filters") {
            FilterChips(
                onlyNew = onlyNew,
                onClearOnlyNew = { onlyNew = false },
                accountName = if (accountId.isNotEmpty()) database.accountName(accountId) else null,
                onPickAccount = { openPicker = PICK_ACCOUNT },
                category = category,
                onPickCategory = { openPicker = PICK_CATEGORY },
                typeFilter = typeFilter,
                onNextTypeFilter = {
                    val all = TypeFilter.entries
                    setFilters(filters.copy(type = all[(typeFilter.ordinal + 1) % all.size].key))
                },
                flaggedOnly = flaggedOnly,
                onToggleFlagged = { setFilters(filters.copy(flaggedOnly = !flaggedOnly)) },
                hideTransfers = hideTransfers,
                onToggleHideTransfers = { setFilters(filters.copy(hideTransfers = !hideTransfers)) },
            )
        }
        // "12 transactions · $340.10 spent · $0.00 in", the website's summary line.
        item(key = "summary") {
            // When the list reaches outside the month shown at the top, say why (as the website does).
            val dateTerm = parsedSearch.terms.firstOrNull { term -> term.field == SearchField.DATE }
            val reachSuffix = when {
                dateTerm != null && period is Period.Month -> " · Searching all months because of ${dateTerm.operator}:"
                onlyNew && period is Period.Month -> " · New ones from every month"
                else -> ""
            }
            val summaryParts = mutableListOf(
                SentencePart("${countOf(shown.size, "transaction")} · "),
                SentencePart(formatMoney(totals.spent), isAmount = true),
                SentencePart(" spent · "),
                SentencePart(formatMoney(totals.moneyIn), isAmount = true),
                SentencePart(" in"),
            )
            // One-time purchases and housing are not in "spent", so when the list has any they are named after it.
            if (totals.oneTime > 0.004) {
                summaryParts.add(SentencePart(" · "))
                summaryParts.add(SentencePart(formatMoney(totals.oneTime), isAmount = true))
                summaryParts.add(SentencePart(" one-time"))
            }
            if (totals.housing > 0.004) {
                summaryParts.add(SentencePart(" · "))
                summaryParts.add(SentencePart(formatMoney(totals.housing), isAmount = true))
                summaryParts.add(SentencePart(" housing"))
            }
            summaryParts.add(SentencePart(reachSuffix))
            SentenceWithAmounts(
                parts = summaryParts,
                style = FinTrackTheme.type.secondary.copy(fontFeatureSettings = "tnum"),
                color = FinTrackTheme.colors.faint,
                modifier = Modifier.padding(horizontal = 18.dp),
            )
        }
        val savedSearches = page.settings.savedSearches
        if (savedSearches.isNotEmpty() || filters.isAnyOn) {
            item(key = "saved-searches") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SavedSearchChips(
                        savedSearches = savedSearches,
                        queryOnScreen = filtersQuery,
                        onOpen = { saved ->
                            val opened = filtersFromQuery(saved.query)
                            search = opened.search
                            setFilters(opened)
                        },
                        onDelete = { saved -> page.actions.changeSettings(deleteSearchChange(saved.name)) },
                        onSave = if (filters.isAnyOn) ({ isSavingSearch = true }) else null,
                    )
                }
            }
        }

        if (days.isEmpty()) {
            item(key = "empty") {
                if (onlyNew && newIds.isEmpty()) {
                    Card { EmptyState(title = "Nothing new", message = "Nothing has arrived since you last looked.") }
                } else {
                    // type:housing finds nothing while housing counts as regular spending (its rows are plain spending then), so say where to look.
                    val asksForHousingType = typeFilter == TypeFilter.HOUSING ||
                        parsedSearch.terms.any { term -> term.field == SearchField.TYPE && !term.negated && Kind.HOUSING in term.kinds }
                    val hint = if (database.housingIsRegular && asksForHousingType) {
                        "Housing counts as regular spending now, so try cat:Housing."
                    } else {
                        "Try another month, or clear a filter."
                    }
                    Card { EmptyState(title = "Nothing matches", message = hint) }
                }
            }
        }

        for ((day, transactions) in days) {
            item(key = "day-$day", contentType = "day") { DayCard(page, database, day, transactions) }
        }
    }

    // The account and category lists, one sheet at a time.
    if (openPicker == PICK_ACCOUNT) {
        FilterPickerSheet(
            title = "Account",
            allLabel = "All accounts",
            choices = accountChoices,
            selected = accountId,
            onPick = { picked -> setFilters(filters.copy(accountId = picked)); openPicker = null },
            onDismiss = { openPicker = null },
        )
    }
    if (openPicker == PICK_CATEGORY) {
        FilterPickerSheet(
            title = "Category",
            allLabel = "All categories",
            choices = categoryChoices,
            selected = filters.category,
            onPick = { picked -> setFilters(filters.copy(category = picked)); openPicker = null },
            onDismiss = { openPicker = null },
        )
    }

    if (isSavingSearch) {
        val typeLabel = if (typeFilter == TypeFilter.ALL) "" else typeFilter.label
        SaveSearchSheet(
            suggestedName = remember(filtersQuery) { suggestedSearchName(database, filters, typeLabel) },
            onSave = { name ->
                // Saving the same filters again, or reusing a name, replaces the old one (core/data/SettingsChanges.kt).
                page.actions.changeSettings(saveSearchChange(name, filtersQuery))
                isSavingSearch = false
            },
            onDismiss = { isSavingSearch = false },
        )
    }
}

/** One day's transactions in a card, under the day's name and what was spent that day. */
@Composable
private fun DayCard(page: PageContext, database: Database, day: LocalDate, transactions: List<Transaction>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val spentThatDay = transactions.sumOf { transaction -> transaction.parts.filter { it.kind.isSpending }.sumOf { -it.amount } }

    Card(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 8.dp)) {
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
    // Follows the text when it changes from outside (the clear button, a saved search being chosen).
    val fieldState = rememberSyncedTextFieldState(text, onTextChange)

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
                state = fieldState,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = type.body.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { focusManager.clearFocus() },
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
    onlyNew: Boolean,
    onClearOnlyNew: () -> Unit,
    accountName: String?,
    onPickAccount: () -> Unit,
    category: String?,
    onPickCategory: () -> Unit,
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
        // Opened from "12 new since you last looked": this chip says so, and tapping it shows everything again.
        if (onlyNew) {
            Chip(text = "New since you last looked", icon = FinTrackIcons.Close, isSelected = true, onClick = onClearOnlyNew)
        }
        // Account and category: a chip that opens the list to pick from (the website's two menus),
        // showing the choice when one is made. The list's first row clears it.
        Chip(
            text = accountName ?: "All accounts",
            icon = FinTrackIcons.ChevronDown,
            isSelected = accountName != null,
            onClick = onPickAccount,
        )
        Chip(
            text = category ?: "All categories",
            icon = FinTrackIcons.ChevronDown,
            isSelected = category != null,
            onClick = onPickCategory,
        )
        Chip(text = typeFilter.label, isSelected = typeFilter != TypeFilter.ALL, onClick = onNextTypeFilter)
        Chip(text = "Flagged", icon = FinTrackIcons.Review, isSelected = flaggedOnly, onClick = onToggleFlagged)
        Chip(text = "Hide transfers", isSelected = hideTransfers, onClick = onToggleHideTransfers)
    }
}
