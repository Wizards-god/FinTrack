// When you spend: a calendar of every day shaded by spending, an average for each day of the week, and
// a grid of weekday by time of day. The same as the website's "When you spend" card
// (whenYouSpendCard in public/js/views/insights.js), as a page of its own.
//
// The calendar is drawn in CalendarHeatmap.kt and the grid in TimeOfDayGrid.kt.

package me.parjanya.fintrack.ui.screens.patterns

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.WeekdaySpending
import me.parjanya.fintrack.core.finance.dailySpending
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.spendingByWeekday
import me.parjanya.fintrack.core.finance.spendingByWeekdayAndTime
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.navigation.ExportBarAction
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.LocalDate

/** The weekday and time-of-day patterns look at the last 90 days (the website's RECENT_DAYS). */
private const val RECENT_DAYS = 90

/** The calendar shows about four months of days (the website's CALENDAR_WEEKS). */
private const val CALENDAR_WEEKS = 16

/** The weekday names the core code gives short, in full. */
private val WEEKDAY_FULL_NAMES = mapOf(
    "Mon" to "Monday",
    "Tue" to "Tuesday",
    "Wed" to "Wednesday",
    "Thu" to "Thursday",
    "Fri" to "Friday",
    "Sat" to "Saturday",
    "Sun" to "Sunday",
)

/** The days the "recent" cards look at, and how to describe them in words. */
private class RecentDays(
    val from: LocalDate,
    val to: LocalDate,
) {
    /** True when the history is long enough for the full 90 days. */
    private val isFullWindow: Boolean = from == to.minusDays((RECENT_DAYS - 1).toLong())

    /** "Last 90 days", or "Since Jul 20" when the history doesn't reach back that far. */
    val label: String = if (isFullWindow) "Last $RECENT_DAYS days" else "Since ${formatShortDate(from)}"

    /** "over the last 90 days", or "since Jul 20", to finish a sentence. */
    val phrase: String = if (isFullWindow) "over the last $RECENT_DAYS days" else "since ${formatShortDate(from)}"
}

/** The later of two dates. */
private fun laterOf(first: LocalDate, second: LocalDate): LocalDate = if (first >= second) first else second

@Composable
fun PatternsScreen(page: PageContext) {
    val database = page.database
    val today = page.today

    // Days before the first transaction aren't quiet days, they're days with no data, so every window
    // starts no earlier than the first transaction.
    val firstDate = remember(database) { firstTransactionDate(database) ?: today }

    val calendarFrom = remember(firstDate, today) { laterOf(today.minusDays((CALENDAR_WEEKS * 7 - 1).toLong()), firstDate) }
    val calendarDays = remember(database, today, calendarFrom) { dailySpending(database, today, from = calendarFrom, to = today) }

    val recent = remember(firstDate, today) { RecentDays(from = laterOf(today.minusDays((RECENT_DAYS - 1).toLong()), firstDate), to = today) }
    val recentTransactions = remember(database, recent) {
        database.transactions.filter { transaction -> transaction.date >= recent.from && transaction.date <= recent.to }
    }
    val weekdays = remember(database, recentTransactions, recent) {
        spendingByWeekday(database, recentTransactions, from = recent.from, to = recent.to)
    }
    val weekdayAndTime = remember(database, recentTransactions) { spendingByWeekdayAndTime(database, recentTransactions) }

    val hasAnySpending = calendarDays.any { day -> day.total > 0 }

    FinTrackScreen(
        title = "When you spend",
        subtitle = "Day by day, by day of the week and by time of day · darker means more spent",
        onBack = page.actions.goBack, actions = { ExportBarAction(page) },
    ) {
        if (!hasAnySpending) {
            item(key = "empty") {
                Card {
                    EmptyState(title = "No spending yet", message = "Patterns show up here once there’s some history.")
                }
            }
            return@FinTrackScreen
        }

        item(key = "calendar") {
            Card(title = "Day by day", subtitle = "The last $CALENDAR_WEEKS weeks") {
                CalendarHeatmap(days = calendarDays, today = today, onOpenDay = { day -> page.actions.open(Route.Activity(query = "q=on:$day")) })
            }
        }
        item(key = "weekdays") {
            Card(title = "By day of the week", subtitle = "What an average Monday, Tuesday… came to ${recent.phrase}") {
                WeekdayBars(weekdays)
            }
        }
        item(key = "time-of-day") {
            Card(title = "By time of day", subtitle = "Card purchases ${recent.phrase}") {
                TimeOfDayGrid(weekdayAndTime)
            }
        }
    }
}

/** One bar per day of the week: what an average one of those days came to. The busiest day fills the track. */
@Composable
private fun WeekdayBars(weekdays: List<WeekdaySpending>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val largest = maxOf(weekdays.maxOfOrNull { weekday -> weekday.averagePerDay } ?: 0.0, 0.01)

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (weekday in weekdays) {
            val barFraction = (weekday.averagePerDay / largest).toFloat().coerceIn(0f, 1f)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = WEEKDAY_FULL_NAMES[weekday.weekday] ?: weekday.weekday,
                    style = type.body,
                    color = colors.muted,
                    maxLines = 1,
                    modifier = Modifier.width(92.dp),
                )

                // The track, with the bar drawn straight onto it.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(Shapes.pill)
                        .drawBehind {
                            drawRect(colors.track)
                            drawRoundRect(
                                color = colors.accent,
                                size = Size(size.width * barFraction, size.height),
                                cornerRadius = CornerRadius(size.height / 2),
                            )
                        },
                )

                AmountText(
                    text = formatMoney(weekday.averagePerDay),
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(76.dp),
                )
            }
        }
    }
}
