// Saved searches on Activity: any mix of filters kept as a chip to come back to. They are part of your
// settings (app-settings.json), so a search saved on the website shows here and the other way round.
// The filters travel as the website's address-bar text ("q=coffee&cat=Dining+Out&flag=1"), exactly as
// public/js/views/activity.js writes it, so both apps recognise the same saved search.

package me.parjanya.fintrack.ui.screens.activity

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import me.parjanya.fintrack.ui.components.rememberFullHeightSheetState
import me.parjanya.fintrack.ui.components.cutToLength
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.SavedSearch
import me.parjanya.fintrack.core.data.describeSearch
import me.parjanya.fintrack.core.data.parseSearch
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.net.URLDecoder
import java.net.URLEncoder

/** A suggested name is cut short here, so its chip stays small. The same as the website's. */
private const val LONGEST_SUGGESTED_NAME = 40

/** The most you can type as a saved search's name. */
private const val LONGEST_NAME = 60

/** Every filter on Activity. Blank / false means that filter is off. */
data class ActivityFilters(
    val search: String = "",
    val accountId: String = "",
    val category: String = "",
    /** The type filter's short name: "spend", "in", "moves", "tuition", "invest", "void", or "" for all. */
    val type: String = "",
    val flaggedOnly: Boolean = false,
    val hideTransfers: Boolean = false,
) {
    /** True when at least one filter is on (only then is there something to save). */
    val isAnyOn: Boolean
        get() = search.isNotBlank() || accountId.isNotEmpty() || category.isNotEmpty() || type.isNotEmpty() || flaggedOnly || hideTransfers
}

/**
 * The filters as the website's address-bar text, in its order (q, acct, cat, type, flag, hide), with
 * the search box tidied so extra spaces don't count. Like the website's tidyQuery, the same filters
 * always give the same text, which is how a saved search is recognised as the one on screen.
 */
fun filtersAsQuery(filters: ActivityFilters): String {
    val tidySearch = filters.search.trim().replace(Regex("\\s+"), " ")
    val pairs = listOf(
        "q" to tidySearch,
        "acct" to filters.accountId,
        "cat" to filters.category,
        "type" to filters.type,
        "flag" to if (filters.flaggedOnly) "1" else "",
        "hide" to if (filters.hideTransfers) "1" else "",
    )
    // URLEncoder writes the same form encoding as the browser's URLSearchParams (spaces as "+").
    return pairs.filter { (_, value) -> value.isNotEmpty() }
        .joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
}

/** Reads a saved search's query text back into filters. Names it doesn't know are ignored. */
fun filtersFromQuery(query: String): ActivityFilters {
    val values = HashMap<String, String>()
    for (pair in query.split("&")) {
        if (pair.isEmpty()) continue
        val name = URLDecoder.decode(pair.substringBefore("="), "UTF-8")
        val value = URLDecoder.decode(pair.substringAfter("=", ""), "UTF-8")
        values.putIfAbsent(name, value) // the first one wins, as URLSearchParams.get does
    }
    return ActivityFilters(
        search = values["q"].orEmpty(),
        accountId = values["acct"].orEmpty(),
        category = values["cat"].orEmpty(),
        type = values["type"].orEmpty(),
        flaggedOnly = values["flag"] == "1",
        hideTransfers = values["hide"] == "1",
    )
}

/**
 * A name to start from: what the filters do, in a few words ("coffee · Dining Out · Flagged").
 *
 * @param typeLabel the type filter's label ("Spending"), or "" when it's off
 */
fun suggestedSearchName(database: Database, filters: ActivityFilters, typeLabel: String): String {
    val parsedSearch = parseSearch(filters.search)
    val pieces = mutableListOf<String>()
    if (parsedSearch.terms.isNotEmpty()) pieces.add(describeSearch(parsedSearch))
    if (filters.accountId.isNotEmpty()) pieces.add(database.accountName(filters.accountId))
    if (filters.category.isNotEmpty()) pieces.add(filters.category)
    if (typeLabel.isNotEmpty()) pieces.add(typeLabel)
    if (filters.flaggedOnly) pieces.add("Flagged")
    if (filters.hideTransfers) pieces.add("No transfers")

    val name = pieces.joinToString(" · ").ifEmpty { "My search" }
    if (name.length <= LONGEST_SUGGESTED_NAME) return name
    return name.take(LONGEST_SUGGESTED_NAME - 1).trimEnd() + "…"
}

/**
 * The row of saved-search chips, then "Save search" while some filter is on. Tapping a chip's name
 * opens its filters; its small cross deletes it.
 */
@Composable
fun SavedSearchChips(
    savedSearches: List<SavedSearch>,
    queryOnScreen: String,
    onOpen: (SavedSearch) -> Unit,
    onDelete: (SavedSearch) -> Unit,
    onSave: (() -> Unit)?,
) {
    if (savedSearches.isEmpty() && onSave == null) return
    for (saved in savedSearches) {
        SavedChip(
            name = saved.name,
            isOnScreen = filtersAsQuery(filtersFromQuery(saved.query)) == queryOnScreen,
            onOpen = { onOpen(saved) },
            onDelete = { onDelete(saved) },
        )
    }
    if (onSave != null) {
        SaveChip(onClick = onSave)
    }
}

/** One saved search: its name, and a cross that deletes it. Outlined in the accent while it's on screen. */
@Composable
private fun SavedChip(name: String, isOnScreen: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val colors = FinTrackTheme.colors
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(Shapes.pill)
            .background(if (isOnScreen) colors.accentTint else colors.surface)
            .border(1.dp, if (isOnScreen) colors.accent else colors.border, Shapes.pill),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = FinTrackTheme.type.secondary.copy(fontWeight = FontWeight.Medium),
            color = if (isOnScreen) colors.text else colors.muted,
            maxLines = 1,
            modifier = Modifier
                .pressable(onClickLabel = "Open saved search", onClick = onOpen)
                .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        )
        Box(
            modifier = Modifier
                .clip(Shapes.pill)
                .pressable(onClickLabel = "Delete saved search $name", onClick = onDelete)
                .padding(start = 2.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Icon(FinTrackIcons.Close, contentDescription = "Delete saved search $name", tint = colors.faint, modifier = Modifier.size(14.dp))
        }
    }
}

/** "Save search", in the accent color so it reads as an action, shown while some filter is on. */
@Composable
private fun SaveChip(onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(Shapes.pill)
            .background(colors.surfaceRaised)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(FinTrackIcons.Check, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
        Text(text = "Save search", style = FinTrackTheme.type.secondary.copy(fontWeight = FontWeight.Medium), color = colors.accent, maxLines = 1)
    }
}

/** The sheet a search is named in, with a name already filled in and selected. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSearchSheet(suggestedName: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    // Opens with the whole suggested name selected, so typing replaces it. Not saved across rotation, as before.
    val name = remember { TextFieldState(suggestedName, initialSelection = TextRange(0, suggestedName.length)) }
    val focus = remember { FocusRequester() }
    val save = { onSave(name.text.toString().trim().ifEmpty { suggestedName }) }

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
                .padding(horizontal = Metrics.textMargin)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Save this search", style = type.cardTitle, color = colors.text, modifier = Modifier.weight(1f).semantics { heading() })
                FinTrackButton(text = "Save", icon = FinTrackIcons.Check, style = ButtonStyle.PRIMARY, onClick = save)
            }
            Text(text = "It shows as a chip on Activity, here and on the website.", style = type.secondary, color = colors.muted)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Shapes.inner)
                    .background(colors.surfaceRaised)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                BasicTextField(
                    state = name,
                    // Cut to the longest name allowed, as the website's box does (a long paste isn't lost).
                    inputTransformation = cutToLength(LONGEST_NAME),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = type.body.copy(color = colors.text),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    onKeyboardAction = { save() },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
        }
    }

    // Open with the keyboard up and the name selected, so typing replaces it.
    LaunchedEffect(Unit) {
        try {
            focus.requestFocus()
        } catch (_: IllegalStateException) {
            // The field isn't on screen yet or any more; there is nothing to focus.
        }
    }
}
