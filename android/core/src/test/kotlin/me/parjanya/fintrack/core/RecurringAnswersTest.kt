// Checks the recurring charges (finance/Recurring.kt) against what the website's own code answers
// (web-answers/recurring.json): for the demo on many days, and for small made-up histories that reach
// the branches the demo doesn't (a trial charge, a bill on the 31st, a price change, a lapsed bill...).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.RawMeta
import me.parjanya.fintrack.core.data.RawMonthFile
import me.parjanya.fintrack.core.data.RawTransaction
import me.parjanya.fintrack.core.data.assembleRawDatabase
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.finance.RecurringCharge
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.introChargeIn
import me.parjanya.fintrack.core.finance.isLapsedAsOf
import me.parjanya.fintrack.core.finance.merchantKey
import me.parjanya.fintrack.core.finance.purchasesUpTo
import me.parjanya.fintrack.core.finance.upcomingCharges
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RecurringAnswersTest {
    private val web = WebAnswers.load("recurring.json")

    @Test
    fun `the demo gives the same recurring charges on every day`() {
        val database = DemoDatabase.database
        val runs = web.list("demoRuns").objects()
        assertTrue("the answers should hold many days", runs.size > 20)

        for (run in runs) {
            assertRun("demo", database, run)
        }
    }

    @Test
    fun `the demo has recurring charges to compare`() {
        val lastRun = web.list("demoRuns").objects().last()
        assertTrue(lastRun.list("recurring").isNotEmpty())
    }

    @Test
    fun `made-up histories give the same recurring charges`() {
        val scenarios = web.list("scenarios").objects()
        assertTrue("the answers should hold many scenarios", scenarios.size > 40)

        for (scenario in scenarios) {
            val name = scenario.text("name")
            val database = databaseFrom(scenario.obj("input"))
            for (run in scenario.list("runs").objects()) {
                assertRun(name, database, run)
            }
        }
    }

    @Test
    fun `the made-up histories cover price changes, new, overdue and lapsed charges and trials`() {
        val runs = web.list("scenarios").objects().flatMap { scenario -> scenario.list("runs").objects() }
        val items = runs.flatMap { run -> run.list("recurring").objects() }
        assertTrue(items.any { it.objOrNull("priceChange") != null })
        assertTrue(items.any { it.flag("isNew") })
        assertTrue(items.any { it.flag("isOverdue") })
        assertTrue(items.any { it.flag("isLapsed") })
        assertTrue(items.any { it.text("cadence") == "yearly" })
        assertTrue(items.any { it.text("cadence") == "every 2 weeks" })
        assertTrue(items.any { it.text("cadence") == "weekly" })

        val intros = runs.flatMap { run -> run.list("introCharges").objects() }
        assertTrue(intros.isNotEmpty())
    }

    /** Checks everything the website answered for one database on one day. */
    private fun assertRun(name: String, database: Database, run: JsonObject) {
        val today = LocalDate.parse(run.text("today"))
        val label = "$name on $today"

        val found = findRecurring(database, today)
        assertRecurringList(label, run.list("recurring").objects(), found)

        for (expectedUpcoming in run.list("upcoming").objects()) {
            val days = expectedUpcoming.whole("days")
            val upcoming = upcomingCharges(found, today, days)
            val expectedItems = expectedUpcoming.list("items").objects()
            assertEquals("$label upcoming($days) merchants", expectedItems.map { it.text("key") }, upcoming.map { it.charge.key })
            for ((index, expected) in expectedItems.withIndex()) {
                assertRecurringItem("$label upcoming($days)", expected, upcoming[index].charge)
                assertEquals("$label upcoming($days) ${upcoming[index].charge.key} daysUntil", expected.whole("daysUntil"), upcoming[index].daysUntil)
            }
        }

        for (expected in run.list("lapsedAsOf").objects()) {
            val item = found.first { it.key == expected.text("key") }
            val knownDay = LocalDate.parse(expected.text("knownDay"))
            assertEquals("$label ${item.key} lapsed as of $knownDay", expected.flag("value"), isLapsedAsOf(item, knownDay))
        }

        assertIntroCharges(label, database, today, run)
    }

    /** The trial charge each merchant starts with, for the merchants that have one. */
    private fun assertIntroCharges(label: String, database: Database, today: LocalDate, run: JsonObject) {
        val purchasesByMerchant = purchasesUpTo(database, today).groupBy { purchase -> merchantKey(purchase.transaction.merchant) }
        val actual = mutableListOf<Pair<String, String>>()
        for ((key, charges) in purchasesByMerchant) {
            val intro = introChargeIn(charges, database)
            if (intro != null) actual.add(key to intro.transaction.id)
        }

        val expected = run.list("introCharges").objects().map { it.text("key") to it.text("transactionId") }
        assertEquals("$label trial charges", expected, actual)
    }

    private fun assertRecurringList(label: String, expected: List<JsonObject>, actual: List<RecurringCharge>) {
        assertEquals("$label recurring merchants in order", expected.map { it.text("key") }, actual.map { it.key })
        for ((index, expectedItem) in expected.withIndex()) {
            assertRecurringItem(label, expectedItem, actual[index])
        }
    }

    private fun assertRecurringItem(label: String, expected: JsonObject, actual: RecurringCharge) {
        val what = "$label ${actual.key}"
        assertEquals("$what key", expected.text("key"), actual.key)
        assertEquals("$what merchant", expected.text("merchant"), actual.merchant)
        assertEquals("$what category", expected.text("category"), actual.category)
        assertEquals("$what group", expected.text("group"), actual.group)
        assertEquals("$what cadence", expected.text("cadence"), actual.cadence)
        assertEquals("$what cadenceDays", expected.whole("cadenceDays"), actual.cadenceDays)
        assertAmount("$what typicalAmount", expected.number("typicalAmount"), actual.typicalAmount)
        assertAmount("$what latestAmount", expected.number("latestAmount"), actual.latestAmount)
        assertAmount("$what monthlyCost", expected.number("monthlyCost"), actual.monthlyCost)
        assertAmount("$what yearlyCost", expected.number("yearlyCost"), actual.yearlyCost)
        assertEquals("$what count", expected.whole("count"), actual.count)
        assertEquals("$what firstDate", expected.text("firstDate"), actual.firstDate.toString())
        assertEquals("$what lastDate", expected.text("lastDate"), actual.lastDate.toString())
        assertEquals("$what nextDate", expected.text("nextDate"), actual.nextDate.toString())
        assertEquals("$what isNew", expected.flag("isNew"), actual.isNew)
        assertEquals("$what isOverdue", expected.flag("isOverdue"), actual.isOverdue)
        assertEquals("$what isLapsed", expected.flag("isLapsed"), actual.isLapsed)
        assertEquals("$what transactionIds", expected.list("transactionIds").texts(), actual.transactionIds)

        val expectedChange = expected.objOrNull("priceChange")
        val change = actual.priceChange
        if (expectedChange == null) {
            assertNull("$what priceChange", change)
        } else {
            assertNotNull("$what priceChange", change)
            assertAmount("$what priceChange from", expectedChange.number("from"), change!!.from)
            assertAmount("$what priceChange to", expectedChange.number("to"), change.to)
            assertEquals("$what priceChange percent", expectedChange.whole("percent"), change.percent)
            assertEquals("$what priceChange date", expectedChange.text("date"), change.date.toString())
        }
    }

    /** Builds a made-up database from the same { meta, txns } the website was given. */
    private fun databaseFrom(input: JsonObject): Database {
        val meta = DatabaseJson.decodeFromJsonElement<RawMeta>(input.getValue("meta"))
        val transactions = DatabaseJson.decodeFromJsonElement<List<RawTransaction>>(input.getValue("txns"))
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile(txns = transactions)), DataSource.DRIVE, input.text("fetchedAt"))
        return buildDatabase(raw)
    }
}
