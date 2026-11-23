// How dates and times turn into the text you see on screen.
// The same as the date half of public/js/core/format.js.
//
// The database stores plain calendar days ("2026-10-16", Central time) and the app keeps them as
// LocalDate, which has no time zone to get wrong. Everything is written the American way, like the
// website: "Oct 16", "1:39 pm".

package me.parjanya.fintrack.core.format

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.roundToLong

private val LOCALE = Locale.US

private val MONTH_AND_YEAR = DateTimeFormatter.ofPattern("MMMM yyyy", LOCALE)
private val MONTH_NAME = DateTimeFormatter.ofPattern("MMMM", LOCALE)
private val SHORT_MONTH_NAME = DateTimeFormatter.ofPattern("MMM", LOCALE)
private val DAY_HEADING = DateTimeFormatter.ofPattern("EEE, MMM d", LOCALE)
private val SHORT_DATE = DateTimeFormatter.ofPattern("MMM d", LOCALE)
private val DATE_WITH_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", LOCALE)
private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", LOCALE)
private val DATE_AND_TIME = DateTimeFormatter.ofPattern("MMM d, h:mm a", LOCALE)

/* -------------------------------------------------------------------------- */
/* Months                                                                     */
/* -------------------------------------------------------------------------- */

/** October 2026 → "October 2026" */
fun formatMonthAndYear(month: YearMonth): String = month.format(MONTH_AND_YEAR)

/** October 2026 → "October" */
fun formatMonthName(month: YearMonth): String = month.format(MONTH_NAME)

/** October 2026 → "Oct" */
fun formatShortMonthName(month: YearMonth): String = month.format(SHORT_MONTH_NAME)

/* -------------------------------------------------------------------------- */
/* Days                                                                       */
/* -------------------------------------------------------------------------- */

/** Heading for a day in a list: "Today", "Yesterday", or "Fri, Oct 16". */
fun formatDayHeading(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(DAY_HEADING)
}

/** "Oct 16" */
fun formatShortDate(date: LocalDate): String = date.format(SHORT_DATE)

/** "Oct 31, 2026" */
fun formatDateWithYear(date: LocalDate): String = date.format(DATE_WITH_YEAR)

/** "Sep 1 – Oct 15, 2026"; the year shows on both ends only when they differ ("Dec 1, 2025 – Jan 15, 2026"). */
fun formatDateRange(from: LocalDate, to: LocalDate): String {
    if (from == to) return formatDateWithYear(from)
    val start = if (from.year == to.year) formatShortDate(from) else formatDateWithYear(from)
    return "$start – ${formatDateWithYear(to)}"
}

/** "Friday, October 16, 2026" */
fun formatLongDate(date: LocalDate): String = date.format(LONG_DATE)

/* -------------------------------------------------------------------------- */
/* Times and moments                                                          */
/* -------------------------------------------------------------------------- */

/** 13:39 → "1:39 pm" */
fun formatClockTime(time: LocalTime?): String {
    if (time == null) return ""
    val hourOnTwelveHourClock = ((time.hour + 11) % 12) + 1
    val minutes = time.minute.toString().padStart(2, '0')
    return "$hourOnTwelveHourClock:$minutes ${if (time.hour < 12) "am" else "pm"}"
}

/**
 * Reads the timestamps the database uses into a moment in time, or null when the text isn't one.
 * It understands "2026-10-16T02:55:00-05:00" and "2026-10-16T08:01:22Z" (which say where they are),
 * and "2026-10-16T08:00" (which doesn't, so it's read as this phone's local time).
 */
fun parseTimestamp(value: String, zone: ZoneId = ZoneId.systemDefault()): Instant? {
    if (value.isEmpty()) return null
    try {
        return OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        // Not a timestamp with an offset. Try the next shape.
    }
    try {
        return LocalDateTime.parse(value).atZone(zone).toInstant()
    } catch (_: DateTimeParseException) {
        return null
    }
}

/**
 * A moment for "as of" labels. A bare day ("2026-10-16") becomes "Oct 16";
 * a full timestamp becomes "Oct 15, 10:08 PM" in this phone's time zone.
 */
fun formatTimestamp(value: String, zone: ZoneId = ZoneId.systemDefault()): String {
    if (value.isEmpty()) return ""

    val isBareDay = value.length <= 10
    if (isBareDay) {
        return try {
            formatShortDate(LocalDate.parse(value))
        } catch (_: DateTimeParseException) {
            value
        }
    }

    val moment = parseTimestamp(value, zone) ?: return value
    return moment.atZone(zone).format(DATE_AND_TIME)
}

/** "just now", "12 min ago", "3 h ago", "yesterday", "5 days ago". */
fun formatTimeAgo(timestamp: String, now: Instant): String {
    val moment = parseTimestamp(timestamp) ?: return "never"

    val secondsAgo = Duration.between(moment, now).seconds.toDouble()
    if (secondsAgo < 90) return "just now"
    if (secondsAgo < 3600) return "${(secondsAgo / 60).roundToLong()} min ago"
    if (secondsAgo < 86400) return "${(secondsAgo / 3600).roundToLong()} h ago"

    val daysAgo = (secondsAgo / 86400).roundToLong()
    return if (daysAgo == 1L) "yesterday" else "$daysAgo days ago"
}
