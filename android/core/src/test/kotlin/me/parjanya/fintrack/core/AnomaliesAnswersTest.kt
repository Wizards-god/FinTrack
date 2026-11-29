// Checks the unusual activity (finance/Anomalies.kt) against what the website's own code answers
// (web-answers/anomalies.json): for the demo on every day of its history, for the patterns, budgets and
// recurring databases, and for small made-up histories that reach each rule (a purchase far above the
// merchant's usual, doubled charges with and without times, a category running high, ids that sort tricky...).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.finance.Anomaly
import me.parjanya.fintrack.core.finance.AnomalyType
import me.parjanya.fintrack.core.finance.UNUSUAL_WINDOW_DAYS
import me.parjanya.fintrack.core.finance.compareIdsLikeTheWebsite
import me.parjanya.fintrack.core.finance.findAnomalies
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Checks a list of unusual items against the website's, field by field and in the same order. */
fun anomaliesAssertItems(label: String, expected: JsonArray, actual: List<Anomaly>) {
    val expectedItems = expected.objects()
    assertEquals("$label: ids in order", expectedItems.map { it.text("id") }, actual.map { it.id })
    for ((index, expectedItem) in expectedItems.withIndex()) {
        val item = actual[index]
        val what = "$label / ${item.id}"
        assertEquals("$what type", expectedItem.text("type"), item.type.wireName)
        assertEquals("$what title", expectedItem.text("title"), item.title)
        assertEquals("$what message", expectedItem.text("message"), item.message)
        assertEquals("$what date", expectedItem.text("date"), item.date.toString())
        assertAmount("$what amount", expectedItem.number("amount"), item.amount)
        assertEquals("$what category", expectedItem.text("category"), item.category)
        assertEquals("$what transactionIds", expectedItem.list("transactionIds").texts(), item.transactionIds)
    }
}

class AnomaliesAnswersTest {
    private val web = WebAnswers.load("anomalies.json")

    @Test
    fun `the look-back window is the website's`() {
        assertEquals(web.whole("unusualWindowDays"), UNUSUAL_WINDOW_DAYS)
    }

    @Test
    fun `ids are put in order the way localeCompare does`() {
        val ordering = web.obj("ordering")
        val texts = ordering.list("texts").texts()
        assertTrue("many texts", texts.size >= 500)

        assertEquals("sorted like localeCompare", ordering.list("sorted").texts(), texts.sortedWith(::compareIdsLikeTheWebsite))

        val signs = ordering.list("signs").objects()
        assertTrue("many pairs", signs.size >= 6000)
        for (pair in signs) {
            val a = pair.text("a")
            val b = pair.text("b")
            val sign = Integer.signum(compareIdsLikeTheWebsite(a, b))
            assertEquals("compare(\"$a\", \"$b\")", pair.whole("sign"), sign)
        }
    }

    @Test
    fun `every database gives the same unusual items on every day and window`() {
        val databases = web.list("databases").objects()
        assertTrue("the answers should hold many databases", databases.size > 70)

        for (entry in databases) {
            val database = databaseOfDataset(entry)
            for (run in entry.list("runs").objects()) {
                val today = LocalDate.parse(run.text("today"))
                for (lookback in run.list("lookbacks").objects()) {
                    val lookbackDays = lookback.numberOrNull("lookbackDays")?.toInt()
                    val label = "${entry.text("name")} on $today, window ${lookbackDays ?: "default"}"
                    val found = if (lookbackDays == null) findAnomalies(database, today) else findAnomalies(database, today, lookbackDays)
                    anomaliesAssertItems(label, lookback.list("items"), found)
                }
            }
        }
    }

    @Test
    fun `the answers reach every kind of item, sentence and branch`() {
        val items = allItems()
        assertTrue(items.any { it.text("type") == AnomalyType.LARGE.wireName })
        assertTrue(items.any { it.text("type") == AnomalyType.DUPLICATE.wireName })
        assertTrue(items.any { it.text("type") == AnomalyType.SURGE.wireName })

        val messages = items.map { it.text("message") }
        assertTrue("a large purchase against the merchant", messages.any { it.contains("you usually spend there.") })
        assertTrue("a large purchase against the category", messages.any { it.contains("your usual ") })
        assertTrue("minutes apart", messages.any { it.contains(" minutes apart") })
        assertTrue("one minute", messages.any { it.contains("1 minute apart") })
        assertTrue("same minute", messages.any { it.contains("at the same minute") })
        assertTrue("hours apart", messages.any { it.contains(" hours apart") })
        assertTrue("one hour", messages.any { it.contains("1 hour apart") })
        assertTrue("two dates", messages.any { it.contains(" and ") && it.startsWith("Two ") })
        assertTrue("a surge by a day", messages.any { it.contains("you usually spend by day ") })
        assertTrue("a surge over a whole month", messages.any { it.contains("in a whole month.") })
        assertTrue("mostly at one place", messages.any { it.contains("(mostly ") })
        assertTrue("all at one place", messages.any { it.contains("(all at ") })
        assertTrue("regular bills left out", messages.any { it.contains("not counting regular bills") })
        assertTrue("no brackets", messages.any { it.contains(" so far in ") && !it.contains("(") })
    }

    @Test
    fun `nothing is found in an empty database`() {
        val empty = web.list("databases").objects().first { it.text("name") == "no transactions" }
        val database = databaseOfDataset(empty)
        assertTrue(findAnomalies(database, LocalDate.parse("2026-10-16")).isEmpty())
    }

    /** Every item in the answers, over all databases, days and windows. */
    private fun allItems(): List<JsonObject> {
        val items = mutableListOf<JsonObject>()
        for (entry in web.list("databases").objects()) {
            for (run in entry.list("runs").objects()) {
                for (lookback in run.list("lookbacks").objects()) items.addAll(lookback.list("items").objects())
            }
        }
        return items
    }
}
