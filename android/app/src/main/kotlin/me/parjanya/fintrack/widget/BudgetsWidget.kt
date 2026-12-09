// The Budgets widget: this month's budgets as bars, the ones most at risk first, each with what's
// left or how far over it is. The taller you make it, the more budgets fit. Tapping it opens Overview.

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
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.padding
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import me.parjanya.fintrack.core.finance.BudgetStatus
import me.parjanya.fintrack.core.finance.budgetProgress
import me.parjanya.fintrack.core.finance.setApartWidgetLines
import me.parjanya.fintrack.core.format.DataFreshness
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import java.time.YearMonth

/** Roughly how much height one budget's two lines and bar take, for working out how many fit. */
private val HEIGHT_PER_BUDGET = 30.dp

/** The label at the top and the card's padding. */
private val HEIGHT_FOR_LABEL_AND_PADDING = 58.dp

/** How much height the "+ $389.00 one-time, not counted" line under the total budget needs. */
private val HEIGHT_FOR_ONE_TIME_NOTE = 18.dp

/** One budget as the widget shows it. */
private data class BudgetLine(
    val name: String,
    val share: Float,
    val note: String,
    val status: BudgetStatus,
)

class BudgetsWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val input = loadWidgetInput(context)
        val portraitHeight = portraitHeightDp(context, id)
        val month = YearMonth.from(input.today)
        val progress = input.data?.let { data -> budgetProgress(data.database, data.settings.budgets, month, input.today) }
        val lines: List<BudgetLine>? = progress?.let {
            (listOfNotNull(progress.total) + progress.categories).map { row ->
                val note = if (row.left < 0) "${formatMoney(-row.left)} over" else "${formatMoney(row.left)} left"
                BudgetLine(row.name, row.share.toFloat().coerceIn(0f, 1f), input.amount(note), row.status)
            }
        }
        // One-time purchases are kept out of the budgets, so the line under the total says how much there was this
        // month: the same number as the Budgets card's note.
        // Housing set apart is kept out of "All spending" too, so it is named beside it when there is room.
        val hasTotal = progress?.total != null
        val oneTimeNote = if (hasTotal && progress!!.oneTime > 0.004) "+ ${input.amount(formatMoney(progress.oneTime))} one-time" else null
        val housingNote = if (hasTotal && progress!!.housing > 0.004) "+ ${input.amount(formatMoney(progress.housing))} housing" else null

        provideContent {
            GlanceTheme {
                val palette = widgetPalette(input.colours)
                WidgetCard(palette, page = "overview") {
                    when {
                        lines == null -> NotConnectedYet(palette)
                        lines.isEmpty() -> {
                            WidgetLabel("Budgets", palette, freshness = input.freshness)
                            Text(text = "Set budgets on the FinTrack website", style = noteStyle(palette.muted))
                        }
                        else -> BudgetsContent(lines, "Budgets · ${formatMonthName(month)}", oneTimeNote, housingNote, palette, portraitHeight, input.freshness)
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetsContent(
    lines: List<BudgetLine>,
    label: String,
    oneTimeNote: String?,
    housingNote: String?,
    palette: WidgetPalette,
    portraitHeight: Int?,
    freshness: DataFreshness?,
) {
    // As many budgets as the widget's height has room for (its portrait height when the launcher says it); at least one.
    val height = portraitHeight?.dp ?: LocalSize.current.height
    val room = ((height - HEIGHT_FOR_LABEL_AND_PADDING) / HEIGHT_PER_BUDGET).toInt().coerceAtLeast(1)

    WidgetLabel(label, palette, freshness = freshness)
    // Each budget is one container: a Glance column shows at most 10 children, so four loose pieces
    // per budget would quietly cut the list off after the second.
    val shown = lines.take(room)
    // The note goes right under the total budget (always the first line), and only if the height left over after the budgets has room for it.
    val spareHeight = height - HEIGHT_FOR_LABEL_AND_PADDING - HEIGHT_PER_BUDGET * shown.size
    val noteRoom = (spareHeight / HEIGHT_FOR_ONE_TIME_NOTE).toInt()
    val notes = setApartWidgetLines(oneTimeNote, housingNote, LocalSize.current.width.value.toInt(), noteRoom, suffix = ", not counted")
    for ((index, line) in shown.withIndex()) {
        BudgetLineView(line, palette, notes = if (index == 0) notes else emptyList())
    }
}

/**
 * One budget: its name and what's left on one line, its bar under it. [notes] (one-time, housing) go under the bar,
 * inside the same container, so they don't count as more of the column's 10 children.
 */
@Composable
private fun BudgetLineView(line: BudgetLine, palette: WidgetPalette, notes: List<String> = emptyList()) {
    Column(modifier = GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
        val color = when (line.status) {
            BudgetStatus.OVER -> palette.negative
            BudgetStatus.HEADING_OVER, BudgetStatus.CLOSE -> palette.warning
            BudgetStatus.FINE -> palette.accent
        }
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = line.name, modifier = GlanceModifier.defaultWeight(), style = rowStyle(palette.text), maxLines = 1)
            Text(text = line.note, style = rowStyle(if (line.status == BudgetStatus.OVER) palette.negative else palette.text, emphasised = true), maxLines = 1)
        }
        Spacer(GlanceModifier.height(3.dp))
        LinearProgressIndicator(
            progress = line.share,
            modifier = GlanceModifier.fillMaxWidth().height(5.dp),
            color = color,
            backgroundColor = palette.track,
        )
        for (note in notes) Text(text = note, style = noteStyle(palette.muted), maxLines = 1, modifier = GlanceModifier.padding(top = 2.dp))
    }
}

/** Tells Android about the widget. Registered in AndroidManifest.xml. */
class BudgetsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BudgetsWidget()
}
