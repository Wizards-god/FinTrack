// The Coming up widget: the next bills and the next money in that the 30-day forecast expects, by day,
// and the lowest spendable will get. Tapping it opens Spendable.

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
import androidx.glance.layout.Row
import androidx.glance.layout.padding
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import me.parjanya.fintrack.core.finance.forecastSpendable
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.DataFreshness
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import java.time.LocalDate

/** Roughly how much height one line takes, for working out how many fit. */
private val HEIGHT_PER_LINE = 25.dp

/** The label at the top, the "lowest" line at the bottom, and the card's padding. */
private val HEIGHT_FOR_LABEL_AND_PADDING = 80.dp

/** One expected bill or deposit. */
private data class ComingUpLine(
    val date: LocalDate,
    val name: String,
    val amount: String,
    val isMoneyIn: Boolean,
)

private data class ComingUpFigures(
    val lines: List<ComingUpLine>,
    /** "Lowest $3,177 on Nov 2". */
    val lowest: String,
)

class ComingUpWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val input = loadWidgetInput(context)
        val portraitHeight = portraitHeightDp(context, id)
        val figures = input.data?.let { data ->
            val forecast = forecastSpendable(data.database, input.today)
            val bills = forecast.bills.map { bill -> ComingUpLine(bill.date, bill.merchant, input.amount(formatMoney(bill.amount)), isMoneyIn = false) }
            val income = forecast.income.map { deposit -> ComingUpLine(deposit.date, deposit.label, input.amount("+" + formatMoney(deposit.amount)), isMoneyIn = true) }
            val lowestDay = if (forecast.lowest.date == forecast.today) "today" else "on ${formatShortDate(forecast.lowest.date)}"
            ComingUpFigures(
                lines = (bills + income).sortedBy { line -> line.date },
                lowest = "Lowest ${input.amount(formatBalance(forecast.lowest.value))} $lowestDay",
            )
        }

        provideContent {
            GlanceTheme {
                val palette = widgetPalette(input.colours)
                WidgetCard(palette, page = "spendable") {
                    if (figures == null) NotConnectedYet(palette) else ComingUpContent(figures, palette, portraitHeight, input.freshness)
                }
            }
        }
    }
}

@Composable
private fun ComingUpContent(figures: ComingUpFigures, palette: WidgetPalette, portraitHeight: Int?, freshness: DataFreshness?) {
    // As many lines as the widget's height has room for (its portrait height when the launcher says it).
    val height = portraitHeight?.dp ?: LocalSize.current.height
    val room = ((height - HEIGHT_FOR_LABEL_AND_PADDING) / HEIGHT_PER_LINE).toInt().coerceAtLeast(1)

    WidgetLabel("Coming up", palette, freshness = freshness)
    if (figures.lines.isEmpty()) {
        Text(text = "No bills or income expected in the next 30 days", style = noteStyle(palette.muted))
    }
    // Each line is one row with its own top padding: a Glance column shows at most 10 children.
    for (line in figures.lines.take(room)) {
        Row(modifier = GlanceModifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text = formatShortDate(line.date), modifier = GlanceModifier.width(56.dp), style = noteStyle(palette.muted), maxLines = 1)
            Text(text = line.name, modifier = GlanceModifier.defaultWeight(), style = rowStyle(palette.text), maxLines = 1)
            Text(
                text = line.amount,
                style = rowStyle(if (line.isMoneyIn) palette.positive else palette.text, emphasised = true),
                maxLines = 1,
            )
        }
    }
    Spacer(GlanceModifier.height(6.dp))
    Text(text = figures.lowest, style = noteStyle(palette.muted), maxLines = 1)
}

/** Tells Android about the widget. Registered in AndroidManifest.xml. */
class ComingUpWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ComingUpWidget()
}
