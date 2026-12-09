// The Spent widget: what you've spent this month, how that compares with last month by the same day,
// and (when you have a total budget) a bar showing how much of it is used. Tapping it opens Overview.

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
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import me.parjanya.fintrack.core.finance.BudgetStatus
import me.parjanya.fintrack.core.finance.budgetProgress
import me.parjanya.fintrack.core.finance.paceAgainstLastMonth
import me.parjanya.fintrack.core.finance.projectMonthEnd
import me.parjanya.fintrack.core.finance.setApartWidgetLines
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.format.DataFreshness
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatWholeDollars
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/** Within this percent of last month reads as "about the same". */
private const val ABOUT_THE_SAME_PERCENT = 5

/**
 * How tall the widget must be to fit the "+ $389.00 one-time" line under the total. These are estimated from
 * font sizes and padding, so check them on a real 2-cell widget. Without a budget the stack is the label, the
 * total and two note lines (about 120dp); with one it also holds the bar and the "left of" line (about 160dp).
 * The one-time line is the optional extra, so it gives way before the budget block gets pushed off the bottom.
 */
private val TALL_ENOUGH_FOR_ONE_TIME_LINE = 120.dp
private val TALL_ENOUGH_FOR_ONE_TIME_LINE_WITH_BUDGET = 160.dp

/** The figures the widget shows, worked out before drawing. */
private data class SpentFigures(
    val label: String,
    val spent: String,
    /** "+ $389.00 one-time" (one-time purchases are not in the total), or empty when there are none this month. */
    val oneTime: String,
    /** "+ $1,200.00 housing", or empty when this month has none set apart. */
    val housing: String,
    /** "18% more than September by day 16", or "On pace for about $1,196" when there's no last month. */
    val comparison: String,
    /** How much of the total budget is used (0 to 1), or null when there's no total budget. */
    val budgetShare: Float?,
    /** "$742 left of $1,500", or "$13 over budget". */
    val budgetLine: String?,
    val isOverBudget: Boolean,
)

class SpentWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val input = loadWidgetInput(context)
        val figures = input.data?.let { data ->
            val database = data.database
            val today = input.today
            val month = YearMonth.from(today)
            val totals = summarizeTransactions(database, database.transactions.filter { it.month == month })
            val spent = totals.spent

            val pace = paceAgainstLastMonth(database, month, today)
            val comparison = if (pace != null && pace.lastMonthByThen > 0) {
                val percent = ((pace.spentSoFar - pace.lastMonthByThen) / pace.lastMonthByThen * 100).roundToInt()
                val lastMonth = formatMonthName(pace.previousMonth)
                when {
                    abs(percent) < ABOUT_THE_SAME_PERCENT -> "About the same as $lastMonth by day ${pace.day}"
                    percent > 0 -> "$percent% more than $lastMonth by day ${pace.day}"
                    else -> "${-percent}% less than $lastMonth by day ${pace.day}"
                }
            } else {
                projectMonthEnd(database, month, today)?.let { projection ->
                    input.amount("On pace for about ${formatWholeDollars(projection.projected)}")
                }.orEmpty()
            }

            val totalBudget = budgetProgress(database, data.settings.budgets, month, today).total
            SpentFigures(
                label = "Spent in ${formatMonthName(month)}",
                spent = input.amount(formatMoney(spent)),
                oneTime = if (totals.oneTime > 0.004) "+ ${input.amount(formatMoney(totals.oneTime))} one-time" else "",
                housing = if (totals.housing > 0.004) "+ ${input.amount(formatMoney(totals.housing))} housing" else "",
                comparison = comparison,
                budgetShare = totalBudget?.share?.toFloat()?.coerceIn(0f, 1f),
                budgetLine = totalBudget?.let { row ->
                    if (row.left < 0) {
                        input.amount("${formatMoney(-row.left)} over budget")
                    } else {
                        input.amount("${formatMoney(row.left)} left of ${formatMoney(row.limit)}")
                    }
                },
                isOverBudget = totalBudget?.status == BudgetStatus.OVER,
            )
        }

        provideContent {
            GlanceTheme {
                val palette = widgetPalette(input.colours)
                WidgetCard(palette, page = "overview") {
                    if (figures == null) NotConnectedYet(palette) else SpentContent(figures, palette, input.freshness)
                }
            }
        }
    }
}

@Composable
private fun SpentContent(figures: SpentFigures, palette: WidgetPalette, freshness: DataFreshness?) {
    WidgetLabel(figures.label, palette, freshness = freshness)
    Text(text = figures.spent, style = bigFigureStyle(palette.text), maxLines = 1)
    // Only when there is room: a short widget keeps to the total and how it compares.
    val heightNeeded =
        if (figures.budgetShare != null) TALL_ENOUGH_FOR_ONE_TIME_LINE_WITH_BUDGET else TALL_ENOUGH_FOR_ONE_TIME_LINE
    val size = LocalSize.current
    if (size.height >= heightNeeded) {
        // One-time purchases and housing: housing beside the one-time line when wide enough, else under it if the height allows.
        val room = 1 + ((size.height - heightNeeded) / 16.dp).toInt()
        for (line in setApartWidgetLines(figures.oneTime.ifEmpty { null }, figures.housing.ifEmpty { null }, size.width.value.toInt(), room)) {
            Text(text = line, style = noteStyle(palette.muted), maxLines = 1)
        }
    }
    if (figures.comparison.isNotEmpty()) {
        Text(text = figures.comparison, style = noteStyle(palette.muted), maxLines = 1)
    }

    val share = figures.budgetShare
    if (share != null) {
        Spacer(GlanceModifier.height(8.dp))
        LinearProgressIndicator(
            progress = share,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            color = if (figures.isOverBudget) palette.negative else palette.accent,
            backgroundColor = palette.track,
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(
            text = figures.budgetLine.orEmpty(),
            style = noteStyle(if (figures.isOverBudget) palette.negative else palette.muted),
            maxLines = 1,
        )
    }
}

/** Tells Android about the widget. Registered in AndroidManifest.xml. */
class SpentWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SpentWidget()
}
