// The Spendable widget: what you can spend right now, and what you've spent this month.
// Tapping it opens Spendable. Its colours and the data it reads are in WidgetStyle.kt.

package me.parjanya.fintrack.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.format.DataFreshness
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import java.time.YearMonth

/** Shorter than this, the widget puts this month's spending beside the big number instead of under it. */
private val TALL_ENOUGH_FOR_THREE_LINES = 100.dp

/** The figures the widget shows, worked out before drawing. */
private data class SpendableFigures(
    val spendable: String,
    val isNegative: Boolean,
    val spentLabel: String,
    val spent: String,
)

class SpendableWidget : GlanceAppWidget() {
    /** Redraw for each size the widget is stretched to, so it can choose its layout. */
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val input = loadWidgetInput(context)
        val figures = input.data?.let { data ->
            val month = YearMonth.from(input.today)
            val spendable = spendableMoney(data.database).spendable
            val spent = summarizeTransactions(data.database, data.database.transactions.filter { it.month == month }).spent
            SpendableFigures(
                spendable = input.amount(formatBalance(spendable)),
                isNegative = spendable < 0,
                spentLabel = "Spent in ${formatMonthName(month)}",
                spent = input.amount(formatMoney(spent)),
            )
        }

        provideContent {
            GlanceTheme {
                val palette = widgetPalette(input.colours)
                WidgetCard(palette, page = "spendable") {
                    if (figures == null) {
                        NotConnectedYet(palette)
                    } else {
                        SpendableContent(figures, palette, input.freshness)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpendableContent(figures: SpendableFigures, palette: WidgetPalette, freshness: DataFreshness?) {
    val isTall = LocalSize.current.height >= TALL_ENOUGH_FOR_THREE_LINES
    val bigNumberStyle = bigFigureStyle(if (figures.isNegative) palette.negative else palette.text, compact = !isTall)

    if (isTall) {
        // Three lines, one under the other.
        WidgetLabel("Spendable", palette, freshness = freshness)
        Text(text = figures.spendable, style = bigNumberStyle, maxLines = 1)
        Spacer(GlanceModifier.height(4.dp))
        Text(text = "${figures.spentLabel} · ${figures.spent}", style = noteStyle(palette.muted), maxLines = 1)
    } else {
        // One cell tall: Spendable at the left, this month's spending at the right.
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                // "as of" follows the label here: at the far right it ran into "Spent in November".
                WidgetLabel("Spendable", palette, compact = true, freshness = freshness, freshnessBesideLabel = true)
                Text(text = figures.spendable, style = bigNumberStyle, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(text = figures.spentLabel, style = noteStyle(palette.muted), maxLines = 1)
                Text(text = figures.spent, style = rowStyle(palette.text, emphasised = true), maxLines = 1)
            }
        }
    }
}

/** Tells Android about the widget. Registered in AndroidManifest.xml. */
class SpendableWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SpendableWidget()
}
