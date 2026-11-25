// Unusual-activity items you've looked at and marked as fine. Their ids are remembered with your other
// settings (AppSettings.dismissed, saved in Drive), so a dismissed item stays hidden after reloads and
// syncs, on every device (the ids never change; see Anomalies.kt).
// The pure logic of public/js/ui/dismissals.js: nothing here reads or writes settings. The list of
// dismissed entries is passed in, and the entries to add are handed back for the caller to save.
//
// The purchases an item was about are remembered with it. The same purchase can come back as a
// different item: "Entertainment running high" in October covers the $85 at Ticket Hub, and once
// October is over that same purchase shows up as "Unusually large" on its own. Having looked at the
// first, you've looked at the second, so it stays hidden too.
//
// Stored as one list of strings: an item's id ("surge:2026-10:Entertainment"), and for each purchase it
// covered, that id and the purchase's id joined by COVERS ("surge:2026-10:Entertainment|demo-0112").

package me.parjanya.fintrack.core.finance

import me.parjanya.fintrack.core.data.Database
import java.time.LocalDate

/** Joins an item's id and the id of a purchase it covered. Never appears in an item id or a transaction id. */
const val COVERS = "|"

/** The ids of every item you've dismissed, as a set (the entries that don't mention a covered purchase). */
fun dismissedIds(dismissed: List<String>): Set<String> {
    val ids = LinkedHashSet<String>()
    for (entry in dismissed) {
        if (!entry.contains(COVERS)) ids.add(entry)
    }
    return ids
}

/**
 * A test for whether an item counts as dismissed: (anomaly) → true or false. Either you dismissed this
 * very item, or every purchase it's about was covered by an item you dismissed (see the top of the file).
 *
 * @param dismissed the dismissed list from the settings (AppSettings.dismissed)
 */
fun dismissalChecker(dismissed: List<String>): (Anomaly) -> Boolean {
    val ids = dismissedIds(dismissed)
    val coveredPurchases = HashSet<String>()
    for (entry in dismissed) {
        if (entry.contains(COVERS)) coveredPurchases.add(entry.split(COVERS)[1])
    }

    return { anomaly ->
        ids.contains(anomaly.id) ||
            (anomaly.transactionIds.isNotEmpty() && anomaly.transactionIds.all { transactionId -> coveredPurchases.contains(transactionId) })
    }
}

/**
 * The entries to add to the dismissed list to hide one item from now on, along with any later item about
 * the same purchases: the item's id, then its id joined to each purchase it covered. The caller saves them
 * (the website does that with changeSettings({ type: 'dismiss', entries })).
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 */
fun entriesToDismiss(id: String, database: Database, today: LocalDate): List<String> {
    val anomaly = findAnomalies(database, today).firstOrNull { item -> item.id == id }
    val entries = mutableListOf(id)
    if (anomaly != null) {
        for (transactionId in anomaly.transactionIds) entries.add("$id$COVERS$transactionId")
    }
    return entries
}

/**
 * findAnomalies without the items you've dismissed.
 *
 * @param today the day the numbers are worked out for; callers pass referenceDate(database, realToday)
 * @param dismissed the dismissed list from the settings (AppSettings.dismissed)
 */
fun activeAnomalies(
    database: Database,
    dismissed: List<String>,
    today: LocalDate,
    lookbackDays: Int = UNUSUAL_WINDOW_DAYS,
): List<Anomaly> {
    val isDismissed = dismissalChecker(dismissed)
    return findAnomalies(database, today, lookbackDays).filter { anomaly -> !isDismissed(anomaly) }
}
