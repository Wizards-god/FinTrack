// Checks the 30-day forecast of spendable money (finance/Forecast.kt) and its notification against what the
// website's own code answers (web-answers/forecast.json): for the demo on many days and window lengths, and
// for small made-up histories (income on a schedule, bills on the 31st, running out of money...).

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
import me.parjanya.fintrack.core.finance.SpendableForecast
import me.parjanya.fintrack.core.finance.forecastAlert
import me.parjanya.fintrack.core.finance.forecastSpendable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ForecastAnswersTest {
    private val web = WebAnswers.load("forecast.json")

    @Test
    fun `the demo gives the same forecast on every day`() {
        val database = DemoDatabase.database
        val runs = web.list("demoRuns").objects()
        assertTrue("the answers should hold many days", runs.size > 10)

        for (run in runs) {
            assertRun("demo", database, run)
        }
    }

    @Test
    fun `made-up histories give the same forecast`() {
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
    fun `the made-up histories cover both warning levels, income and the notification`() {
        val runs = web.list("scenarios").objects().flatMap { scenario -> scenario.list("runs").objects() }
        val forecasts = runs.flatMap { run -> run.list("forecasts").objects() }.map { it.obj("forecast") }
        val warnings = forecasts.mapNotNull { it.objOrNull("warning") }
        assertTrue(warnings.any { it.text("level") == "below-zero" })
        assertTrue(warnings.any { it.text("level") == "tight" && !it.flag("onlyIfSpendingRunsHigh") })
        assertTrue(warnings.any { it.text("level") == "tight" && it.flag("onlyIfSpendingRunsHigh") })
        assertTrue(forecasts.any { it.list("income").isNotEmpty() })
        assertTrue(forecasts.any { it.list("bills").isNotEmpty() })

        val alerts = runs.mapNotNull { it.objOrNull("alert") }
        assertTrue(alerts.size >= 3)
    }

    /** Checks everything the website answered for one database on one day. */
    private fun assertRun(name: String, database: Database, run: JsonObject) {
        val today = LocalDate.parse(run.text("today"))
        val label = "$name on $today"

        for (expected in run.list("forecasts").objects()) {
            val days = expected.whole("days")
            // The default window (30 days) is left to the default argument, to check that too.
            val forecast = if (days == 30) forecastSpendable(database, today) else forecastSpendable(database, today, days)
            assertForecast("$label, $days days", expected.obj("forecast"), forecast)
        }

        val expectedAlert = run.objOrNull("alert")
        val alert = forecastAlert(database, today)
        if (expectedAlert == null) {
            assertNull("$label alert", alert)
        } else {
            assertNotNull("$label alert", alert)
            assertEquals("$label alert id", expectedAlert.text("id"), alert!!.id)
            assertEquals("$label alert title", expectedAlert.text("title"), alert.title)
            assertEquals("$label alert message", expectedAlert.text("message"), alert.message)
            assertEquals("$label alert discreetTitle", expectedAlert.text("discreetTitle"), alert.discreetTitle)
            assertEquals("$label alert discreetMessage", expectedAlert.text("discreetMessage"), alert.discreetMessage)
        }
    }

    private fun assertForecast(label: String, expected: JsonObject, actual: SpendableForecast) {
        assertAmount("$label start", expected.number("start"), actual.start)
        assertEquals("$label today", expected.text("today"), actual.today.toString())
        assertEquals("$label days", expected.whole("days"), actual.days)
        assertAmount("$label endValue", expected.number("endValue"), actual.endValue)
        assertAmount("$label dailySpend", expected.number("dailySpend"), actual.dailySpend)
        assertEquals("$label historyDays", expected.whole("historyDays"), actual.historyDays)

        val expectedLowest = expected.obj("lowest")
        assertEquals("$label lowest date", expectedLowest.text("date"), actual.lowest.date.toString())
        assertAmount("$label lowest value", expectedLowest.number("value"), actual.lowest.value)

        val expectedPath = expected.list("path").objects()
        assertEquals("$label path length", expectedPath.size, actual.path.size)
        for ((index, expectedPoint) in expectedPath.withIndex()) {
            val point = actual.path[index]
            val where = "$label day $index"
            assertEquals("$where date", expectedPoint.text("date"), point.date.toString())
            assertAmount("$where value", expectedPoint.number("value"), point.value)
            assertAmount("$where low", expectedPoint.number("low"), point.low)
            assertAmount("$where high", expectedPoint.number("high"), point.high)

            val expectedEvents = expectedPoint.list("events").objects()
            assertEquals("$where event labels", expectedEvents.map { it.text("label") }, point.events.map { it.label })
            for ((eventIndex, expectedEvent) in expectedEvents.withIndex()) {
                assertAmount("$where event $eventIndex amount", expectedEvent.number("amount"), point.events[eventIndex].amount)
            }
        }

        val expectedBills = expected.list("bills").objects()
        assertEquals("$label bill merchants", expectedBills.map { it.text("merchant") }, actual.bills.map { it.merchant })
        assertEquals("$label bill dates", expectedBills.map { it.text("date") }, actual.bills.map { it.date.toString() })
        for ((index, expectedBill) in expectedBills.withIndex()) {
            assertAmount("$label bill $index amount", expectedBill.number("amount"), actual.bills[index].amount)
        }

        val expectedIncome = expected.list("income").objects()
        assertEquals("$label income labels", expectedIncome.map { it.text("label") }, actual.income.map { it.label })
        assertEquals("$label income dates", expectedIncome.map { it.text("date") }, actual.income.map { it.date.toString() })
        for ((index, expectedDeposit) in expectedIncome.withIndex()) {
            assertAmount("$label income $index amount", expectedDeposit.number("amount"), actual.income[index].amount)
        }

        val expectedWarning = expected.objOrNull("warning")
        val warning = actual.warning
        if (expectedWarning == null) {
            assertNull("$label warning", warning)
        } else {
            assertNotNull("$label warning", warning)
            assertEquals("$label warning level", expectedWarning.text("level"), warning!!.level.wireName)
            assertEquals("$label warning date", expectedWarning.text("date"), warning.date.toString())
            assertAmount("$label warning value", expectedWarning.number("value"), warning.value)
            assertEquals("$label warning message", expectedWarning.text("message"), warning.message)
            assertEquals("$label warning onlyIfSpendingRunsHigh", expectedWarning.flag("onlyIfSpendingRunsHigh"), warning.onlyIfSpendingRunsHigh)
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
