// Checks the Subscription watch (finance/Subscriptions.kt) against what the website's own code answers
// (web-answers/subscriptions.json): for the demo on many days, and for small made-up histories (price rises,
// trials, new subscriptions, lapsed bills...) with many sets of marks (kept, planned to cancel, answered
// long ago, merchants that are no longer in the data) and with dismissed alerts.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.RawMeta
import me.parjanya.fintrack.core.data.RawMonthFile
import me.parjanya.fintrack.core.data.RawTransaction
import me.parjanya.fintrack.core.data.SubscriptionMark
import me.parjanya.fintrack.core.data.SubscriptionStatus
import me.parjanya.fintrack.core.data.assembleRawDatabase
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.finance.SubscriptionAlertType
import me.parjanya.fintrack.core.finance.SubscriptionWatch
import me.parjanya.fintrack.core.finance.findRecurring
import me.parjanya.fintrack.core.finance.lastCompleteDay
import me.parjanya.fintrack.core.finance.subscriptionAlertCount
import me.parjanya.fintrack.core.finance.subscriptionWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SubscriptionsAnswersTest {
    private val web = WebAnswers.load("subscriptions.json")

    @Test
    fun `the demo gives the same subscription watch on every day`() {
        val runs = web.list("demoRuns").objects()
        assertTrue("the answers should hold many days", runs.size > 10)

        for (run in runs) {
            assertRun("demo", DemoDatabase.database, run)
        }
    }

    @Test
    fun `made-up histories give the same subscription watch`() {
        val scenarios = web.list("scenarios").objects()
        assertTrue("the answers should hold many scenarios", scenarios.size > 40)

        for (scenario in scenarios) {
            val name = scenario.text("name")
            val database = subscriptionsDatabaseFrom(scenario.obj("input"))
            for (run in scenario.list("runs").objects()) {
                assertRun(name, database, run)
            }
        }
    }

    @Test
    fun `the made-up histories reach every kind of alert and every way of cancelling`() {
        val watches = web.list("scenarios").objects()
            .flatMap { scenario -> scenario.list("runs").objects() }
            .flatMap { run -> run.list("watches").objects() }
            .map { entry -> entry.obj("watch") }

        val alertTypes = watches.flatMap { watch -> watch.list("alerts").objects() }.map { alert -> alert.text("type") }.toSet()
        assertEquals(SubscriptionAlertType.entries.map { it.wireName }.toSet(), alertTypes)

        assertTrue(watches.any { it.list("cancelling").isNotEmpty() })
        assertTrue(watches.any { it.list("cancelled").isNotEmpty() })
        assertTrue(watches.any { watch -> watch.list("cancelling").objects().any { it.textOrNull("dataThrough") != null } })
        assertTrue(watches.any { it.list("toReview").isNotEmpty() })
        assertTrue(watches.any { it.list("lapsed").isNotEmpty() })
        assertTrue(watches.any { it.number("savedPerYear") > 0 })
    }

    @Test
    fun `the answers show dismissing hiding an alert, except one about a charge after you planned to cancel`() {
        val entries = web.list("scenarios").objects()
            .flatMap { scenario -> scenario.list("runs").objects() }
            .flatMap { run -> run.list("watches").objects() }
            .filter { entry -> entry.list("dismissed").isNotEmpty() }
        assertTrue("some answers should have dismissed alerts", entries.isNotEmpty())

        var keptStillCharging = false
        for (entry in entries) {
            val dismissed = entry.list("dismissed").texts().toSet()
            for (alert in entry.obj("watch").list("alerts").objects()) {
                if (alert.text("id") in dismissed) {
                    assertEquals("only a still-charging alert survives being dismissed", "still-charging", alert.text("type"))
                    keptStillCharging = true
                }
            }
        }
        assertTrue("some still-charging alert should have survived", keptStillCharging)
    }

    /** Checks everything the website answered for one database on one day. */
    private fun assertRun(name: String, database: Database, run: JsonObject) {
        val today = LocalDate.parse(run.text("today"))
        val label = "$name on $today"

        assertEquals("$label knownThrough", run.text("knownThrough"), lastCompleteDay(database, today).toString())
        assertEquals("$label recurring keys", run.list("recurringKeys").texts(), findRecurring(database, today).map { it.key })

        // Leaving marks and dismissed out is the same as passing none.
        assertWatch("$label defaults", run.obj("defaults"), subscriptionWatch(database, today), emptyMap())

        for (entry in run.list("watches").objects()) {
            val marks = marksFrom(entry.obj("marks"))
            val dismissed = entry.list("dismissed").texts()
            val watch = subscriptionWatch(database, today, marks, dismissed)
            assertWatch("$label ${entry.text("name")}", entry.obj("watch"), watch, marks)
        }
    }

    private fun assertWatch(label: String, expected: JsonObject, actual: SubscriptionWatch, marks: Map<String, SubscriptionMark>) {
        // The items, in order, with what the watch adds to each.
        val expectedItems = expected.list("items").objects()
        assertEquals("$label item keys", expectedItems.map { it.text("key") }, actual.items.map { it.key })
        for ((index, expectedItem) in expectedItems.withIndex()) {
            val item = actual.items[index]
            val what = "$label item ${item.key}"
            assertEquals("$what merchant", expectedItem.text("merchant"), item.merchant)
            assertAmount("$what yearlyCost", expectedItem.number("yearlyCost"), item.charge.yearlyCost)
            assertEquals("$what isLapsed", expectedItem.flag("isLapsed"), item.charge.isLapsed)
            assertAmount("$what paidSoFar", expectedItem.number("paidSoFar"), item.paidSoFar)
            assertMark("$what mark", expectedItem.objOrNull("mark"), item.mark)
            assertEquals("$what mark is the one given", marks[item.key], item.mark)
        }

        val totals = expected.obj("totals")
        assertAmount("$label totals monthly", totals.number("monthly"), actual.totals.monthly)
        assertAmount("$label totals yearly", totals.number("yearly"), actual.totals.yearly)
        assertEquals("$label totals count", totals.whole("count"), actual.totals.count)

        val expectedAlerts = expected.list("alerts").objects()
        assertEquals("$label alert ids in order", expectedAlerts.map { it.text("id") }, actual.alerts.map { it.id })
        for ((index, expectedAlert) in expectedAlerts.withIndex()) {
            val alert = actual.alerts[index]
            val what = "$label alert ${alert.id}"
            assertEquals("$what type", expectedAlert.text("type"), alert.type.wireName)
            assertEquals("$what merchant", expectedAlert.text("merchant"), alert.merchant)
            assertEquals("$what key", expectedAlert.text("key"), alert.key)
            assertEquals("$what date", expectedAlert.text("date"), alert.date.toString())
            assertEquals("$what message", expectedAlert.text("message"), alert.message)
            assertAmount("$what amount", expectedAlert.number("amount"), alert.amount)
        }
        assertEquals("$label alert count", expected.whole("alertCount"), subscriptionAlertCount(actual))

        assertEquals("$label toReview", expected.list("toReview").texts(), actual.toReview.map { it.key })
        assertEquals("$label lapsed", expected.list("lapsed").texts(), actual.lapsed.map { it.key })

        val expectedCancelling = expected.list("cancelling").objects()
        assertEquals("$label cancelling keys", expectedCancelling.map { it.text("key") }, actual.cancelling.map { it.key })
        for ((index, expectedEntry) in expectedCancelling.withIndex()) {
            val entry = actual.cancelling[index]
            val what = "$label cancelling ${entry.key}"
            assertEquals("$what merchant", expectedEntry.text("merchant"), entry.merchant)
            assertEquals("$what nextDate", expectedEntry.textOrNull("nextDate"), entry.nextDate?.toString())
            assertAmount("$what yearlyCost", expectedEntry.number("yearlyCost"), entry.yearlyCost)
            assertMark("$what mark", expectedEntry.objOrNull("mark"), entry.mark)
            assertEquals("$what dataThrough", expectedEntry.textOrNull("dataThrough"), entry.dataThrough?.toString())
        }

        val expectedCancelled = expected.list("cancelled").objects()
        assertEquals("$label cancelled keys", expectedCancelled.map { it.text("key") }, actual.cancelled.map { it.key })
        for ((index, expectedEntry) in expectedCancelled.withIndex()) {
            val entry = actual.cancelled[index]
            val what = "$label cancelled ${entry.key}"
            assertEquals("$what merchant", expectedEntry.text("merchant"), entry.merchant)
            assertAmount("$what yearlyCost", expectedEntry.number("yearlyCost"), entry.yearlyCost)
            assertMark("$what mark", expectedEntry.objOrNull("mark"), entry.mark)
        }

        assertAmount("$label savedPerYear", expected.number("savedPerYear"), actual.savedPerYear)
    }

    private fun assertMark(label: String, expected: JsonObject?, actual: SubscriptionMark?) {
        if (expected == null) {
            assertNull("$label is absent", actual)
            return
        }
        assertTrue("$label is there", actual != null)
        assertEquals("$label status", expected.text("status"), actual!!.status.wireName)
        assertEquals("$label at", expected.text("at"), actual.at)
        assertEquals("$label merchant", expected.text("merchant"), actual.merchant)
        assertAmount("$label yearlyCost", expected.number("yearlyCost"), actual.yearlyCost)
        assertAmount("$label price", expected.number("price"), actual.price)
    }

    /** The marks the website was given, as the settings keep them, in the order they were given. */
    private fun marksFrom(marks: JsonObject): Map<String, SubscriptionMark> {
        val result = LinkedHashMap<String, SubscriptionMark>()
        for ((key, value) in marks) {
            val fields = value as JsonObject
            result[key] = SubscriptionMark(
                status = SubscriptionStatus.entries.first { it.wireName == fields.text("status") },
                at = fields.text("at"),
                merchant = fields.text("merchant"),
                yearlyCost = fields.number("yearlyCost"),
                price = fields.number("price"),
            )
        }
        return result
    }

    /** Builds a made-up database from the same { meta, txns } the website was given. */
    private fun subscriptionsDatabaseFrom(input: JsonObject): Database {
        val meta = DatabaseJson.decodeFromJsonElement<RawMeta>(input.getValue("meta"))
        val transactions = DatabaseJson.decodeFromJsonElement<List<RawTransaction>>(input.getValue("txns"))
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile(txns = transactions)), DataSource.DRIVE, input.text("fetchedAt"))
        return buildDatabase(raw)
    }
}
