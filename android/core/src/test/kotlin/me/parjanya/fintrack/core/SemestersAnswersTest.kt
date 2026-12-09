// Checks spending by semester (finance/Semesters.kt) against what the website's semesters.js answers for
// the same data: web-answers/semesters.json (which semester a day is in, which texts are a semester's key,
// and the semester rows for the demo and for made-up histories that span several years).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.Semester
import me.parjanya.fintrack.core.finance.SemesterSummary
import me.parjanya.fintrack.core.finance.previousSemester
import me.parjanya.fintrack.core.finance.semesterFromKey
import me.parjanya.fintrack.core.finance.semesterOf
import me.parjanya.fintrack.core.finance.semesterSummaries
import me.parjanya.fintrack.core.finance.summarizeTransactions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SemestersAnswersTest {
    private val web = WebAnswers.load("semesters.json")

    @Test
    fun `each day falls in the same semester`() {
        for (expected in web.list("semesterOf").objects()) {
            val date = LocalDate.parse(expected.text("date"))
            assertSemester("semesterOf($date)", expected.obj("semester"), semesterOf(date))
        }
    }

    @Test
    fun `semester keys are read the same way`() {
        for (expected in web.list("keys").objects()) {
            val key = expected.textOrNull("key")
            val label = "semesterFromKey(${key?.let { "\"$it\"" } ?: "null"})"
            val expectedSemester = expected.objOrNull("semester")
            val semester = semesterFromKey(key)
            if (expectedSemester == null) {
                assertNull(label, semester)
            } else {
                assertNotNull(label, semester)
                assertSemester(label, expectedSemester, semester!!)
            }
        }
    }

    @Test
    fun `the demo's semesters match`() {
        val demo = web.obj("demo")
        assertSummaries("demo", DemoDatabase.database, LocalDate.parse(demo.text("referenceDate")), demo)
    }

    @Test
    fun `every made-up history's semesters match`() {
        for (scenario in web.list("madeUp").objects()) {
            val madeUp = MadeUpDatabase(scenario.obj("input"))
            assertEquals("${madeUp.name} today", scenario.text("referenceDate"), madeUp.today.toString())
            assertSummaries(madeUp.name, madeUp.database, madeUp.today, scenario)
        }
    }

    @Test
    fun `a semester adds up to its months`() {
        // The reason semesters are whole months: each one's spending is the sum of its months' spending.
        val database = DemoDatabase.database
        for (row in semesterSummaries(database, LocalDate.parse(web.obj("demo").text("referenceDate")))) {
            val monthsSpent = database.months
                .filter { month -> !month.atDay(1).isBefore(row.from) && !month.atEndOfMonth().isAfter(row.to) }
                .sumOf { month -> summarizeTransactions(database, database.transactions.filter { it.month == month }).spent }
            assertAmount("${row.label} is the sum of its months", monthsSpent, row.totals.spent)
        }
    }

    @Test
    fun `the answers reach every branch`() {
        // A guard on the test data: if the made-up histories stopped reaching a case, the comparison would prove less.
        val rows = web.list("madeUp").objects().flatMap { scenario -> scenario.list("summaries").objects() }
        assertTrue(rows.any { it.flag("isCurrent") })
        assertTrue(rows.any { !it.flag("isCurrent") })
        assertTrue(rows.any { it.textOrNull("previousKey") != null })
        assertTrue(rows.any { it.textOrNull("previousKey") == null })
        // The "compare" link's rule has two ways to find a key: the school year's semester before, and the
        // nearest earlier one with data when that one has none. Both are reached.
        val schoolYearKeys = rows.map { row -> previousSemester(semesterFromKey(row.text("key"))!!).key }
        assertTrue(rows.indices.any { index -> rows[index].textOrNull("previousKey") == schoolYearKeys[index] })
        assertTrue(rows.indices.any { index -> rows[index].textOrNull("previousKey").let { it != null && it != schoolYearKeys[index] } })
        assertTrue(rows.any { it.whole("dayCount") == 0 })
        assertTrue(rows.any { it.text("season") == "summer" })
        assertTrue(rows.any { it.obj("totals").number("oneTime") > 0 && it.obj("totals").number("spent") == 0.0 })
        assertTrue(web.list("madeUp").objects().any { it.list("summaries").isEmpty() })
    }

    private fun assertSemester(label: String, expected: JsonObject, semester: Semester) {
        assertEquals("$label key", expected.text("key"), semester.key)
        assertEquals("$label season", expected.text("season"), semester.season.key)
        assertEquals("$label year", expected.whole("year"), semester.year)
        assertEquals("$label label", expected.text("label"), semester.label)
        assertEquals("$label from", expected.text("from"), semester.from.toString())
        assertEquals("$label to", expected.text("to"), semester.to.toString())
    }

    private fun assertSummaries(name: String, database: Database, today: LocalDate, expected: JsonObject) {
        val expectedRows = expected.list("summaries").objects()
        val rows = semesterSummaries(database, today)
        assertEquals("$name semesters in order", expectedRows.map { it.text("key") }, rows.map { it.key })
        for ((index, expectedRow) in expectedRows.withIndex()) {
            assertSummary("$name, ${expectedRow.text("key")}", expectedRow, rows[index])
        }
    }

    private fun assertSummary(label: String, expected: JsonObject, row: SemesterSummary) {
        assertEquals("$label season", expected.text("season"), row.season.key)
        assertEquals("$label year", expected.whole("year"), row.year)
        assertEquals("$label label", expected.text("label"), row.label)
        assertEquals("$label from", expected.text("from"), row.from.toString())
        assertEquals("$label to", expected.text("to"), row.to.toString())
        assertEquals("$label dayCount", expected.whole("dayCount"), row.dayCount)
        assertAmount("$label spentPerDay", expected.number("spentPerDay"), row.spentPerDay)
        assertEquals("$label isCurrent", expected.flag("isCurrent"), row.isCurrent)
        assertEquals("$label previousKey", expected.textOrNull("previousKey"), row.previousKey)

        val totals = expected.obj("totals")
        assertAmount("$label spent", totals.number("spent"), row.totals.spent)
        assertAmount("$label oneTime", totals.number("oneTime"), row.totals.oneTime)
        assertAmount("$label housing", totals.number("housing"), row.totals.housing)
        assertEquals("$label oneTimeCount", totals.whole("oneTimeCount"), row.totals.oneTimeCount)
        assertAmount("$label moneyIn", totals.number("moneyIn"), row.totals.moneyIn)
        assertAmount("$label familySupport", totals.number("familySupport"), row.totals.familySupport)
        assertAmount("$label tuitionOut", totals.number("tuitionOut"), row.totals.tuitionOut)
        assertAmount("$label net", totals.number("net"), row.totals.net)
        assertEquals("$label purchaseCount", totals.whole("purchaseCount"), row.totals.purchaseCount)
        assertAmountsByKey("$label spentByCategory", totals.getValue("spentByCategory").asNumberPairs(), row.totals.spentByCategory)
        assertAmountsByKey("$label spentByGroup", totals.getValue("spentByGroup").asNumberPairs(), row.totals.spentByGroup)
        assertAmountsByKey("$label moneyInByCategory", totals.getValue("moneyInByCategory").asNumberPairs(), row.totals.moneyInByCategory)
    }
}
