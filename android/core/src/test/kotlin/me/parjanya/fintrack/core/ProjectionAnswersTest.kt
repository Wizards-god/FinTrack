// Checks finance/Projection.kt against what the website's projection.js answers for the same data:
// web-answers/projection.json (the demo plus some small made-up databases).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.finance.MonthProjection
import me.parjanya.fintrack.core.finance.projectMonthEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProjectionAnswersTest {
    private val datasets = WebAnswers.load("projection.json").list("datasets").objects()

    @Test
    fun `the forecast matches for every day and month tried`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            for (expected in dataset.list("forecasts").objects()) {
                val today = localDateOf(expected.text("today"))
                val month = yearMonthOf(expected.text("month"))
                val label = "${dataset.text("name")} / today $today / month $month"
                assertForecast(label, expected.objOrNull("result"), projectMonthEnd(database, month, today))
            }
        }
    }

    @Test
    fun `the forecast matches when the day is the website's default one`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            // The website's default is referenceDate(database): the answers say which day that was.
            val today = localDateOf(dataset.text("today"))
            for (expected in dataset.list("defaultTodayForecasts").objects()) {
                val month = yearMonthOf(expected.text("month"))
                val label = "${dataset.text("name")} / default today $today / month $month"
                assertForecast(label, expected.objOrNull("result"), projectMonthEnd(database, month, today))
            }
        }
    }

    @Test
    fun `only the month containing today is forecast`() {
        // A guard that the answers really include both cases: some forecasts, and some nulls.
        val results = datasets.flatMap { dataset -> dataset.list("forecasts").objects() }
        assertEquals(true, results.any { it.objOrNull("result") != null })
        assertEquals(true, results.any { it.objOrNull("result") == null })
    }

    private fun assertForecast(label: String, expected: JsonObject?, projection: MonthProjection?) {
        if (expected == null) {
            assertNull("$label should have no forecast", projection)
            return
        }
        assertNotNull("$label should have a forecast", projection)
        projection!!

        assertEquals("$label month", expected.text("month"), projection.month.toString())
        assertEquals("$label day", expected.whole("day"), projection.day)
        assertEquals("$label daysInMonth", expected.whole("daysInMonth"), projection.daysInMonth)
        assertEquals("$label daysLeft", expected.whole("daysLeft"), projection.daysLeft)
        assertAmount("$label spentSoFar", expected.number("spentSoFar"), projection.spentSoFar)
        assertAmount("$label projected", expected.number("projected"), projection.projected)
        assertAmount("$label low", expected.number("low"), projection.low)
        assertAmount("$label high", expected.number("high"), projection.high)
        assertAmount("$label dailyRate", expected.number("dailyRate"), projection.dailyRate)
        assertAmount("$label typicalDay", expected.number("typicalDay"), projection.typicalDay)

        val expectedLastMonth = expected.numberOrNull("lastMonthTotal")
        if (expectedLastMonth == null) {
            assertNull("$label lastMonthTotal", projection.lastMonthTotal)
        } else {
            assertNotNull("$label lastMonthTotal", projection.lastMonthTotal)
            assertAmount("$label lastMonthTotal", expectedLastMonth, projection.lastMonthTotal!!)
        }

        assertEquals("$label historyDays", expected.whole("historyDays"), projection.historyDays)
        assertEquals("$label usedHistory", expected.flag("usedHistory"), projection.usedHistory)

        val expectedPath = expected.list("path").objects()
        assertEquals("$label path length", expectedPath.size, projection.path.size)
        for ((index, expectedPoint) in expectedPath.withIndex()) {
            val point = projection.path[index]
            assertEquals("$label path day", expectedPoint.whole("day"), point.day)
            assertAmount("$label path day ${point.day} value", expectedPoint.number("value"), point.value)
            assertAmount("$label path day ${point.day} low", expectedPoint.number("low"), point.low)
            assertAmount("$label path day ${point.day} high", expectedPoint.number("high"), point.high)
        }
    }
}
