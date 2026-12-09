// The Budgets card on Overview: each budget as a bar that fills as you spend, with a thin marker for
// where an even pace would be today, so a bar past its marker means you're spending faster than the month.
// The same card as the website's (public/js/ui/budgets.js). Edit opens BudgetSheet; budgets travel
// between the phone and the website in app-settings.json.

package me.parjanya.fintrack.ui.screens.overview

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.BudgetProgress
import me.parjanya.fintrack.core.finance.BudgetRow
import me.parjanya.fintrack.core.finance.BudgetStatus
import me.parjanya.fintrack.core.finance.budgetProgress
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate
import java.time.YearMonth

/** The name the all-spending budget goes by (see finance/Budgets.kt). */
private const val TOTAL_BUDGET_NAME = "All spending"

/** Spending in categories without a budget is mentioned once it reaches this much. */
private const val UNBUDGETED_WORTH_MENTIONING = 0.5

/** Amounts smaller than this are floating-point dust, not money. */
private const val ONE_TIME_DUST = 0.004

/** What each status says in words, so the bar's color is never the only clue. Fine says nothing. */
private fun statusWords(status: BudgetStatus): String = when (status) {
    BudgetStatus.OVER -> "Over budget"
    BudgetStatus.HEADING_OVER -> "Heading over"
    BudgetStatus.CLOSE -> "Close to the limit"
    BudgetStatus.FINE -> ""
}

/** "Day 16 of 31 · the line marks an even pace" for the month under way; "How October ended" for a finished one. */
private fun subtitleFor(progress: BudgetProgress): String = when {
    progress.isCurrentMonth -> "Day ${progress.dayOfMonth} of ${progress.daysInMonth} · the line marks an even pace"
    progress.dayOfMonth == 0 -> "${formatMonthName(progress.month)} hasn't started yet"
    else -> "How ${formatMonthName(progress.month)} ended"
}

/**
 * @param onOpenCategory opens a category's transactions in Activity
 * @param onEdit opens the sheet budgets are set in
 */
@Composable
fun BudgetsCard(
    database: Database,
    budgets: Budgets,
    month: YearMonth,
    today: LocalDate,
    onOpenCategory: (String) -> Unit,
    onEdit: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    if (budgets.isEmpty) {
        Card(title = "Budgets", subtitle = "Set a limit for the month and see how you're doing") {
            FinTrackButton(text = "Set budgets", style = ButtonStyle.PRIMARY, onClick = onEdit, modifier = Modifier.fillMaxWidth())
            Text(
                text = "FinTrack can suggest limits from your last few full months of spending.",
                style = type.caption,
                color = colors.faint,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        return
    }

    val progress = remember(database, budgets, month, today) { budgetProgress(database, budgets, month, today) }
    val rows = listOfNotNull(progress.total) + progress.categories

    Card(
        title = "Budgets",
        subtitle = subtitleFor(progress),
        action = { CardLink(text = "Edit", onClick = onEdit) },
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 14.dp),
    ) {
        for (row in rows) {
            val isCategory = row.name != TOTAL_BUDGET_NAME
            BudgetRowView(
                row = row,
                progress = progress,
                onClick = if (isCategory) ({ onOpenCategory(row.name) }) else null,
            )
            // One-time purchases are not counted against budgets, so this sits right under "All spending".
            if (row == progress.total) OneTimeNote(progress)
        }
        // With no overall budget there is no "All spending" row, so the note goes at the end.
        if (progress.total == null) OneTimeNote(progress)
        if (progress.categories.isNotEmpty() && progress.unbudgetedSpending >= UNBUDGETED_WORTH_MENTIONING) {
            Text(
                text = "${formatMoney(progress.unbudgetedSpending)} went to categories without a budget.",
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(horizontal = 8.dp).padding(top = 6.dp).hiddenWhenPrivate(),
            )
        }
    }
}

/** "+ $389.00 one-time + $1,200.00 housing, not counted": where they went, since "All spending" doesn't count them. */
@Composable
private fun OneTimeNote(progress: BudgetProgress) {
    val setApart = listOf(progress.oneTime to "one-time", progress.housing to "housing").filter { (amount, _) -> amount > ONE_TIME_DUST }
    if (setApart.isEmpty()) return
    val parts = mutableListOf<SentencePart>()
    setApart.forEachIndexed { index, (amount, word) ->
        if (index > 0) parts.add(SentencePart(" "))
        parts.add(SentencePart("+ "))
        parts.add(SentencePart(formatMoney(amount), isAmount = true))
        parts.add(SentencePart(" $word"))
    }
    parts.add(SentencePart(", not counted"))
    SentenceWithAmounts(
        parts = parts,
        style = FinTrackTheme.type.secondary,
        color = FinTrackTheme.colors.faint,
        modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 4.dp),
    )
}

/** One budget: its name and "spent of limit", the bar, then how much is left (or over) and what that means. */
@Composable
private fun BudgetRowView(row: BudgetRow, progress: BudgetProgress, onClick: (() -> Unit)?) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val barColor = when (row.status) {
        BudgetStatus.OVER -> colors.negative
        BudgetStatus.HEADING_OVER, BudgetStatus.CLOSE -> colors.warning
        BudgetStatus.FINE -> colors.positive
    }
    val words = statusWords(row.status)
    val tappable = if (onClick != null) Modifier.pressable(onClickLabel = "Show in Activity", onClick = onClick) else Modifier

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .then(tappable)
            .padding(horizontal = 8.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row {
            Text(text = row.name, style = type.body.copy(fontWeight = FontWeight.Medium), color = colors.text, modifier = Modifier.weight(1f))
            AmountText(text = "${formatMoney(row.spent)} of ${formatMoney(row.limit)}", style = type.secondary.copy(fontFeatureSettings = "tnum"), color = colors.muted)
        }

        BudgetBar(
            fillShare = row.share.coerceIn(0.0, 1.0).toFloat(),
            paceShare = if (progress.isCurrentMonth) progress.paceShare.toFloat() else null,
            color = barColor,
            description = "${row.name} budget",
        )

        Row {
            val leftOrOver = when {
                row.left < 0 -> "${formatMoney(-row.left)} over"
                row.projected == null -> "${formatMoney(row.left)} left"
                else -> "${formatMoney(row.left)} left · on pace for ${formatMoney(row.projected!!)}"
            }
            Text(text = leftOrOver, style = type.secondary, color = colors.faint, modifier = Modifier.weight(1f).hiddenWhenPrivate())
            if (words.isNotEmpty()) {
                Text(text = words, style = type.secondary.copy(fontWeight = FontWeight.SemiBold), color = barColor)
            }
        }
    }
}

/**
 * The bar: the track, the filled part, and (for the month under way) a thin marker at today's even pace.
 * It fills itself in when it first appears.
 */
@Composable
private fun BudgetBar(fillShare: Float, paceShare: Float?, color: Color, description: String) {
    val colors = FinTrackTheme.colors
    val filled = remember { Animatable(0f) }
    LaunchedEffect(fillShare) { filled.animateTo(fillShare, Motion.medium()) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fillShare, 0f..1f)
            }
            .drawBehind {
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(colors.track, cornerRadius = radius)
                drawRoundRect(color, size = Size(size.width * filled.value, size.height), cornerRadius = radius)
                if (paceShare != null) {
                    val x = size.width * paceShare
                    val overhang = 3.dp.toPx()
                    drawLine(colors.text.copy(alpha = 0.55f), Offset(x, -overhang), Offset(x, size.height + overhang), strokeWidth = 2.dp.toPx())
                }
            },
    )
}
