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

    /** Builds a made-up database from the same { meta, txns } the website was given. */
    private fun databaseFrom(input: JsonObject): Database {
        val meta = DatabaseJson.decodeFromJsonElement<RawMeta>(input.getValue("meta"))
        val transactions = DatabaseJson.decodeFromJsonElement<List<RawTransaction>>(input.getValue("txns"))
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile(txns = transactions)), DataSource.DRIVE, input.text("fetchedAt"))
        return buildDatabase(raw)
    }
}
