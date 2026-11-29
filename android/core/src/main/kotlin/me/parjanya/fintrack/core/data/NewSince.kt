// Which transactions are new: "12 new since you last looked" on Overview (with a New pill on each of them),
// and "6 new since last night" when a sync lands while the app is open.
//
// Transactions carry no "added at" time, so new means an id that's in the data now and wasn't in the data
// before. Two different befores:
//   - since you last looked: the ids that were loaded the last time the app left the screen (the app keeps
//     them in a small file, data/SeenTransactions.kt);
//   - from a sync: the ids that were on screen just before the sync landed.
// Only the deciding and the words are here; the app keeps the file and draws the marks.

package me.parjanya.fintrack.core.data

import me.parjanya.fintrack.core.format.parseTimestamp
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

/**
 * Coming back to the app within this long keeps the New marks as they were, so stepping out to Google's
 * consent screen, a receipt in Drive or the share sheet and straight back doesn't clear them. The same
 * minute "Lock FinTrack" allows (security/AppLock.kt).
 */
const val KEEP_NEW_MARKS_FOR_MS = 60_000L

/** "Last night" runs from this hour yesterday... */
private val NIGHT_STARTS = LocalTime.of(18, 0)

/** ...to this hour today. The nightly run finishes around 1 am. */
private val NIGHT_ENDS = LocalTime.of(6, 0)

/**
 * The transactions that were loaded when the app last left the screen.
 *
 * @param source which data they were seen in: ids from the demo say nothing about your own data
 * @param ids every transaction id that was loaded
 */
data class SeenTransactions(val source: DataSource, val ids: Set<String>)

/**
 * The ids in [currentIds] that weren't there when you last looked. Nothing is new when nothing has been
 * seen yet (the first run) or what was seen came from other data (the demo, then Drive): those only start
 * the baseline.
 */
fun transactionIdsNewSince(seen: SeenTransactions?, source: DataSource, currentIds: Collection<String>): Set<String> {
    if (seen == null || seen.source != source) return emptySet()
    return currentIds.filterTo(LinkedHashSet()) { id -> id !in seen.ids }
}

/** True when [seen] can't be compared with data from [source], so the data on screen becomes the new baseline. */
fun needsNewBaseline(seen: SeenTransactions?, source: DataSource): Boolean = seen == null || seen.source != source

/**
 * True when coming back after [awayMs] milliseconds should clear the New marks (leaving the app saved what
 * was on screen as seen). A short step out and back keeps them.
 */
fun newMarksClearOnReturn(awayMs: Long): Boolean = awayMs >= KEEP_NEW_MARKS_FOR_MS

/** "12 new since you last looked", "1 new since you last looked"; empty when there is nothing new. */
fun newSinceYouLastLookedText(count: Int): String {
    if (count <= 0) return ""
    return "$count new since you last looked"
}

/**
 * The ids a sync brought: in the new data, not in the data on screen before it. Empty when nothing was on
 * screen before (the first download after signing in is not news, it's everything).
 */
fun idsBroughtBySync(idsBefore: Collection<String>?, idsAfter: Collection<String>): Set<String> {
    if (idsBefore == null) return emptySet()
    val before = idsBefore.toHashSet()
    return idsAfter.filterTo(LinkedHashSet()) { id -> id !in before }
}

/**
 * The line shown when a sync lands with new transactions: "6 new since last night" when the nightly run
 * wrote the data last night (between 6 pm yesterday and 6 am today, on this phone's clock), otherwise
 * "6 new from the latest sync". Empty when there is nothing new.
 *
 * @param lastSyncAt when the nightly run wrote the data (meta.json's updated, Database.lastSyncAt)
 * @param now the moment it landed
 * @param zone this phone's time zone
 */
fun syncBroughtNewText(count: Int, lastSyncAt: String, now: Instant, zone: ZoneId): String {
    if (count <= 0) return ""
    return if (wasWrittenLastNight(lastSyncAt, now, zone)) "$count new since last night" else "$count new from the latest sync"
}

/** True when [lastSyncAt] falls between 6 pm yesterday and 6 am today in [zone], and not after [now]. */
fun wasWrittenLastNight(lastSyncAt: String, now: Instant, zone: ZoneId): Boolean {
    val written = parseTimestamp(lastSyncAt, zone) ?: return false
    if (written.isAfter(now)) return false
    val today = now.atZone(zone).toLocalDate()
    val nightStart = today.minusDays(1).atTime(NIGHT_STARTS).atZone(zone).toInstant()
    val nightEnd = today.atTime(NIGHT_ENDS).atZone(zone).toInstant()
    return !written.isBefore(nightStart) && written.isBefore(nightEnd)
}
