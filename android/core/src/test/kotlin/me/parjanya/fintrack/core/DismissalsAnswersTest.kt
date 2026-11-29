// Checks the dismissed items (finance/Dismissals.kt) against what the website's ui/dismissals.js answers
// (web-answers/dismissals.json): which items count as dismissed for several lists of dismissed entries
// (including odd ones), the items still active, and the entries that "mark as fine" adds.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.finance.activeAnomalies
import me.parjanya.fintrack.core.finance.dismissalChecker
import me.parjanya.fintrack.core.finance.dismissedIds
import me.parjanya.fintrack.core.finance.entriesToDismiss
import me.parjanya.fintrack.core.finance.findAnomalies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DismissalsAnswersTest {
    private val web = WebAnswers.load("dismissals.json")
    private val databases = web.list("databases").objects()

    @Test
    fun `items count as dismissed the same way for every list of entries`() {
        assertTrue("the answers should hold many databases", databases.size > 70)

        for (entry in databases) {
            val database = databaseOfDataset(entry)
            for (list in entry.list("lists").objects()) {
                val dismissed = list.list("dismissed").texts()
                val label = "${entry.text("name")} with $dismissed"
                assertEquals("$label: dismissedIds", list.list("ids").texts(), dismissedIds(dismissed).toList())

                val isDismissed = dismissalChecker(dismissed)
                for (run in list.list("runs").objects()) {
                    val today = LocalDate.parse(run.text("today"))
                    val where = "$label on $today"
                    val items = findAnomalies(database, today)
                    assertEquals("$where: flags", run.list("flags").texts().map { it == "true" }, items.map { isDismissed(it) })
                    assertEquals("$where: active", run.list("active").texts(), activeAnomalies(database, dismissed, today).map { it.id })
                    assertEquals("$where: active in 7 days", run.list("activeLast7").texts(), activeAnomalies(database, dismissed, today, 7).map { it.id })
                }
            }
        }
    }

    @Test
    fun `marking an item as fine adds the same entries`() {
        var checked = 0
        for (entry in databases) {
            val database = databaseOfDataset(entry)
            val today = LocalDate.parse(entry.text("today"))
            for (mark in entry.list("marks").objects()) {
                val id = mark.text("id")
                assertEquals("${entry.text("name")}: entries for \"$id\"", mark.list("entries").texts(), entriesToDismiss(id, database, today))
                checked++
            }
        }
        assertTrue("many items were marked", checked > 150)
    }

    @Test
    fun `dismissing something hides it, and a later item about the same purchases too`() {
        // In the made-up "category running high" history, the October surge covers the Ticket Hub purchase, which
        // shows up as an item of its own once October is over. Dismissing the surge hides that one too.
        val history = databases.first { it.text("name") == "a category running high" }
        val database = databaseOfDataset(history)
        val october = LocalDate.parse("2026-10-16")
        val november = LocalDate.parse("2026-11-03")

        val surgeId = "surge:2026-10:Entertainment"
        val entries = entriesToDismiss(surgeId, database, october)
        assertTrue(entries.size > 1)

        val ticketHubPurchase = "large:sg-036"
        val before = findAnomalies(database, november).map { it.id }
        assertTrue("the purchase is an item of its own in November", ticketHubPurchase in before)

        val after = activeAnomalies(database, entries, november).map { it.id }
        assertTrue("and hidden once the surge is dismissed", ticketHubPurchase !in after)
    }
}
