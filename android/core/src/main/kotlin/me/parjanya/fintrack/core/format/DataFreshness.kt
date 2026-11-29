// The small "as of Tue" line on the home-screen widgets: when the nightly sync last wrote the data, and
// whether that is late enough to be worth a glance. It turns amber (isLate) under the same rule as the
// late-sync notice (Banners.kt): 27 hours or more, and the notice not hidden with "Nothing new, hide for
// a day". The words are the app's own; the website has no widgets.

package me.parjanya.fintrack.core.format

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A sync that ran today reads as its time ("2:55 am"), since "today" alone would say nothing. */
private val TIME_TODAY = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/** An earlier day this week reads as its name ("Tue"). */
private val DAY_NAME = DateTimeFormatter.ofPattern("EEE", Locale.US)

/** Past this many days back a day name would be ambiguous ("Tue" could be last week's), so the date is written. */
private const val LONGEST_AGO_AS_A_DAY_NAME = 6L

/**
 * @param text "as of 2:55 am", "as of Tue" or "as of Nov 17"
 * @param isLate the data is old enough that the late-sync notice would show (and it isn't hidden)
 */
data class DataFreshness(val text: String, val isLate: Boolean)

/**
 * The "as of" line for data last written at [lastSyncAt] (meta.updated), or null when that isn't a readable time.
 *
 * @param zone the time zone the day and time are worked out in (the phone's)
 */
fun dataFreshness(
    lastSyncAt: String,
    now: Instant,
    lateNoticeHiding: LateNoticeHiding?,
    zone: ZoneId = ZoneId.systemDefault(),
): DataFreshness? {
    val lastSync = parseTimestamp(lastSyncAt, zone)?.atZone(zone) ?: return null
    val today = now.atZone(zone).toLocalDate()
    val syncDay = lastSync.toLocalDate()

    val moment = when {
        syncDay == today -> TIME_TODAY.format(lastSync).lowercase(Locale.US)
        syncDay.isAfter(today.minusDays(LONGEST_AGO_AS_A_DAY_NAME)) -> DAY_NAME.format(lastSync)
        else -> formatShortDate(syncDay)
    }

    val isLate = syncIsLate(lastSyncAt, now) && !lateSyncNoticeIsHidden(lateNoticeHiding, lastSyncAt, now)
    return DataFreshness(text = "as of $moment", isLate = isLate)
}
