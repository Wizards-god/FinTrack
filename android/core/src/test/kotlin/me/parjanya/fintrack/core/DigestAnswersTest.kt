// Checks the weekly digest (finance/Digest.kt) against what the website's own code answers
// (web-answers/digest.json): its numbers, headline and sentences for the demo on every day, for the
// patterns, budgets and recurring databases, and for small made-up weeks. The dismissed items are hidden
// with the Kotlin dismissalChecker, so that is checked here too.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.finance.WeeklyDigest
import me.parjanya.fintrack.core.finance.dismissalChecker
import me.parjanya.fintrack.core.finance.weeklyDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DigestAnswersTest {
    private val web = WebAnswers.load("digest.json")

    @Test
    fun `every database gives the same weekly digest on every day`() {
        val databases = web.list("databases").objects()
        assertTrue("the answers should hold many databases", databases.size > 90)

        for (entry in databases) {
            val database = databaseOfDataset(entry)
            for (run in entry.list("runs").objects()) {
                val today = LocalDate.parse(run.text("today"))
                val label = "${entry.text("name")} on $today"
                assertDigest(label, run.obj("digest"), weeklyDigest(database, today))

                for (dismissedRun in run.list("dismissedRuns").objects()) {
                    val dismissed = dismissedRun.list("dismissed").texts()
                    val digest = weeklyDigest(database, today, dismissalChecker(dismissed))
                    assertDigest("$label with $dismissed dismissed", dismissedRun.obj("digest"), digest)
                }
            }
        }
    }

    @Test
    fun `the answers reach every headline and every kind of sentence`() {
        val digests = web.list("databases").objects()
            .flatMap { entry -> entry.list("runs").objects() }
            .map { run -> run.obj("digest") }
        val headlines = digests.map { it.text("headline") }
        val lines = digests.flatMap { it.list("lines").texts() }

        assertTrue(headlines.any { it == "No purchases this week." })
        assertTrue(headlines.any { it == "No regular purchases this week." })
        assertTrue(headlines.any { it.endsWith("about the same as usual.") })
        assertTrue(headlines.any { it.endsWith("% less than usual.") })
        assertTrue(headlines.any { it.endsWith("% more than usual.") })
        assertTrue(headlines.any { it.endsWith("× a usual week.") })
        assertTrue(headlines.any { it.endsWith(" this week.") })
        assertTrue(lines.any { it.startsWith("Top spending: ") })
        assertTrue(lines.any { it.startsWith("Biggest purchase: ") })
        assertTrue(lines.any { it.startsWith("Plus ") && it.endsWith(" one-time, not counted.") })
        assertTrue(lines.any { it.startsWith("Coming up: ") && it.contains(" due ") })
        assertTrue(lines.any { it.startsWith("Coming up: ") && it.contains(" more charge") })
        assertTrue(lines.any { it.endsWith(" to look at on the Insights page.") })
        assertTrue(lines.any { it == "Nothing looks unusual." })
        assertTrue(lines.any { it == "No recurring charges due in the next 7 days." })
        assertTrue(digests.any { it["usualWeek"].toString() == "null" })
        assertTrue(digests.any { it.whole("purchaseCount") == 0 })
    }
}
