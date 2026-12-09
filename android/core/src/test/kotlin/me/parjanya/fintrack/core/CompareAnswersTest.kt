// Checks the Compare page's sums (finance/Compare.kt) against what the website's compare.js answers
// for the same data: web-answers/compare.json.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.ComparedPeriod
import me.parjanya.fintrack.core.finance.MerchantSpending
import me.parjanya.fintrack.core.finance.PeriodComparison
import me.parjanya.fintrack.core.finance.compareHref
import me.parjanya.fintrack.core.finance.comparePeriods
import me.parjanya.fintrack.core.finance.percentChange
import me.parjanya.fintrack.core.finance.periodFromText
import me.parjanya.fintrack.core.finance.rangeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CompareAnswersTest {
    private val web = WebAnswers.load("compare.json")

    @Test
    fun `links and range texts are written the same way`() {
        for (expected in web.list("hrefs").objects()) {
            assertEquals(expected.text("href"), compareHref(expected.text("a"), expected.text("b")))
        }
        for (expected in web.list("rangeTexts").objects()) {
            assertEquals(expected.text("text"), rangeText(LocalDate.parse(expected.text("from")), LocalDate.parse(expected.text("to"))))
        }
    }

    @Test
    fun `periods are read from text the same way`() {
        for (expected in web.list("periods").objects()) {
            val text = expected.textOrNull("text")
            val period = periodFromText(text)
            val expectedPeriod = expected.objOrNull("period")
            val label = "periodFromText(${text?.let { "\"$it\"" } ?: "null"})"

            if (expectedPeriod == null) {
                assertNull(label, period)
                continue
            }
            assertNotNull(label, period)
            assertEquals("$label text", expectedPeriod.text("text"), period!!.text)
            assertEquals("$label from", expectedPeriod.text("from"), period.from.toString())
            assertEquals("$label to", expectedPeriod.text("to"), period.to.toString())
            assertEquals("$label month", expectedPeriod.textOrNull("month"), period.month?.toString())
            assertEquals("$label semester", expectedPeriod.textOrNull("semester"), period.semester)
            assertEquals("$label label", expectedPeriod.text("label"), period.label)
            assertEquals("$label shortLabel", expectedPeriod.text("shortLabel"), period.shortLabel)
        }
    }

    @Test
    fun `semesters are periods too, and near misses are not`() {
        // A guard on the test data: the answers must hold real semesters and texts that only look like one.
        val periods = web.list("periods").objects()
        val semesterTexts = periods.filter { row -> row.objOrNull("period")?.textOrNull("semester") != null }.map { row -> row.text("text") }
        assertTrue("fall-2026 should be a semester", "fall-2026" in semesterTexts)
        assertTrue("summer-2026 should be a semester", "summer-2026" in semesterTexts)
        for (nearMiss in listOf("Fall-2026", "fall-26", "winter-2026", "fall-0999", "fall-2026 ", "fall-2026\n")) {
            val row = periods.first { candidate -> candidate.textOrNull("text") == nearMiss }
            assertNull("periodFromText(\"$nearMiss\") should be null on the website", row.objOrNull("period"))
        }
        val semesterComparisons = web.list("demo").objects().count { row -> row.obj("comparison").obj("a").textOrNull("semester") != null }
        assertTrue("some demo comparisons should start from a semester", semesterComparisons > 0)
    }

    @Test
    fun `percent changes round the same way`() {
        for (expected in web.list("percentChanges").objects()) {
            val startingAmount = expected.number("startingAmount")
            val change = expected.number("change")
            val expectedPercent = expected.numberOrNull("percent")?.toInt()
            assertEquals("percentChange($startingAmount, $change)", expectedPercent, percentChange(startingAmount, change))
        }
    }

    @Test
    fun `every demo comparison matches`() {
        val today = LocalDate.parse(web.text("today"))
        for (row in web.list("demo").objects()) {
            assertComparison(DemoDatabase.database, today, row)
        }
    }

    @Test
    fun `every made-up comparison matches`() {
        for (scenario in web.list("madeUp").objects()) {
            val madeUp = MadeUpDatabase(scenario.obj("input"))
            for (row in scenario.list("comparisons").objects()) {
                assertComparison(madeUp.database, madeUp.today, row, scenarioName = madeUp.name)
            }
        }
    }

    /** Recomputes one comparison ({ a, b, comparison }) in Kotlin and checks it field by field. */
    private fun assertComparison(database: Database, today: LocalDate, row: JsonObject, scenarioName: String = "demo") {
        val periodA = periodFromText(row.text("a"))!!
        val periodB = periodFromText(row.text("b"))!!
        val comparison = comparePeriods(database, periodA, periodB, today)
        val expected = row.obj("comparison")
        val label = "$scenarioName: ${row.text("a")} vs ${row.text("b")}"

        assertPeriod("$label, A", expected.obj("a"), comparison.a)
        assertPeriod("$label, B", expected.obj("b"), comparison.b)
        assertCategories(label, expected, comparison)
        assertMerchantChanges(label, expected, comparison)
        assertMerchantList("$label, new places", expected.list("newMerchants").objects(), comparison.newMerchants)
        assertMerchantList("$label, gone places", expected.list("goneMerchants").objects(), comparison.goneMerchants)
    }

    private fun assertPeriod(label: String, expected: JsonObject, period: ComparedPeriod) {
        assertEquals("$label text", expected.text("text"), period.text)
        assertEquals("$label from", expected.text("from"), period.from.toString())
        assertEquals("$label to", expected.text("to"), period.to.toString())
        assertEquals("$label label", expected.text("label"), period.label)
        assertEquals("$label shortLabel", expected.text("shortLabel"), period.shortLabel)
        assertEquals("$label semester", expected.textOrNull("semester"), period.semester)
        assertEquals("$label dayCount", expected.whole("dayCount"), period.dayCount)
        assertAmount("$label spentPerDay", expected.number("spentPerDay"), period.spentPerDay)

        val totals = expected.obj("totals")
        assertAmount("$label spent", totals.number("spent"), period.totals.spent)
        assertAmount("$label moneyIn", totals.number("moneyIn"), period.totals.moneyIn)
        assertAmount("$label net", totals.number("net"), period.totals.net)
        assertAmount("$label oneTime", totals.number("oneTime"), period.totals.oneTime)
        assertAmount("$label housing", totals.number("housing"), period.totals.housing)
        assertEquals("$label purchaseCount", totals.whole("purchaseCount"), period.totals.purchaseCount)
        assertAmountsByKey("$label spentByCategory", totals.getValue("spentByCategory").asNumberPairs(), period.totals.spentByCategory)
        assertAmountsByKey("$label spentByGroup", totals.getValue("spentByGroup").asNumberPairs(), period.totals.spentByGroup)
    }

    private fun assertCategories(label: String, expected: JsonObject, comparison: PeriodComparison) {
        val expectedRows = expected.list("categories").objects()
        assertEquals("$label category names in order", expectedRows.map { it.text("category") }, comparison.categories.map { it.category })
        for ((index, expectedRow) in expectedRows.withIndex()) {
            val row = comparison.categories[index]
            val rowLabel = "$label, ${row.category}"
            assertEquals("$rowLabel group", expectedRow.text("group"), row.group)
            assertAmount("$rowLabel a", expectedRow.number("a"), row.a)
            assertAmount("$rowLabel b", expectedRow.number("b"), row.b)
            assertAmount("$rowLabel change", expectedRow.number("change"), row.change)
            val expectedPercent = expectedRow["percentChange"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content?.toDouble()?.toInt()
            assertEquals("$rowLabel percentChange", expectedPercent, row.percentChange)
        }
    }

    private fun assertMerchantChanges(label: String, expected: JsonObject, comparison: PeriodComparison) {
        val expectedRows = expected.list("merchants").objects()
        assertEquals("$label changed places in order", expectedRows.map { it.text("key") }, comparison.merchants.map { it.key })
        for ((index, expectedRow) in expectedRows.withIndex()) {
            val row = comparison.merchants[index]
            assertEquals("$label, ${row.key} name", expectedRow.text("merchant"), row.merchant)
            assertAmount("$label, ${row.key} a", expectedRow.number("a"), row.a)
            assertAmount("$label, ${row.key} b", expectedRow.number("b"), row.b)
            assertAmount("$label, ${row.key} change", expectedRow.number("change"), row.change)
        }
    }

    private fun assertMerchantList(label: String, expectedRows: List<JsonObject>, merchants: List<MerchantSpending>) {
        assertEquals("$label in order", expectedRows.map { it.text("key") }, merchants.map { it.key })
        for ((index, expectedRow) in expectedRows.withIndex()) {
            val merchant = merchants[index]
            assertEquals("$label, ${merchant.key} name", expectedRow.text("merchant"), merchant.merchant)
            assertAmount("$label, ${merchant.key} total", expectedRow.number("total"), merchant.total)
            assertEquals("$label, ${merchant.key} count", expectedRow.whole("count"), merchant.count)
            assertEquals("$label, ${merchant.key} category", expectedRow.text("category"), merchant.category)
            assertEquals("$label, ${merchant.key} group", expectedRow.text("group"), merchant.group)
        }
    }
}
