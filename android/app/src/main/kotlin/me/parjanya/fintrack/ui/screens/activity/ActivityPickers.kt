// The extra pieces of Activity's search area: the "Search tips" cheat-sheet under the search box, and
// the bottom sheet that picks an account or a category from a list. They match the website's
// (SEARCH_TIPS / searchTipsHtml and the #filter-account / #filter-category menus in
// public/js/views/activity.js).

package me.parjanya.fintrack.ui.screens.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/**
 * The cheat-sheet under the search box: what to type, and what it finds. The same list, in the same
 * words, as the website's SEARCH_TIPS. The full rules are in core/data/SearchQuery.kt.
 */
private val SEARCH_TIPS = listOf(
    "coffee \"gas station\"" to "Words and phrases. Every one has to match",
    "12.50" to "An amount",
    "-starbucks  -cat:food" to "Leave out what matches. Works with any filter",
    ">50  <=20  =12.50  10..50" to "By amount, whether money went out or came in",
    "cat:food" to "A category or a whole group",
    "m:target  acct:card" to "A merchant, an account",
    "type:refund" to "spend, refund, in, family, income, transfer, card, tuition, invest, onetime, housing, void. type:spend doesn’t include one-time purchases, or housing while it is set apart from spending",
    "is:flagged" to "Also pending, excluded, in, out",
    "has:receipt" to "Also note, time",
    "on:2026-09-05  month:2026-09" to "A day or a month. Looks through every month",
    "from:2026-09-01  to:2026-09-30" to "A date range. A month like 2026-09 works too",
    "day:sat" to "A day of the week",
    "cat:\"dining out\"" to "Quotes keep spaces together",
)

/** "Search tips": a card that opens and closes, like the website's <details> under the search box. */
@Composable
fun SearchTipsCard() {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    var isOpen by rememberSaveable { mutableStateOf(false) }

    Card(
        onClick = { isOpen = !isOpen },
        contentPadding = PaddingValues(horizontal = Metrics.cardPadding, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Search tips",
                style = type.secondary.copy(fontWeight = FontWeight.SemiBold),
                color = colors.muted,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = FinTrackIcons.ChevronDown,
                contentDescription = if (isOpen) "Hide search tips" else "Show search tips",
                tint = colors.faint,
                // The chevron points up while the tips are open.
                modifier = Modifier.size(18.dp).rotate(if (isOpen) 180f else 0f),
            )
        }
        if (isOpen) {
            Column(modifier = Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((example, meaning) in SEARCH_TIPS) {
                    Column {
                        Text(text = example, style = type.secondary.copy(fontFamily = FontFamily.Monospace), color = colors.text)
                        Text(text = meaning, style = type.caption, color = colors.faint)
                    }
                }
            }
        }
    }
}

/** One choice in the picker: what is shown, and the value it sets ("" means every account / category). */
data class PickerChoice(val value: String, val label: String)

/**
 * A bottom-sheet list to pick one account or one category from, the phone's version of the website's
 * drop-down menus. The first row ("All accounts" / "All categories") clears the filter.
 *
 * @param title "Account" or "Category"
 * @param allLabel the first row's words, for no filter
 * @param choices every account or category, in the order the website lists them
 * @param selected the value now chosen, or "" for none
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilterPickerSheet(
    title: String,
    allLabel: String,
    choices: List<PickerChoice>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val everything = listOf(PickerChoice(value = "", label = allLabel)) + choices

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = Shapes.sheet,
        containerColor = colors.surface,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
    ) {
        Text(
            text = title,
            style = type.cardTitle,
            color = colors.text,
            modifier = Modifier.padding(horizontal = Metrics.textMargin).padding(bottom = 8.dp).semantics { heading() },
        )
        // A long list of categories scrolls inside the sheet.
        LazyColumn(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            items(everything, key = { choice -> choice.value }) { choice ->
                val isSelected = choice.value == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressable(onClick = { onPick(choice.value) })
                        .padding(horizontal = Metrics.textMargin, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = choice.label,
                        style = type.body.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal),
                        color = if (isSelected) colors.accent else colors.text,
                        modifier = Modifier.weight(1f),
                    )
                    if (isSelected) {
                        Icon(FinTrackIcons.Check, contentDescription = "Chosen", tint = colors.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
