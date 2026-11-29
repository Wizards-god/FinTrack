// "Your comparisons": the sheet where the everyday things "What could that have been?" measures your
// spending against are edited. A name (in the plural) and a rough price per row; rows can be added and
// removed, and "Back to the built-in list" forgets your own. Saving sends a settings change
// ({ type: "set-comparisons" }), so the list travels with your settings to the website and back.
// The same sheet as the website's (openComparisonSheet in public/js/ui/comparisons.js).

package me.parjanya.fintrack.ui.screens.insights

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
import me.parjanya.fintrack.ui.components.cutToLength
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Comparison
import me.parjanya.fintrack.core.finance.comparisonListFromRows
import me.parjanya.fintrack.core.finance.parseComparisonRow
import me.parjanya.fintrack.ui.components.BarIconButton
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes

/** The most you can type as a name. The same as the website's. */
private const val LONGEST_NAME = 40

/** One row while it's being edited: what's typed in each box, and whether each was found wrong. */
private class EditedRow(name: String, price: String) {
    var name by mutableStateOf(name)
    var price by mutableStateOf(price)
    var nameIsWrong by mutableStateOf(false)
    var priceIsWrong by mutableStateOf(false)
}

/** A price as it's shown in its box: "15" for 15.0, "49.99" for 49.99. */
private fun priceText(price: Double): String = if (price == Math.floor(price)) price.toLong().toString() else price.toString()

/**
 * @param comparisons the list in use now (yours, or the built-in one)
 * @param onSave gets the list to keep, or null for "back to the built-in list"
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComparisonsSheet(comparisons: List<Comparison>, onSave: (List<Comparison>?) -> Unit, onDismiss: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val rows = remember { mutableStateListOf<EditedRow>().apply { comparisons.forEach { item -> add(EditedRow(item.name, priceText(item.price))) } } }
    var problem by remember { mutableStateOf("") }

    // "Save": checks every row, then saves. Blank rows are skipped; an empty list means the built-in one.
    fun save() {
        val validRows = rows.mapNotNull { row ->
            val parsed = parseComparisonRow(row.name, row.price)
            row.nameIsWrong = !parsed.isBlank && !parsed.nameIsValid
            row.priceIsWrong = !parsed.isBlank && parsed.nameIsValid && !parsed.priceIsValid
            parsed.takeIf { !parsed.isBlank && parsed.nameIsValid && parsed.priceIsValid }
        }
        if (rows.any { row -> row.nameIsWrong || row.priceIsWrong }) {
            problem = "Give each one a name and a price like 15 or 49.99."
            return
        }
        onSave(comparisonListFromRows(validRows))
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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Save sits beside the title, so the keyboard can never cover it.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Your comparisons", style = type.cardTitle, color = colors.text, modifier = Modifier.weight(1f).semantics { heading() })
                FinTrackButton(text = "Save", icon = FinTrackIcons.Check, style = ButtonStyle.PRIMARY, onClick = ::save)
            }
            Text(
                text = "Things to measure your spending against. Use the plural, like flights home. Rough prices are fine.",
                style = type.secondary,
                color = colors.muted,
            )
            if (problem.isNotEmpty()) Text(text = problem, style = type.secondary, color = colors.negative)

            for (row in rows) {
                ComparisonRowBoxes(row = row, onRemove = { rows.remove(row) })
            }

            Row(modifier = Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinTrackButton(text = "Add one", style = ButtonStyle.TONAL, onClick = { rows.add(EditedRow("", "")) })
                FinTrackButton(text = "Back to the built-in list", style = ButtonStyle.TEXT, onClick = { onSave(null) })
            }
        }
    }
}

/** One row: the name box, the price box with its "$", and a cross that removes the row. */
@Composable
private fun ComparisonRowBoxes(row: EditedRow, onRemove: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EditBox(
            text = row.name,
            onChange = { typed ->
                row.name = typed
                row.nameIsWrong = false
            },
            placeholder = "flights home",
            label = "Name, in the plural",
            isWrong = row.nameIsWrong,
            textStyle = type.body,
            maxLength = LONGEST_NAME,
            modifier = Modifier.weight(1f),
        )
        EditBox(
            text = row.price,
            onChange = { typed ->
                row.price = typed
                row.priceIsWrong = false
            },
            placeholder = "Price",
            label = "Price",
            isWrong = row.priceIsWrong,
            textStyle = type.body.copy(textAlign = TextAlign.End, fontFeatureSettings = "tnum"),
            keyboardType = KeyboardType.Decimal,
            prefix = "$",
            modifier = Modifier.width(104.dp),
        )
        BarIconButton(icon = FinTrackIcons.Close, label = "Remove this comparison", tint = colors.faint, onClick = onRemove)
    }
}

/** A soft rounded box to type in, outlined in red while what's in it can't be used. */
@Composable
private fun EditBox(
    text: String,
    onChange: (String) -> Unit,
    placeholder: String,
    label: String,
    isWrong: Boolean,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    prefix: String? = null,
    maxLength: Int = Int.MAX_VALUE,
) {
    val colors = FinTrackTheme.colors
    // Follows the row's text, which changes from outside when a row above is removed and the boxes shift up.
    val fieldState = rememberSyncedTextFieldState(text, onChange)
    Row(
        modifier = modifier
            .clip(Shapes.inner)
            .background(colors.surfaceRaised)
            .then(if (isWrong) Modifier.border(1.5.dp, colors.negative, Shapes.inner) else Modifier)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix != null) Text(text = prefix, style = FinTrackTheme.type.body, color = colors.faint, modifier = Modifier.padding(end = 4.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (text.isEmpty()) {
                Text(text = placeholder, style = textStyle, color = colors.faint, modifier = Modifier.fillMaxWidth())
            }
            BasicTextField(
                state = fieldState,
                inputTransformation = cutToLength(maxLength),
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = textStyle.copy(color = colors.text),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
    }
}
