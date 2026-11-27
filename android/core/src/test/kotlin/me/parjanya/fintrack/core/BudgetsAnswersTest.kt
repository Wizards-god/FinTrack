// Checks finance/Budgets.kt against what the website's budgets.js answers for the same data:
// web-answers/budgets.json (the demo with its own budgets, plus some small made-up databases).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.finance.BudgetAlert
import me.parjanya.fintrack.core.finance.BudgetProgress
import me.parjanya.fintrack.core.finance.BudgetRow
import me.parjanya.fintrack.core.finance.TypicalMonthlySpending
import me.parjanya.fintrack.core.finance.budgetAlerts
import me.parjanya.fintrack.core.finance.budgetAlertsSummary
import me.parjanya.fintrack.core.finance.budgetProgress
import me.parjanya.fintrack.core.finance.parseBudgetAmount
import me.parjanya.fintrack.core.finance.suggestedBudgets
import me.parjanya.fintrack.core.finance.typicalMonthlySpending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetsAnswersTest {
    private val web = WebAnswers.load("budgets.json")
    private val datasets = web.list("datasets").objects()

    /** The budget sets the answers were worked out with, by name. */
    private val budgetSets: Map<String, Budgets> = web.list("budgetSets").objects().associate { set ->
        set.text("name") to budgetsOf(set.obj("budgets"))
    }

    @Test
    fun `the demo's budgets are read from its settings file the same way`() {
        val settingsText = DemoDatabase.folder.resolve("app-settings.json").readText(Charsets.UTF_8)
        val settings = cleanSettings(DatabaseJson.parseToJsonElement(settingsText))
        val expected = budgetsOf(web.obj("demoBudgets"))
        assertEquals(expected.total, settings.budgets.total)
        assertEquals(expected.categories.keys.toList(), settings.budgets.categories.keys.toList())
        for ((name, limit) in expected.categories) {
            assertAmount("demo budget $name", limit, settings.budgets.categories.getValue(name))
        }
    }

    @Test
    fun `budget progress matches for every budget set, day and month tried`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            for (expected in dataset.list("progress").objects()) {
                val today = localDateOf(expected.text("today"))
                val month = yearMonthOf(expected.text("month"))
                val budgets = budgetSets.getValue(expected.text("budgetSet"))
                val label = "${dataset.text("name")} / ${expected.text("budgetSet")} / today $today / month $month"
                assertProgress(label, expected.obj("result"), budgetProgress(database, budgets, month, today))
            }
        }
    }

    @Test
    fun `budget progress matches when the day is the website's default one`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            val today = localDateOf(dataset.text("today"))
            for (expected in dataset.list("defaultTodayProgress").objects()) {
                val budgets = budgetSets.getValue(expected.text("budgetSet"))
                val month = yearMonthOf(expected.text("month"))
                val label = "${dataset.text("name")} / ${expected.text("budgetSet")} / default today $today"
                assertProgress(label, expected.obj("result"), budgetProgress(database, budgets, month, today))
                assertAlerts(label, expected.list("alerts").objects(), budgetAlerts(database, budgets, today))
            }
        }
    }

    @Test
    fun `alerts match for every budget set and day tried`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            for (expected in dataset.list("alerts").objects()) {
                val today = localDateOf(expected.text("today"))
                val budgets = budgetSets.getValue(expected.text("budgetSet"))
                val label = "${dataset.text("name")} / ${expected.text("budgetSet")} / alerts on $today"
                assertAlerts(label, expected.list("result").objects(), budgetAlerts(database, budgets, today))
            }
        }
    }

    @Test
    fun `typical months and suggested budgets match`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            for (expected in dataset.list("typicalMonths").objects()) {
                val today = localDateOf(expected.text("today"))
                val label = "${dataset.text("name")} / typical months on $today"
                assertTypical(label, expected.obj("typical"), typicalMonthlySpending(database, today))
                assertSuggested(label, expected.obj("suggested"), suggestedBudgets(database, today))
            }

            // The website's default day is the one in `today`.
            val today = localDateOf(dataset.text("today"))
            val label = "${dataset.text("name")} / typical months on the default day $today"
            assertTypical(label, dataset.obj("defaultTypical"), typicalMonthlySpending(database, today))
            assertSuggested(label, dataset.obj("defaultSuggested"), suggestedBudgets(database, today))
        }
    }

    @Test
    fun `the alert summary words match`() {
        for (expected in web.list("summaries").objects()) {
            assertEquals("summary for ${expected.whole("count")}", expected.text("text"), budgetAlertsSummary(expected.whole("count")))
        }
    }

    @Test
    fun `typed-in amounts are read the same way`() {
        for (expected in web.list("typedAmounts").objects()) {
            val typedElement = expected.getValue("typed")
            val typed = if (typedElement is JsonPrimitive && typedElement.isString) typedElement.jsonPrimitive.content else null
            val result = expected.obj("result")
            val parsed = parseBudgetAmount(typed)

            assertEquals("isValid for \"$typed\"", result.flag("isValid"), parsed.isValid)
            val expectedValue = result.numberOrNull("value")
            if (expectedValue == null) {
                assertNull("value for \"$typed\"", parsed.value)
            } else {
                assertNotNull("value for \"$typed\"", parsed.value)
                assertEquals("value for \"$typed\"", expectedValue, parsed.value!!, 0.0)
            }
        }
    }

    @Test
    fun `the answers really cover every status`() {
        // A guard that the made-up databases reach each branch: all four statuses, and alerts of both kinds.
        val statuses = mutableSetOf<String>()
        for (dataset in datasets) {
            for (expected in dataset.list("progress").objects()) {
                for (row in expected.obj("result").list("categories").objects()) statuses.add(row.text("status"))
            }
        }
        assertEquals(setOf("over", "heading-over", "close", "fine"), statuses)

        val alertStatuses = datasets
            .flatMap { dataset -> dataset.list("alerts").objects() }
            .flatMap { alerts -> alerts.list("result").objects() }
            .map { alert -> alert.text("status") }
            .toSet()
        assertTrue(alertStatuses.containsAll(listOf("over", "heading-over")))
    }

    /* ---------------------------------------------------------------------- */
    /* Comparing                                                              */
    /* ---------------------------------------------------------------------- */

    private fun assertProgress(label: String, expected: JsonObject, progress: BudgetProgress) {
        assertEquals("$label month", expected.text("month"), progress.month.toString())
        assertEquals("$label isCurrentMonth", expected.flag("isCurrentMonth"), progress.isCurrentMonth)
        assertEquals("$label dayOfMonth", expected.whole("dayOfMonth"), progress.dayOfMonth)
        assertEquals("$label daysInMonth", expected.whole("daysInMonth"), progress.daysInMonth)
        assertAmount("$label paceShare", expected.number("paceShare"), progress.paceShare)
        assertAmount("$label unbudgetedSpending", expected.number("unbudgetedSpending"), progress.unbudgetedSpending)
        assertAmount("$label oneTime", expected.number("oneTime"), progress.oneTime)

        val expectedTotal = expected.objOrNull("total")
        if (expectedTotal == null) {
            assertNull("$label total row", progress.total)
        } else {
            assertNotNull("$label total row", progress.total)
            assertRow("$label total", expectedTotal, progress.total!!)
        }

        val expectedRows = expected.list("categories").objects()
        assertEquals("$label category names in order", expectedRows.map { it.text("name") }, progress.categories.map { it.name })
        for ((index, expectedRow) in expectedRows.withIndex()) {
            assertRow("$label ${progress.categories[index].name}", expectedRow, progress.categories[index])
        }
    }

    private fun assertRow(label: String, expected: JsonObject, row: BudgetRow) {
        assertEquals("$label name", expected.text("name"), row.name)
        assertAmount("$label limit", expected.number("limit"), row.limit)
        assertAmount("$label spent", expected.number("spent"), row.spent)
        assertAmount("$label left", expected.number("left"), row.left)
        assertAmount("$label share", expected.number("share"), row.share)
        assertEquals("$label status", expected.text("status"), row.status.wireName)

        val expectedProjected = expected.numberOrNull("projected")
        if (expectedProjected == null) {
            assertNull("$label projected", row.projected)
        } else {
            assertNotNull("$label projected", row.projected)
            assertAmount("$label projected", expectedProjected, row.projected!!)
        }
    }

    private fun assertAlerts(label: String, expectedAlerts: List<JsonObject>, alerts: List<BudgetAlert>) {
        assertEquals("$label alert ids", expectedAlerts.map { it.text("id") }, alerts.map { it.id })
        for ((index, expected) in expectedAlerts.withIndex()) {
            val alert = alerts[index]
            assertEquals("$label category", expected.text("category"), alert.category)
            assertEquals("$label status", expected.text("status"), alert.status.wireName)
            assertEquals("$label title", expected.text("title"), alert.title)
            assertEquals("$label message", expected.text("message"), alert.message)
            assertEquals("$label discreetTitle", expected.text("discreetTitle"), alert.discreetTitle)
            assertEquals("$label discreetMessage", expected.text("discreetMessage"), alert.discreetMessage)
        }
    }

    private fun assertTypical(label: String, expected: JsonObject, typical: TypicalMonthlySpending) {
        assertEquals("$label months", expected.list("months").texts(), typical.months.map { it.toString() })
        assertAmount("$label total", expected.number("total"), typical.total)

        // byCategory is written as a list of [category, { average, monthsWithSpending }] pairs, to keep the order.
        val expectedCategories = expected.list("byCategory").map { pair -> pair.jsonArray }
        assertEquals(
            "$label categories in order",
            expectedCategories.map { pair -> pair[0].jsonPrimitive.content },
            typical.byCategory.keys.toList(),
        )
        for (pair in expectedCategories) {
            val category = pair[0].jsonPrimitive.content
            val expectedSpending = pair[1].jsonObject
            val spending = typical.byCategory.getValue(category)
            assertAmount("$label $category average", expectedSpending.number("average"), spending.average)
            assertEquals("$label $category monthsWithSpending", expectedSpending.whole("monthsWithSpending"), spending.monthsWithSpending)
        }
    }

    private fun assertSuggested(label: String, expected: JsonObject, suggested: Budgets) {
        assertEquals("$label suggested total", expected.numberOrNull("total"), suggested.total)
        val expectedCategories = expected.obj("categories")
        assertEquals("$label suggested categories in order", expectedCategories.keys.toList(), suggested.categories.keys.toList())
        for ((category, limit) in suggested.categories) {
            assertAmount("$label suggested $category", expectedCategories.number(category), limit)
        }
    }
}
