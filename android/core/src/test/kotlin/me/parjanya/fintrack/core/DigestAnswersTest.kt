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

    /** Checks everything the website answered for one week. */
    private fun assertDigest(label: String, expected: JsonObject, actual: WeeklyDigest) {
        assertEquals("$label from", expected.text("from"), actual.from.toString())
        assertEquals("$label to", expected.text("to"), actual.to.toString())
        assertAmount("$label spent", expected.number("spent"), actual.spent)
        assertAmount("$label oneTime", expected.number("oneTime"), actual.oneTime)
        assertEquals("$label purchaseCount", expected.whole("purchaseCount"), actual.purchaseCount)

        val expectedUsualWeek = expected.numberOrNull("usualWeek")
        if (expectedUsualWeek == null) assertNull("$label usualWeek", actual.usualWeek)
        else assertAmount("$label usualWeek", expectedUsualWeek, actual.usualWeek ?: Double.NaN)

        val expectedChange = expected.numberOrNull("changePercent")
        assertEquals("$label changePercent", expectedChange?.toInt(), actual.changePercent)

        val expectedTop = expected.list("topCategories").objects()
        assertEquals("$label top categories", expectedTop.map { it.text("category") }, actual.topCategories.map { it.category })
        for ((index, top) in expectedTop.withIndex()) {
            assertEquals("$label top group", top.text("group"), actual.topCategories[index].group)
            assertAmount("$label top amount", top.number("amount"), actual.topCategories[index].amount)
        }

        assertEquals("$label biggestPurchase", expected.textOrNull("biggestPurchase"), actual.biggestPurchase?.id)

        val expectedUpcoming = expected.list("upcoming").objects()
        assertEquals("$label upcoming", expectedUpcoming.map { it.text("key") }, actual.upcoming.map { it.charge.key })
        for ((index, item) in expectedUpcoming.withIndex()) {
            val charge = actual.upcoming[index]
            assertEquals("$label upcoming merchant", item.text("merchant"), charge.charge.merchant)
            assertAmount("$label upcoming latestAmount", item.number("latestAmount"), charge.charge.latestAmount)
            assertEquals("$label upcoming nextDate", item.text("nextDate"), charge.charge.nextDate.toString())
            assertEquals("$label upcoming daysUntil", item.whole("daysUntil"), charge.daysUntil)
        }

        anomaliesAssertItems("$label anomalies", expected.list("anomalies"), actual.anomalies)
        assertEquals("$label headline", expected.text("headline"), actual.headline)
        assertEquals("$label lines", expected.list("lines").texts(), actual.lines)
    }
}
