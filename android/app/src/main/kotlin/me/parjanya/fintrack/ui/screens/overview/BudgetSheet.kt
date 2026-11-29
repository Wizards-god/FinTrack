// The sheet budgets are set in: a limit for all spending and for each spending category, with what
// each one usually costs, and "Use suggestions" to start from your recent months. Saving sends a
// settings change ({ type: "set-budgets" }), the same as the website's sheet (public/js/ui/budgets.js).

package me.parjanya.fintrack.ui.screens.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import me.parjanya.fintrack.ui.components.rememberSyncedTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.finance.GROUP_ORDER
import me.parjanya.fintrack.core.finance.parseBudgetAmount
import me.parjanya.fintrack.core.finance.suggestedBudgets
import me.parjanya.fintrack.core.finance.typicalMonthlySpending
import me.parjanya.fintrack.core.format.formatWholeDollars
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate

/** The key the all-spending box is kept under (no category can be named this). */
private const val TOTAL_KEY = "\u0000total"

/** A budget's box text: "150" for 150.0, "49.99" for 49.99, blank for none. */
private fun boxText(limit: Double?): String {
    if (limit == null || limit <= 0) return ""
    return if (limit == Math.floor(limit)) limit.toLong().toString() else limit.toString()
}

/** One line of the sheet: what it's for, and what it usually costs (null when there's no history). */
private data class BudgetLine(val key: String, val label: String, val usual: Double?)

/**
 * @param onSave gets the settings change that saves the boxes
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetSheet(
    database: Database,
    budgets: Budgets,
    today: LocalDate,
    onSave: (Budgets) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val typical = remember(database, today) { typicalMonthlySpending(database, today) }
    val spendCategories = remember(database) { database.categories.values.filter { category -> category.kind == Kind.SPEND } }

    // Every spend category gets a box under its group (an unknown group goes under "Other"): saving
    // rebuilds the budgets from the boxes, so a category without one would lose its budget.
    val groupOf = { group: String -> if (group in GROUP_ORDER) group else "Other" }
    val linesByGroup: Map<String, List<BudgetLine>> = remember(spendCategories, typical) {
        GROUP_ORDER.associateWith { group ->
            spendCategories.filter { category -> groupOf(category.group) == group }
                .map { category -> BudgetLine(category.name, category.name, typical.byCategory[category.name]?.average) }
        }.filterValues { lines -> lines.isNotEmpty() }
    }
    // A budget for a name that is no longer a spend category still counts, so it gets a box too:
    // emptying it is how it's cleared.
    val spendNames = spendCategories.map { category -> category.name }.toSet()
    val leftOverLines = budgets.categories.filter { (name, limit) -> name !in spendNames && limit > 0 }
        .map { (name, _) -> BudgetLine(name, name, null) }

    // What's typed in each box, by category name (and TOTAL_KEY for all spending).
    val typed = remember {
        mutableStateMapOf<String, String>().apply {
            put(TOTAL_KEY, boxText(budgets.total))
            for ((name, limit) in budgets.categories) put(name, boxText(limit))
        }
    }
    val invalidKeys = remember { mutableStateMapOf<String, Boolean>() }
    var message by remember { mutableStateOf("") }

    fun useSuggestions() {
        val suggestions = suggestedBudgets(database, today)
        var filledIn = 0
        for ((name, limit) in suggestions.categories) {
            if (name !in spendNames) continue
            typed[name] = boxText(limit)
            invalidKeys.remove(name)
            filledIn++
        }
        suggestions.total?.let { total -> typed[TOTAL_KEY] = boxText(total) }
        message = if (filledIn > 0) "Filled in from your recent months. Change anything, then save." else "Not enough history to suggest budgets yet."
    }

    fun save() {
        invalidKeys.clear()
        val categories = LinkedHashMap<String, Double>()
        for (line in linesByGroup.values.flatten() + leftOverLines) {
            val parsed = parseBudgetAmount(typed[line.key])
            if (!parsed.isValid) invalidKeys[line.key] = true else parsed.value?.let { limit -> categories[line.key] = limit }
        }
        val total = parseBudgetAmount(typed[TOTAL_KEY])
        if (!total.isValid) invalidKeys[TOTAL_KEY] = true
        if (invalidKeys.isNotEmpty()) {
            message = "Use amounts like 150 or 49.99."
            return
        }
        onSave(Budgets(total = total.value, categories = categories))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Save sits beside the title, so the keyboard can never cover it.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Monthly budgets", style = type.cardTitle, color = colors.text, modifier = Modifier.weight(1f).semantics { heading() })
                FinTrackButton(text = "Save", icon = FinTrackIcons.Check, style = ButtonStyle.PRIMARY, onClick = ::save)
            }
            Text(text = "Set a limit for each month. Leave a box empty for no budget.", style = type.secondary, color = colors.muted)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                FinTrackButton(text = "Use suggestions", style = ButtonStyle.TONAL, onClick = ::useSuggestions)
                Text(text = "Based on your last few full months", style = type.caption, color = colors.faint, modifier = Modifier.padding(start = 12.dp))
            }
            if (message.isNotEmpty()) {
                val isProblem = invalidKeys.isNotEmpty()
                Text(text = message, style = type.secondary, color = if (isProblem) colors.negative else colors.accent, modifier = Modifier.padding(top = 6.dp))
            }

            BudgetBox(
                line = BudgetLine(TOTAL_KEY, "All spending", typical.total.takeIf { typical.months.isNotEmpty() }),
                text = typed[TOTAL_KEY].orEmpty(),
                isInvalid = invalidKeys[TOTAL_KEY] == true,
                onChange = { text -> typed[TOTAL_KEY] = text },
            )
            for ((group, lines) in linesByGroup) {
                GroupHeading(group)
                for (line in lines) {
                    BudgetBox(line, typed[line.key].orEmpty(), invalidKeys[line.key] == true) { text -> typed[line.key] = text }
                }
            }
            if (leftOverLines.isNotEmpty()) {
                GroupHeading("No longer a category")
                for (line in leftOverLines) {
                    BudgetBox(line, typed[line.key].orEmpty(), invalidKeys[line.key] == true) { text -> typed[line.key] = text }
                }
            }
        }
    }
}

@Composable
private fun GroupHeading(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.sectionHeader,
        color = FinTrackTheme.colors.accent,
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** One line: the name with "usually $142 a month" under it, and a box for the limit at the right. */
@Composable
private fun BudgetBox(line: BudgetLine, text: String, isInvalid: Boolean, onChange: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    // Follows the text when "Use suggestions" fills the boxes in from outside.
    val fieldState = rememberSyncedTextFieldState(text, onChange)

    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = line.label, style = type.body.copy(fontWeight = FontWeight.Medium), color = colors.text)
            if (line.usual != null && line.usual > 0) {
                Text(
                    text = "usually ${formatWholeDollars(line.usual)} a month",
                    style = type.caption,
                    color = colors.faint,
                    modifier = Modifier.hiddenWhenPrivate(),
                )
            }
        }
        Row(
            modifier = Modifier
                .width(116.dp)
                .clip(Shapes.inner)
                .background(colors.surfaceRaised)
                .then(if (isInvalid) Modifier.border(1.5.dp, colors.negative, Shapes.inner) else Modifier)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "$", style = type.body, color = colors.faint)
            Box(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                if (text.isEmpty()) Text(text = "None", style = type.body, color = colors.faint, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
                BasicTextField(
                    state = fieldState,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = type.body.copy(color = colors.text, textAlign = TextAlign.End, fontFeatureSettings = "tnum"),
                    cursorBrush = SolidColor(colors.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "${line.label} budget" },
                )
            }
        }
    }
}
