// No-spend streaks: how many days in a row you have gone without a purchase, your best run, how this
// month compares with last month, and a calendar of the past year. Chips switch between "Any spending"
// and one category at a time. The same page as the website's (public/js/views/streaks.js), and the same
// calendar as public/js/ui/charts/streak-calendar.js.
//
// The Insights card that links here (StreaksInsightCard) lives in this file too, because it shows the
// same numbers. The numbers come from core finance/Streaks.kt, which is careful about days the app
// cannot know about yet; this page says so in plain words rather than hiding it.

package me.parjanya.fintrack.ui.screens.streaks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.parjanya.fintrack.core.finance.CategoryStreak
import me.parjanya.fintrack.core.finance.DayStatus
import me.parjanya.fintrack.core.finance.KnownLimit
import me.parjanya.fintrack.core.finance.StreakDay
import me.parjanya.fintrack.core.finance.StreakHistory
import me.parjanya.fintrack.core.finance.WEEKDAY_NAMES
import me.parjanya.fintrack.core.finance.categoryStreaks
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.lastStreakDayIn
import me.parjanya.fintrack.core.finance.streakHistory
import me.parjanya.fintrack.core.finance.weekdayIndex
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatShortMonthName
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.CardLink
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.ExportBarAction
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.theme.FinTrackColors
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/* -------------------------------------------------------------------------- */
/* Numbers                                                                    */
/* -------------------------------------------------------------------------- */

/** "2 more days beats your best" is only said when that many days or fewer would do it. */
private const val NUDGE_WITHIN_DAYS = 3

/** The label of the chip (and the choice) that counts every kind of spending. */
private const val ANY_SPENDING = "Any spending"

/** The calendar shows at most this many weeks (a year and a bit). Older history is still counted. */
private const val MOST_WEEKS_SHOWN = 53

/** The darkest spent shade is set by the 95th-percentile spending day, so one rent payment doesn't wash out the rest. */
private const val SCALE_PERCENTILE = 0.95

/** Spent days come in four shades. Level 4 is the busiest. */
private const val SPENT_LEVELS = 4

/** How see-through each spent shade is (level 1 first): the accent color, from faint to full. */
private val SPENT_SHADE_OPACITY = listOf(0.25f, 0.45f, 0.70f, 1.0f)

/** A bills-only day is the no-spend green, paler. */
private const val BILLS_ONLY_OPACITY = 0.45f

/** The calendar's squares. */
private val DAY_SIZE = 14.dp
private val DAY_GAP = 3.dp

/** The room above the squares for the month names. */
private val MONTH_LABEL_HEIGHT = 16.dp

/** The rows that get a weekday name: the squares are too small for all seven. */
private val LABELLED_WEEKDAYS = setOf("Mon", "Wed", "Fri")

/* -------------------------------------------------------------------------- */
/* The page                                                                   */
/* -------------------------------------------------------------------------- */

/**
 * The No-spend streaks page.
 *
 * @param category the category to start on, or null for all spending. The chips switch between them
 *   without leaving the page.
 */
@Composable
fun StreaksScreen(page: PageContext, category: String?) {
    val today = page.today

    // The page's scroll position, so choosing a category from the list at the bottom can take you back up.
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // "" means all spending, the way core's streakHistory asks for it.
    var chosenCategory by rememberSaveable(category) { mutableStateOf(category.orEmpty()) }

    val baseHistory = remember(page.database, today) { streakHistory(page.database, today) }
    val categoryRows = remember(page.database, today) { categoryStreaks(page.database, today) }

    // Nothing to count yet.
    if (baseHistory.days.isEmpty()) {
        FinTrackScreen(title = "No-spend streaks", subtitle = "Nothing to count yet", onBack = page.actions.goBack, actions = { ExportBarAction(page) }) {
            item(key = "empty") {
                Card {
                    EmptyState(title = "No history yet", message = "Streaks start once there are some transactions to count days from.")
                }
            }
        }
        return
    }

    val knownThroughText = "Counted through ${formatShortDate(baseHistory.knownThrough)}"

    // A category that isn't in the list (an old link, or one with too few purchases) shows an empty state.
    val isUnknownCategory = chosenCategory.isNotEmpty() && categoryRows.none { row -> row.category == chosenCategory }
    if (isUnknownCategory) {
        FinTrackScreen(title = "No-spend streaks", subtitle = knownThroughText, onBack = page.actions.goBack, actions = { ExportBarAction(page) }) {
            item(key = "chips") { CategoryChips(categoryRows, chosenCategory) { choice -> chosenCategory = choice } }
            item(key = "empty") {
                Card {
                    EmptyState(
                        title = "No streak for this category",
                        message = "There aren’t enough purchases in “$chosenCategory” to count streaks. Pick another one above.",
                    )
                }
            }
        }
        return
    }

    // Heavy work: only worked out again when the category or the data changes.
    val history = remember(page.database, today, chosenCategory) {
        if (chosenCategory.isEmpty()) baseHistory else streakHistory(page.database, today, chosenCategory)
    }

    FinTrackScreen(title = "No-spend streaks", subtitle = knownThroughText, onBack = page.actions.goBack, actions = { ExportBarAction(page) }, listState = listState) {
        item(key = "chips") { CategoryChips(categoryRows, chosenCategory) { choice -> chosenCategory = choice } }
        item(key = "hero") { HeroCard(history, chosenCategory) }
        item(key = "best") { BestStreakCard(history, today) }
        item(key = "month") { ThisMonthCard(history, today) }
        item(key = "last-spent") { LastSpentCard(history, today) }
        item(key = "calendar") { CalendarCard(page, history, today, chosenCategory) }
        if (categoryRows.isNotEmpty()) {
            item(key = "categories") {
                CategoriesCard(categoryRows, chosenCategory) { choice ->
                    chosenCategory = choice
                    // The hero and tiles that the choice changes are at the top, so take the reader there.
                    scope.launch { listState.animateScrollToItem(0) }
                }
            }
        }
        item(key = "notes") {
            Text(
                text = notesText(history),
                style = FinTrackTheme.type.caption,
                color = FinTrackTheme.colors.faint,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Chips                                                                      */
/* -------------------------------------------------------------------------- */

/**
 * "Any spending" and one chip per category, in a row that scrolls sideways.
 *
 * @param onChoose called with the category's name, or "" for all spending
 */
@Composable
private fun CategoryChips(rows: List<CategoryStreak>, chosenCategory: String, onChoose: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Chip(text = ANY_SPENDING, isSelected = chosenCategory.isEmpty(), onClick = { onChoose("") })
        for (row in rows) {
            Chip(text = row.category, isSelected = row.category == chosenCategory, onClick = { onChoose(row.category) })
        }
    }
}

/* -------------------------------------------------------------------------- */
/* The hero and the tiles                                                     */
/* -------------------------------------------------------------------------- */

/** The big number: the streak you are on, with a nudge underneath when you are close to your best. */
@Composable
private fun HeroCard(history: StreakHistory, category: String) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val label = if (category.isEmpty()) "Current no-spend streak" else "Current streak without $category"

    Card {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(imageVector = FinTrackIcons.Flame, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            Text(text = label, style = type.secondary, color = colors.muted)
        }
        Text(
            text = countOf(history.current.length, "day"),
            style = type.heroNumber,
            color = colors.text,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(text = nudgeText(history), style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 4.dp))
    }
}

/**
 * One sentence under the big number.
 *   no streak:                     "Last spent on Oct 16. Your best is 3 days."
 *   2 days behind your best:       "2 more days beats your best"
 *   the best run you have had:     "This is your best yet"
 */
private fun nudgeText(history: StreakHistory): String {
    val current = history.current.length
    val best = history.best.length

    if (current == 0) {
        val lastSpentDate = history.lastSpentDate
        val lastSpent = if (lastSpentDate != null) "Last spent on ${formatShortDate(lastSpentDate)}." else ""
        val bestWords = if (best > 0) "Your best is ${countOf(best, "day")}." else "A finished day with no purchases starts a streak."
        return listOf(lastSpent, bestWords).filter { sentence -> sentence.isNotEmpty() }.joinToString(" ")
    }

    if (current >= best && current > 1) return "This is your best yet"

    val daysToBeatBest = best - current + 1
    if (daysToBeatBest <= NUDGE_WITHIN_DAYS) return "$daysToBeatBest more ${if (daysToBeatBest == 1) "day" else "days"} beats your best"
    return "Your best is ${countOf(best, "day")}"
}

/** A small figure card: a label, a number and a note under it. */
@Composable
private fun StatTile(label: String, value: String, note: String) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card {
        Text(text = label, style = type.secondary, color = colors.muted)
        Text(text = value, style = type.statNumber, color = colors.text, modifier = Modifier.padding(top = 2.dp))
        Text(text = note, style = type.caption, color = colors.faint, modifier = Modifier.padding(top = 2.dp))
    }
}

/** "7 days" with "Aug 2 – Aug 8" underneath. */
@Composable
private fun BestStreakCard(history: StreakHistory, today: LocalDate) {
    val from = history.best.from
    val to = history.best.to
    if (history.best.length == 0 || from == null || to == null) {
        StatTile(label = "Best streak", value = "—", note = "No streak yet")
        return
    }
    StatTile(label = "Best streak", value = countOf(history.best.length, "day"), note = dateSpanText(from, to, today))
}

/**
 * "4 days" this month, with last month at the same point underneath ("6 days by Sep 12 last month").
 * The same point is the last day the app can count, which may be before today. When none of this month
 * is known yet, the tile says so rather than claiming 0 days.
 */
@Composable
private fun ThisMonthCard(history: StreakHistory, today: LocalDate) {
    val label = "No-spend days in ${formatMonthName(YearMonth.from(today))}"
    val countedThrough = history.monthCountedThrough
    if (countedThrough == null) {
        StatTile(label = label, value = "—", note = "No finished days to count yet")
        return
    }

    val value = countOf(history.noSpendThisMonth, "day")
    val lastMonthCount = history.noSpendLastMonthSamePoint
    if (lastMonthCount == null) {
        StatTile(label = label, value = value, note = "Last month isn’t in your history")
        return
    }

    // The same day number a month earlier; java.time cuts it at that month's last day.
    val samePointLastMonth = countedThrough.minusMonths(1)
    StatTile(label = label, value = value, note = "${countOf(lastMonthCount, "day")} by ${formatShortDate(samePointLastMonth)} last month")
}

/** "Oct 12" with "4 days ago" underneath. */
@Composable
private fun LastSpentCard(history: StreakHistory, today: LocalDate) {
    val lastSpentDate = history.lastSpentDate
    if (lastSpentDate == null) {
        StatTile(label = "Last spent", value = "—", note = "No purchases yet")
        return
    }
    StatTile(label = "Last spent", value = formatShortDate(lastSpentDate), note = daysAgoText(lastSpentDate, today))
}

/** "Today", "Yesterday", "4 days ago". */
private fun daysAgoText(date: LocalDate, today: LocalDate): String {
    val days = ChronoUnit.DAYS.between(date, today).toInt()
    if (days <= 0) return "Today"
    if (days == 1) return "Yesterday"
    return "$days days ago"
}

/** "Aug 2 – Aug 8", "Aug 2" for a single day. A year is added when a date isn't in this year. */
private fun dateSpanText(from: LocalDate, to: LocalDate, today: LocalDate): String {
    fun withYear(date: LocalDate): String {
        return if (date.year == today.year) formatShortDate(date) else "${formatShortDate(date)}, ${date.year}"
    }
    return if (from == to) withYear(from) else "${withYear(from)} – ${withYear(to)}"
}

/* -------------------------------------------------------------------------- */
/* The calendar                                                               */
/* -------------------------------------------------------------------------- */

/** The card holding the past year's squares, their key, and a line counting each kind of day. */
@Composable
private fun CalendarCard(page: PageContext, history: StreakHistory, today: LocalDate, category: String) {
    val colors = FinTrackTheme.colors
    val subtitle = if (category.isEmpty()) "Days with no purchases glow green" else "Days with no $category purchases glow green"

    Card(title = "The past year", subtitle = subtitle) {
        StreakCalendar(history, today, onOpenDay = { date -> page.actions.open(Route.Activity(query = "q=on:$date")) })
        Text(
            text = dayCountsText(history),
            style = FinTrackTheme.type.caption,
            color = colors.faint,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

/** The calendar's colors written out as numbers: "31 no-spend days, 4 bills-only days, 68 days with a purchase, 15 not known." */
private fun dayCountsText(history: StreakHistory): String {
    val counts = history.days.groupingBy { day -> day.status }.eachCount()
    val noSpend = counts[DayStatus.NO_SPEND] ?: 0
    val billsOnly = counts[DayStatus.BILLS_ONLY] ?: 0
    val spent = counts[DayStatus.SPENT] ?: 0
    val unknown = counts[DayStatus.UNKNOWN] ?: 0

    val parts = mutableListOf(countOf(noSpend, "no-spend day"))
    if (billsOnly > 0) parts.add(countOf(billsOnly, "bills-only day"))
    parts.add("${countOf(spent, "day")} with a purchase")
    parts.add("$unknown not known")

    // The counts cover all of history, so a first day in an earlier year needs its year to be understood.
    val firstDay = history.days.first().date
    val lastDay = history.days.last().date
    val firstDayText = if (firstDay.year < lastDay.year) formatDateWithYear(firstDay) else formatShortDate(firstDay)
    return "Since $firstDayText: ${parts.joinToString(", ")}."
}

/** How a square is drawn: its status, and for a spent day how dark (1 to 4). */
private data class DayLook(val status: DayStatus, val level: Int)

/**
 * The spending that counts as the darkest shade: the day that 95% of spent days sit at or below.
 * 0 when nothing was spent (then every spent day gets the lightest shade).
 */
private fun busiestSpendingTotal(days: List<StreakDay>): Double {
    val totals = days.filter { day -> day.status == DayStatus.SPENT && day.total > 0 }.map { day -> day.total }.sorted()
    if (totals.isEmpty()) return 0.0
    return totals[((totals.size - 1) * SCALE_PERCENTILE).toInt()]
}

/**
 * Which of the four spent shades (1 to 4) a day gets. The level follows the square root of the day's
 * share of [scaleMax], so a few big days don't wash all the others out. Never below 1: a spent day is
 * never drawn like an empty one, even when a refund outweighed it.
 */
private fun spentLevel(total: Double, scaleMax: Double): Int {
    if (!(total > 0) || !(scaleMax > 0)) return 1
    val share = minOf(total / scaleMax, 1.0)
    return maxOf(1, Math.ceil(Math.sqrt(share) * SPENT_LEVELS).toInt())
}

/** The fill of a square: green for no-spend, paler green for bills only, the accent for spent. */
private fun fillOf(look: DayLook, colors: FinTrackColors): Color {
    return when (look.status) {
        DayStatus.NO_SPEND -> colors.positive
        DayStatus.BILLS_ONLY -> colors.positive.copy(alpha = BILLS_ONLY_OPACITY)
        DayStatus.SPENT -> colors.accent.copy(alpha = SPENT_SHADE_OPACITY[look.level - 1])
        DayStatus.UNKNOWN -> colors.surfaceRaised
    }
}

/** Draws one square. A day that isn't known is hatched with diagonal lines. */
private fun DrawScope.drawDaySquare(look: DayLook, colors: FinTrackColors, topLeft: Offset, side: Float) {
    val corner = CornerRadius(side * 0.22f)
    drawRoundRect(color = fillOf(look, colors), topLeft = topLeft, size = Size(side, side), cornerRadius = corner)

    if (look.status == DayStatus.UNKNOWN) {
        val left = topLeft.x
        val top = topLeft.y
        val right = left + side
        val bottom = top + side
        val middle = side / 2
        val hatchWidth = 1.2f * density
        // One long diagonal and a short one at each side of it, all inside the square.
        drawLine(colors.axisLine, Offset(left, bottom), Offset(right, top), strokeWidth = hatchWidth)
        drawLine(colors.axisLine, Offset(left, top + middle), Offset(left + middle, top), strokeWidth = hatchWidth)
        drawLine(colors.axisLine, Offset(left + middle, bottom), Offset(right, top + middle), strokeWidth = hatchWidth)
    }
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
 * when that month starts during it. The very first week is named too (it's where the calendar starts),
 * unless another month starts within the next two weeks, where the two labels would collide.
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
 * The calendar: about a year of small squares, one column per week, Monday on top, like GitHub's
 * contributions chart. It starts scrolled to the newest weeks, which are the interesting ones.
 *
 * The website's squares have a tooltip, and a spent day links to that day in Activity. On a phone a tap
 * selects a square instead: a line under the calendar says what the day was, and a link opens it.
 *
 * @param onOpenDay called with the day whose purchases should be shown in Activity
 */
@Composable
private fun StreakCalendar(history: StreakHistory, today: LocalDate, onOpenDay: (LocalDate) -> Unit) {
    val colors = FinTrackTheme.colors
    val textMeasurer = rememberTextMeasurer()
    val monthLabelStyle = FinTrackTheme.type.caption.copy(color = colors.faint)

    // Worked out once per history, not on every redraw.
    val layout = remember(history, today) { calendarLayout(history, today) }
    val scrollState = rememberScrollState()
    LaunchedEffect(scrollState.maxValue) { scrollState.scrollTo(scrollState.maxValue) }

    // The day last tapped, or null. A new history (another category) starts with nothing selected.
    var selectedDate by remember(history) { mutableStateOf<LocalDate?>(null) }

    val weeks = layout.weeks
    val columnWidth = DAY_SIZE + DAY_GAP
    val gridWidth = columnWidth * weeks.size
    val gridHeight = MONTH_LABEL_HEIGHT + columnWidth * 7

    val summary = "No-spend days, ${formatShortDate(layout.firstDate)} to ${formatShortDate(layout.lastDate)}. ${dayCountsText(history)}"

    Row(modifier = Modifier.fillMaxWidth()) {
        // The weekday names stay put while the squares scroll.
        Column(modifier = Modifier.padding(end = 6.dp)) {
            Spacer(Modifier.height(MONTH_LABEL_HEIGHT))
            for (weekday in WEEKDAY_NAMES) {
                Box(modifier = Modifier.height(columnWidth), contentAlignment = Alignment.CenterStart) {
                    if (weekday in LABELLED_WEEKDAYS) {
                        Text(text = weekday, style = FinTrackTheme.type.caption, color = colors.faint, maxLines = 1)
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).horizontalScroll(scrollState)) {
            Canvas(
                modifier = Modifier
                    .size(width = gridWidth, height = gridHeight)
                    .semantics { contentDescription = summary }
                    .pointerInput(layout) {
                        // The tap position is measured from the canvas's own corner, so the sideways
                        // scrolling is already allowed for. The grid is drawn with the same step below.
                        detectTapGestures { tap ->
                            val tappedDate = dateAtOffset(tap, layout, step = columnWidth.toPx(), monthRowHeight = MONTH_LABEL_HEIGHT.toPx())
                            selectedDate = if (tappedDate == selectedDate) null else tappedDate
                        }
                    },
            ) {
                val step = columnWidth.toPx()
                val side = DAY_SIZE.toPx()
                val monthRow = MONTH_LABEL_HEIGHT.toPx()

                for ((weekIndex, weekDates) in weeks.withIndex()) {
                    val left = weekIndex * step

                    val monthLabel = monthLabelForWeek(weeks, weekIndex, layout.firstDate, layout.lastDate)
                    if (monthLabel.isNotEmpty()) {
                        drawText(textMeasurer, monthLabel, topLeft = Offset(left, 0f), style = monthLabelStyle)
                    }

                    for ((rowIndex, date) in weekDates.withIndex()) {
                        // Days before the range begins and after today are left blank.
                        if (date < layout.firstDate || date > layout.lastDate) continue
                        val day = layout.dayByDate[date] ?: continue

                        val look = DayLook(day.status, if (day.status == DayStatus.SPENT) spentLevel(day.total, layout.scaleMax) else 1)
                        val topLeft = Offset(left, monthRow + rowIndex * step)
                        drawDaySquare(look, colors, topLeft, side)

                        // The tapped day gets a bold outline; today a thinner one so it can be found.
                        if (date == selectedDate) {
                            drawRoundRect(
                                color = colors.text,
                                topLeft = topLeft,
                                size = Size(side, side),
                                cornerRadius = CornerRadius(side * 0.22f),
                                style = Stroke(width = 2.5f * density),
                            )
                        } else if (date == today) {
                            drawRoundRect(
                                color = colors.text,
                                topLeft = topLeft,
                                size = Size(side, side),
                                cornerRadius = CornerRadius(side * 0.22f),
                                style = Stroke(width = 1.5f * density),
                            )
                        }
                    }
                }
            }
        }
    }

    CalendarLegend()

    val selected = selectedDate
    val selectedDay = if (selected != null) layout.dayByDate[selected] else null
    if (selected != null && selectedDay != null) {
        SelectedDayLine(selectedDay)
        if (selectedDay.status == DayStatus.SPENT) {
            CardLink(text = "See that day in Activity", onClick = { onOpenDay(selected) })
        }
    } else {
        Text(
            text = "Tap a day to see what it was",
            style = FinTrackTheme.type.secondary,
            color = colors.faint,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/**
 * The calendar day under a tap, or null for the gaps, the month-name row, and the blank squares before
 * the range begins and after today. [step] is one square plus its gap, in pixels; [monthRowHeight] is
 * the room above the squares for the month names.
 */
private fun dateAtOffset(tap: Offset, layout: CalendarLayout, step: Float, monthRowHeight: Float): LocalDate? {
    if (tap.x < 0f || tap.y < monthRowHeight) return null

    val weekIndex = (tap.x / step).toInt()
    val rowIndex = ((tap.y - monthRowHeight) / step).toInt()
    if (weekIndex !in layout.weeks.indices || rowIndex !in 0 until 7) return null

    val date = layout.weeks[weekIndex][rowIndex]
    if (date < layout.firstDate || date > layout.lastDate) return null
    return date
}

/**
 * What the tapped day was, worded as the website's tooltip is:
 *   a spent day:  "Fri, Oct 16 · $42.10 · 3 purchases"  (the amount is blurred under Hide amounts)
 *   other days:   "Fri, Oct 16 · no-spend day"
 */
@Composable
private fun SelectedDayLine(day: StreakDay) {
    val colors = FinTrackTheme.colors
    val style = FinTrackTheme.type.secondary
    val dayName = "${WEEKDAY_NAMES[weekdayIndex(day.date)]}, ${formatShortDate(day.date)}"

    if (day.status != DayStatus.SPENT) {
        val what = when (day.status) {
            DayStatus.NO_SPEND -> "no-spend day"
            DayStatus.BILLS_ONLY -> "only bills that charge on their own"
            else -> "not known yet, so it isn’t counted"
        }
        Text(text = "$dayName · $what", style = style, color = colors.text, modifier = Modifier.padding(top = 10.dp))
        return
    }

    Row(modifier = Modifier.padding(top = 10.dp)) {
        Text(text = "$dayName · ", style = style, color = colors.text)
        AmountText(text = formatMoney(day.total), style = style, color = colors.text)
        Text(text = " · ${countOf(day.count, "purchase")}", style = style, color = colors.text)
    }
}

/** What the calendar needs, worked out from a history: the weeks to draw, their range and the shading scale. */
private class CalendarLayout(
    val weeks: List<List<LocalDate>>,
    val dayByDate: Map<LocalDate, StreakDay>,
    val firstDate: LocalDate,
    val lastDate: LocalDate,
    val scaleMax: Double,
)

/** Picks the newest [MOST_WEEKS_SHOWN] weeks of the history and the spending that gets the darkest shade. */
private fun calendarLayout(history: StreakHistory, today: LocalDate): CalendarLayout {
    val firstDay = history.days.first().date
    val newestDay = history.days.last().date
    val lastDate = if (newestDay < today) newestDay else today

    val weeks = weeksCovering(firstDay, lastDate).takeLast(MOST_WEEKS_SHOWN)
    val weekStart = weeks.first().first()
    val firstDate = if (weekStart > firstDay) weekStart else firstDay
    val scaleMax = busiestSpendingTotal(history.days.filter { day -> day.date >= firstDate })

    return CalendarLayout(weeks, history.days.associateBy { day -> day.date }, firstDate, lastDate, scaleMax)
}

/** The key under the calendar: a square and a few words for each of the four kinds of day. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarLegend() {
    val colors = FinTrackTheme.colors
    val entries = listOf(
        DayLook(DayStatus.NO_SPEND, 1) to "No-spend day",
        DayLook(DayStatus.BILLS_ONLY, 1) to "Bills only",
        DayLook(DayStatus.SPENT, 2) to "Spent (darker is more)",
        DayLook(DayStatus.UNKNOWN, 1) to "Not known",
    )

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((look, label) in entries) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Canvas(modifier = Modifier.size(DAY_SIZE)) { drawDaySquare(look, colors, Offset.Zero, size.width) }
                Text(text = label, style = FinTrackTheme.type.caption, color = colors.muted)
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Categories                                                                 */
/* -------------------------------------------------------------------------- */

/** One row per category: its name, when you last spent there and its best run, and the streak you're on. */
@Composable
private fun CategoriesCard(rows: List<CategoryStreak>, chosenCategory: String, onChoose: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "By category", subtitle = "Days since you last spent in each one, longest streak first") {
        for ((index, row) in rows.withIndex()) {
            if (index > 0) RowDivider()

            val lastSpentDate = row.lastSpentDate
            val lastOn = if (lastSpentDate != null) "Last on ${formatShortDate(lastSpentDate)}" else "No purchases yet"
            val isChosen = row.category == chosenCategory

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(Shapes.inner)
                    .background(if (isChosen) colors.accentTint else Color.Transparent)
                    .pressable(onClick = { onChoose(row.category) })
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(colors.paletteColor(groupPaletteSlot(row.group))),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = row.category, style = type.rowTitle, color = colors.text)
                    Text(text = "$lastOn · best ${countOf(row.best.length, "day")}", style = type.secondary, color = colors.faint)
                }
                Text(text = countOf(row.current.length, "day"), style = type.body, color = colors.text)
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/* Notes                                                                      */
/* -------------------------------------------------------------------------- */

/** What counts, and, when the card is what limits the count, where the screenshots stop. */
private fun notesText(history: StreakHistory): String {
    val whatCounts = "A no-spend day is a finished day with no purchases. Refunds, transfers, tuition and bills that charge on their own don’t break a streak."
    val unknownDays = "A day the app can’t be sure about, such as today, is shown hatched and isn’t counted either way."
    val cardNote = if (history.limitedBy == KnownLimit.CARD) {
        " Counted through ${formatShortDate(history.knownThrough)}, where your card screenshots stop. Upload newer ones and this catches up."
    } else {
        ""
    }
    return "$whatCounts $unknownDays$cardNote"
}

/* -------------------------------------------------------------------------- */
/* The card on Insights                                                       */
/* -------------------------------------------------------------------------- */

/**
 * "a" or "an" for the number that follows it, by how the number is said: an 8-day, an 11-day, an 18-day,
 * an 80-day to an 89-day (and an 800-day to an 899-day), but a 3-day.
 */
private fun aOrAn(number: Int): String {
    val soundsLikeVowel = number == 8 || number == 11 || number == 18 || number in 80..89 || number in 800..899
    return if (soundsLikeVowel) "an" else "a"
}

/**
 * A short card for Insights: one sentence about the streak and a link to the full page. It shows
 * nothing when there is no history yet. Mirrors streaksInsightCardHtml.
 */
@Composable
fun StreaksInsightCard(page: PageContext) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val today = page.today

    val history = remember(page.database, today) { streakHistory(page.database, today) }
    if (history.days.isEmpty()) return

    val current = history.current.length
    val best = history.best.length
    val lastStreakDay = lastStreakDayIn(history)
    val sentence = when {
        current > 0 -> {
            val bestWords = if (best > current) ", and your best is ${countOf(best, "day")}" else ", your best yet"
            "You’re on ${aOrAn(current)} $current-day no-spend streak$bestWords."
        }
        lastStreakDay != null -> "No streak right now: your last no-spend day was ${formatShortDate(lastStreakDay)}, and your best run is ${countOf(best, "day")}."
        else -> "No no-spend days yet. Each finished day without a purchase starts a streak."
    }

    // Say nothing about this month while none of it is known yet.
    val monthNote = if (history.monthCountedThrough != null) {
        "${countOf(history.noSpendThisMonth, "no-spend day")} so far in ${formatMonthName(YearMonth.from(today))}."
    } else {
        ""
    }

    Card(
        title = "No-spend streaks",
        subtitle = "Days in a row without a purchase",
        action = { CardLink(text = "Calendar", onClick = { page.actions.open(Route.Streaks()) }) },
    ) {
        Text(text = sentence, style = type.body, color = colors.text)
        if (monthNote.isNotEmpty()) {
            Text(text = monthNote, style = type.secondary, color = colors.faint, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

/** How many of the latest days the strip on Overview shows as dots. The same as the website's. */
private const val STRIP_DAYS = 14

/**
 * The strip on Overview: the streak in a few words, the last two weeks as dots, and the best run.
 * The whole card opens the streaks page. Nothing when there is no history yet. Mirrors streakStripHtml
 * in public/js/views/streaks.js.
 */
@Composable
fun StreakStrip(page: PageContext) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val today = page.today

    val history = remember(page.database, today) { streakHistory(page.database, today) }
    if (history.days.isEmpty()) return

    val current = history.current.length
    val title = if (current > 0) "$current-day no-spend streak" else "No streak right now"
    val underTitle = if (current > 0) {
        null
    } else {
        lastStreakDayIn(history)?.let { lastDay -> "Your last no-spend day was ${formatShortDate(lastDay)}" } ?: "No no-spend days yet"
    }

    val finePrint = buildList {
        if (history.best.length > 0) add("Best ${history.best.length}")
        // Say nothing about this month while none of it is known yet.
        if (history.monthCountedThrough != null) add("${countOf(history.noSpendThisMonth, "no-spend day")} in ${formatMonthName(YearMonth.from(today))}")
    }.joinToString(" · ")

    val scaleMax = busiestSpendingTotal(history.days)
    val latestDays = history.days.takeLast(STRIP_DAYS)

    Card(onClick = { page.actions.open(Route.Streaks()) }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(FinTrackIcons.Flame, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
            Column {
                Text(text = title, style = type.rowTitle, color = colors.text)
                if (underTitle != null) Text(text = underTitle, style = type.caption, color = colors.faint)
            }
        }
        // The last two weeks, oldest first: the same colours as the calendar on the streaks page.
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .height(14.dp),
        ) {
            val gap = 4.dp.toPx()
            val side = minOf(size.height, (size.width - gap * (STRIP_DAYS - 1)) / STRIP_DAYS)
            latestDays.forEachIndexed { index, day ->
                val look = DayLook(day.status, if (day.status == DayStatus.SPENT) spentLevel(day.total, scaleMax) else 0)
                drawDaySquare(look, colors, Offset(index * (side + gap), 0f), side)
            }
        }
        if (finePrint.isNotEmpty()) {
            Text(text = finePrint, style = type.caption, color = colors.faint, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
