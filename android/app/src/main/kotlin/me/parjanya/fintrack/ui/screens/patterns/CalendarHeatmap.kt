// The calendar of every day, shaded by what was spent: one small square per day and a column per
// week, like GitHub's contributions chart. The same chart as the website's calendarHeatmapHtml
// (public/js/ui/charts/heatmap.js).
//
// The website's squares link to that day in Activity. Activity can't be opened on one day yet, so a
// tap here shows that day's total in a line under the calendar instead.

package me.parjanya.fintrack.ui.screens.patterns

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.DaySpending
import me.parjanya.fintrack.core.finance.WEEKDAY_NAMES
import me.parjanya.fintrack.core.finance.weekdayIndex
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatLongDate
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.LocalAmountsHidden
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import java.time.LocalDate
import java.time.YearMonth

/** The size of one day's square, and the gap between squares. */
private val DAY_SIZE = 20.dp
private val DAY_GAP = 3.dp

/** The room at the left for the weekday names, and the room at the top for the month names. */
private val WEEKDAY_LABEL_WIDTH = 34.dp
private val MONTH_LABEL_HEIGHT = 18.dp

private val DAY_SHAPE = RoundedCornerShape(5.dp)

/**
 * The calendar's darkest shade is set by its 95th-percentile spending day rather than its biggest
 * one, so a single rent payment doesn't leave every other day looking pale.
 */
private const val CALENDAR_SCALE_PERCENTILE = 0.95

/** Only these weekdays get a name beside the squares, like GitHub does: seven names would be too tight. */
private val LABELLED_WEEKDAYS = setOf("Mon", "Wed", "Fri")

/** Everything the calendar needs, worked out once from the days. */
private class CalendarLayout(
    val weeks: List<List<LocalDate>>,
    /** The month's name above each week's column, or "" for none; one entry per week. */
    val monthLabels: List<String>,
    val dayByDate: Map<LocalDate, DaySpending>,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    /** The spending that counts as the darkest shade. */
    val scaleMax: Double,
)

/**
 * The calendar, with the weekday names fixed at the left and the weeks scrolling sideways. It starts
 * scrolled to the newest weeks.
 *
 * @param days one entry for every day, oldest first (dailySpending)
 * @param today the day the numbers are worked out for; later days (and the first week's days before
 *   the range begins) are left blank
 */
@Composable
fun CalendarHeatmap(days: List<DaySpending>, today: LocalDate, onOpenDay: (LocalDate) -> Unit, modifier: Modifier = Modifier) {
    val layout = remember(days, today) { calendarLayoutFor(days, today) }
    if (layout == null) return

    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    var selectedDate by remember(days) { mutableStateOf<LocalDate?>(null) }

    // Start at the newest weeks, which are at the right-hand end.
    val scrollState = rememberScrollState()
    LaunchedEffect(scrollState.maxValue) { scrollState.scrollTo(scrollState.maxValue) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row {
            WeekdayNames()
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(DAY_GAP),
            ) {
                for ((weekIndex, week) in layout.weeks.withIndex()) {
                    WeekColumn(
                        week = week,
                        monthLabel = layout.monthLabels[weekIndex],
                        layout = layout,
                        today = today,
                        selectedDate = selectedDate,
                        onSelect = { date -> selectedDate = if (selectedDate == date) null else date },
                    )
                }
            }
        }

        // What the tapped day came to, with a link to its purchases (the website's squares are links to
        // Activity; on a phone a tap first says what the day was, so a small square isn't a mis-tap away).
        val selected = selectedDate
        Text(
            text = if (selected != null) dayDescription(selected, layout.dayByDate[selected]) else "Tap a day to see what it came to",
            style = type.secondary,
            color = if (selected != null) colors.text else colors.faint,
            modifier = Modifier.hiddenWhenPrivate(),
        )
        if (selected != null) {
            CardLink(text = "See that day in Activity", onClick = { onOpenDay(selected) })
        }

        Legend()
    }
}

/** The weekday names down the left side, lined up with the rows of squares. */
@Composable
private fun WeekdayNames() {
    val colors = FinTrackTheme.colors

    Column(
        modifier = Modifier.width(WEEKDAY_LABEL_WIDTH),
        verticalArrangement = Arrangement.spacedBy(DAY_GAP),
    ) {
        // The same room the weeks leave for their month names.
        Spacer(Modifier.height(MONTH_LABEL_HEIGHT))
        for (weekday in WEEKDAY_NAMES) {
            Box(modifier = Modifier.height(DAY_SIZE), contentAlignment = Alignment.CenterStart) {
                if (weekday in LABELLED_WEEKDAYS) {
                    Text(text = weekday, style = FinTrackTheme.type.caption, color = colors.faint, maxLines = 1)
                }
            }
        }
    }
}

/** One week: its month name on top (when a month starts in it) and seven squares, Monday first. */
@Composable
private fun WeekColumn(
    week: List<LocalDate>,
    monthLabel: String,
    layout: CalendarLayout,
    today: LocalDate,
    selectedDate: LocalDate?,
    onSelect: (LocalDate) -> Unit,
) {
    val colors = FinTrackTheme.colors

    Column(verticalArrangement = Arrangement.spacedBy(DAY_GAP)) {
        // The name is wider than the column, so it is allowed to spill over into the next one.
        Box(modifier = Modifier.height(MONTH_LABEL_HEIGHT).width(DAY_SIZE)) {
            if (monthLabel.isNotEmpty()) {
                Text(
                    text = monthLabel,
                    style = FinTrackTheme.type.caption,
                    color = colors.faint,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(align = Alignment.Start, unbounded = true),
                )
            }
        }

        for (date in week) {
            val isInRange = date >= layout.firstDate && date <= layout.lastDate
            if (isInRange) {
                DaySquare(
                    day = layout.dayByDate[date],
                    date = date,
                    scaleMax = layout.scaleMax,
                    isToday = date == today,
                    isSelected = date == selectedDate,
                    onSelect = { onSelect(date) },
                )
            } else {
                Spacer(Modifier.size(DAY_SIZE))
            }
        }
    }
}

/** One day's square, shaded by what was spent. Today has a thin outline, and the tapped day a bolder one. */
@Composable
private fun DaySquare(
    day: DaySpending?,
    date: LocalDate,
    scaleMax: Double,
    isToday: Boolean,
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val level = shadeLevel(day?.total ?: 0.0, scaleMax)

    val outline = when {
        isSelected -> Modifier.border(2.dp, colors.text, DAY_SHAPE)
        isToday -> Modifier.border(1.dp, colors.muted, DAY_SHAPE)
        else -> Modifier
    }

    // A screen reader reads the amount, unless Hide amounts is on.
    val amountsAreHidden = LocalAmountsHidden.current
    val spokenLabel = if (amountsAreHidden) formatLongDate(date) else spokenDayDescription(date, day)

    Box(
        modifier = Modifier
            .size(DAY_SIZE)
            .clip(DAY_SHAPE)
            .background(shadeColor(level))
            .then(outline)
            .pressable(onClick = onSelect)
            .semantics { contentDescription = spokenLabel },
    )
}

/** "Less [squares] More", so the shades can be read. */
@Composable
private fun Legend() {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "Less", style = type.caption, color = colors.faint, modifier = Modifier.padding(end = 2.dp))
        for (level in 0 until HEAT_LEVEL_COUNT) {
            Box(modifier = Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(shadeColor(level)))
        }
        Text(text = "More", style = type.caption, color = colors.faint, modifier = Modifier.padding(start = 2.dp))
    }
}

/* -------------------------------------------------------------------------- */
/* Working out the layout                                                     */
/* -------------------------------------------------------------------------- */

/** The calendar's weeks, month names and shading scale, or null when there are no days at all. */
private fun calendarLayoutFor(days: List<DaySpending>, today: LocalDate): CalendarLayout? {
    if (days.isEmpty()) return null

    val firstDate = days.first().date
    val lastDate = if (days.last().date < today) days.last().date else today
    val weeks = weeksCovering(firstDate, lastDate)
    val monthLabels = weeks.indices.map { weekIndex -> monthLabelForWeek(weeks, weekIndex, firstDate, lastDate) }

    return CalendarLayout(
        weeks = weeks,
        monthLabels = monthLabels,
        dayByDate = days.associateBy { day -> day.date },
        firstDate = firstDate,
        lastDate = lastDate,
        scaleMax = busyDayTotal(days),
    )
}

/**
 * Every Monday-to-Sunday week that touches the range, as lists of seven dates. The first week starts on
 * the Monday on or before [firstDate].
 */
private fun weeksCovering(firstDate: LocalDate, lastDate: LocalDate): List<List<LocalDate>> {
    val weeks = mutableListOf<List<LocalDate>>()
    var monday = firstDate.minusDays(weekdayIndex(firstDate).toLong())
    while (monday <= lastDate) {
        weeks.add((0L until 7L).map { offset -> monday.plusDays(offset) })
        monday = monday.plusDays(7)
    }
    return weeks
}

/**
 * The month name shown above a week column ("Oct"), or "" for no label. A week gets its month's name
 * when that month starts during it. The very first week is named too (it's where the calendar
 * starts), unless another month starts within the next two weeks, where the two labels would collide.
 */
private fun monthLabelForWeek(weeks: List<List<LocalDate>>, weekIndex: Int, firstDate: LocalDate, lastDate: LocalDate): String {
    fun isFirstOfMonthInRange(date: LocalDate): Boolean = date.dayOfMonth == 1 && date >= firstDate && date <= lastDate

    val monthStart = weeks[weekIndex].firstOrNull { date -> isFirstOfMonthInRange(date) }
    if (monthStart != null) return formatShortMonthName(YearMonth.from(monthStart))

    if (weekIndex == 0) {
        val nextLabelIsClose = weeks.drop(1).take(2).any { week -> week.any { date -> isFirstOfMonthInRange(date) } }
        return if (nextLabelIsClose) "" else formatShortMonthName(YearMonth.from(firstDate))
    }
    return ""
}

/**
 * The spending that counts as "darkest" on the calendar: the day that 95% of spending days sit at
 * or below. Quiet days are left out, so a month with many of them doesn't make every purchase look big.
 */
private fun busyDayTotal(days: List<DaySpending>): Double {
    val spendingDays = days.map { day -> day.total }.filter { total -> total > 0 }.sorted()
    if (spendingDays.isEmpty()) return 0.0
    val index = ((spendingDays.size - 1) * CALENDAR_SCALE_PERCENTILE).toInt()
    return spendingDays[index]
}

/* -------------------------------------------------------------------------- */
/* Words for the tapped day and for screen readers                            */
/* -------------------------------------------------------------------------- */

/** "Fri, Oct 16 · $42.10 · 3 purchases", or "Fri, Oct 16 · no spending". */
private fun dayDescription(date: LocalDate, day: DaySpending?): String {
    val shortName = "${WEEKDAY_NAMES[weekdayIndex(date)]}, ${formatShortDate(date)}"
    val total = day?.total ?: 0.0
    if (!(total > 0)) return "$shortName · no spending"
    return "$shortName · ${formatMoney(total)} · ${countOf(day?.count ?: 0, "purchase")}"
}

/** "Friday, October 16, 2026: $42.10, 3 purchases", for a screen reader. */
private fun spokenDayDescription(date: LocalDate, day: DaySpending?): String {
    val total = day?.total ?: 0.0
    if (!(total > 0)) return "${formatLongDate(date)}: no spending"
    return "${formatLongDate(date)}: ${formatMoney(total)}, ${countOf(day?.count ?: 0, "purchase")}"
}
