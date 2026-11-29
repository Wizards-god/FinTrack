// The "‹ October 2026 › All" control on Overview, Activity and Flow.
// The same rules as the website's (public/js/ui/period-picker.js).
//
// In "All" mode the month is remembered, so tapping the month label brings you back to it.

package me.parjanya.fintrack.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.Period
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Motion
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate
import java.time.YearMonth

/**
 * What the period control is showing: a month or everything, plus the month to come back to when
 * leaving "All".
 */
data class PeriodSelection(
    val month: YearMonth,
    val isAllTime: Boolean = false,
) {
    /** The period the sums are worked out for. */
    val period: Period get() = if (isAllTime) Period.AllTime else Period.Month(month)
}

/** Opens on this month when it has data, otherwise on the newest month that does. */
fun defaultPeriodSelection(database: Database, realToday: LocalDate): PeriodSelection {
    val thisMonth = YearMonth.from(realToday)
    val month = if (thisMonth in database.months) thisMonth else database.months.lastOrNull() ?: thisMonth
    return PeriodSelection(month)
}

private val PICKER_HEIGHT = 46.dp

@Composable
fun PeriodPicker(
    selection: PeriodSelection,
    database: Database,
    realToday: LocalDate,
    onSelectionChange: (PeriodSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val haptics = LocalHapticFeedback.current

    val thisMonth = YearMonth.from(realToday)
    val firstMonth = database.months.firstOrNull() ?: selection.month
    // You can step forward to this month even before it has data, but not past it.
    val lastMonth = maxOf(thisMonth, database.months.lastOrNull() ?: thisMonth)
    val isMonthMode = !selection.isAllTime

    fun select(newSelection: PeriodSelection) {
        haptics.step()
        onSelectionChange(newSelection)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(PICKER_HEIGHT)
            .clip(Shapes.pill)
            .background(colors.surface)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton(
            icon = FinTrackIcons.Previous,
            label = "Previous month",
            enabled = isMonthMode && selection.month > firstMonth,
            onClick = { select(PeriodSelection(selection.month.minusMonths(1))) },
        )

        // The month's name. Tapping it leaves "All" and returns to the month.
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(Shapes.pill)
                .background(if (isMonthMode) colors.accentTint else androidx.compose.ui.graphics.Color.Transparent)
                .pressable(enabled = !isMonthMode, onClickLabel = "Show this month") { select(selection.copy(isAllTime = false)) },
            contentAlignment = Alignment.Center,
        ) {
            // The name slides in from the side you stepped toward.
            AnimatedContent(
                targetState = selection.month,
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(Motion.short()) { width -> direction * width / 4 } + fadeIn(Motion.short()))
                        .togetherWith(slideOutHorizontally(Motion.short()) { width -> -direction * width / 4 } + fadeOut(Motion.quick()))
                },
                label = "month",
            ) { month ->
                Text(
                    text = formatMonthAndYear(month),
                    style = type.body.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isMonthMode) colors.text else colors.muted,
                    maxLines = 1,
                )
            }
        }

        StepButton(
            icon = FinTrackIcons.Next,
            label = "Next month",
            enabled = isMonthMode && selection.month < lastMonth,
            onClick = { select(PeriodSelection(selection.month.plusMonths(1))) },
        )

        Spacer(Modifier.width(4.dp))

        // "All": everything, all time.
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .clip(Shapes.pill)
                .background(if (selection.isAllTime) colors.accentTint else androidx.compose.ui.graphics.Color.Transparent)
                .pressable(onClickLabel = "Show all time") { select(selection.copy(isAllTime = true)) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "All",
                style = type.body.copy(fontWeight = FontWeight.SemiBold),
                color = if (selection.isAllTime) colors.text else colors.muted,
            )
        }
    }
}

/** The ‹ and › buttons. */
@Composable
private fun StepButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    Box(
        modifier = Modifier
            .size(PICKER_HEIGHT - 8.dp)
            .clip(CircleShape)
            .alpha(if (enabled) 1f else 0.3f)
            .pressable(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = colors.muted, modifier = Modifier.size(20.dp))
    }
}
