// The "Spending report" card on Insights: a sentence about the PDF (and the CSV beside it) and the
// button that opens the export sheet. The same card as the website's reportCard() in public/js/views/insights.js.

package me.parjanya.fintrack.export

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/**
 * The card that offers the PDF report.
 *
 * @param onExport opens the [ExportSheet]
 */
@Composable
fun ReportCard(page: PageContext, onExport: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Spending report", subtitle = "A PDF to keep or share") {
        Text(
            text = "A summary of any month or range of dates: totals, categories and places, with the full list of transactions if you want it. The same sheet makes a CSV of every transaction, for a spreadsheet.",
            style = type.secondary,
            color = colors.muted,
        )
        Spacer(Modifier.height(14.dp))
        FinTrackButton(
            text = "Make a PDF report",
            style = ButtonStyle.TONAL,
            icon = FinTrackIcons.Download,
            // With nothing in the database there is nothing to report on (the website lets you make an empty one).
            enabled = page.database.transactions.isNotEmpty(),
            onClick = onExport,
        )
    }
}
