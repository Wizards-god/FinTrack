// Checks the streaks (finance/Streaks.kt) against what the website's own code answers
// (web-answers/streaks.json): for the demo on many days, and for small made-up histories that reach the
// branches the demo doesn't (a stale sync, card gaps, refund-only days, split purchases, a leap year,
// a year boundary, ties between categories).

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
import me.parjanya.fintrack.core.finance.CategoryStreak
import me.parjanya.fintrack.core.finance.DayStatus
import me.parjanya.fintrack.core.finance.StreakHistory
import me.parjanya.fintrack.core.finance.StreakRun
import me.parjanya.fintrack.core.finance.categoryStreaks
import me.parjanya.fintrack.core.finance.isStreakDay
import me.parjanya.fintrack.core.finance.lastCompleteDay
import me.parjanya.fintrack.core.finance.lastStreakDayIn
import me.parjanya.fintrack.core.finance.streakHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StreaksAnswersTest {
    private val web = WebAnswers.load("streaks.json")

    @Test
    fun `the four statuses count toward a streak the same way`() {
        val answers = web.list("isStreakDay").objects()
        assertEquals(4, answers.size)
        for (answer in answers) {
            val status = DayStatus.entries.first { it.wireName == answer.text("status") }
            assertEquals("isStreakDay(${status.wireName})", answer.flag("value"), isStreakDay(status))
        }
    }

    @Test
    fun `the demo gives the same streaks on every day`() {
        val runs = web.list("demoRuns").objects() + web.list("demoExtraRuns").objects()
        assertTrue("the answers should hold many days", runs.size > 40)

        for (run in runs) {
            assertRun("demo", DemoDatabase.database, run)
        }
    }

    @Test
    fun `the demo has spent, no-spend and unknown days to compare`() {
        val statuses = web.list("demoRuns").objects()
            .flatMap { run -> run.obj("all").obj("history").list("days").objects() }
            .map { day -> day.text("status") }
            .toSet()
        assertTrue(statuses.containsAll(listOf("spent", "no-spend", "unknown")))
    }

    @Test
    fun `made-up histories give the same streaks`() {
        val scenarios = web.list("scenarios").objects()
        assertTrue("the answers should hold many scenarios", scenarios.size > 40)

        for (scenario in scenarios) {
            val name = scenario.text("name")
            val database = streaksDatabaseFrom(scenario.obj("input"))
            for (run in scenario.list("runs").objects()) {
                assertRun(name, database, run)
            }
        }
    }

    @Test
    fun `the made-up histories reach every status, both limits and the month counts`() {
        val histories = web.list("scenarios").objects()
            .flatMap { scenario -> scenario.list("runs").objects() }
            .flatMap { run -> listOf(run.obj("all")) + run.list("perCategory").objects() }
            .map { answer -> answer.obj("history") }

        val statuses = histories.flatMap { history -> history.list("days").objects() }.map { day -> day.text("status") }.toSet()
        assertEquals(setOf("spent", "no-spend", "bills-only", "unknown"), statuses)

        assertEquals(setOf("card", "sync"), histories.map { it.text("limitedBy") }.toSet())
        assertTrue(histories.any { it.textOrNull("monthCountedThrough") == null && it.list("days").isNotEmpty() })
        assertTrue(histories.any { it.numberOrNull("noSpendLastMonthSamePoint") == null && it.textOrNull("monthCountedThrough") != null })
        assertTrue(histories.any { it.numberOrNull("noSpendLastMonthSamePoint") != null })
        assertTrue(histories.any { it.list("days").isEmpty() })
    }

    /** Checks everything the website answered for one database on one day. */
    private fun assertRun(name: String, database: Database, run: JsonObject) {
        val today = LocalDate.parse(run.text("today"))
        val label = "$name on $today"

        assertEquals("$label lastCompleteDay", run.text("lastCompleteDay"), lastCompleteDay(database, today).toString())

        val all = run.obj("all")
        val allHistory = streakHistory(database, today)
        assertHistory("$label all spending", all.obj("history"), allHistory)
        assertEquals("$label lastStreakDayIn", all.textOrNull("lastStreakDay"), lastStreakDayIn(allHistory)?.toString())

        for (answer in run.list("perCategory").objects()) {
            val category = answer.text("category")
            val history = streakHistory(database, today, category)
            assertHistory("$label category $category", answer.obj("history"), history)
            assertEquals("$label category $category lastStreakDayIn", answer.textOrNull("lastStreakDay"), lastStreakDayIn(history)?.toString())
        }

        assertCategoryStreaks(label, run.list("categoryStreaks").objects(), categoryStreaks(database, today))
    }

    private fun assertHistory(label: String, expected: JsonObject, actual: StreakHistory) {
        assertEquals("$label knownThrough", expected.text("knownThrough"), actual.knownThrough.toString())
        assertEquals("$label limitedBy", expected.text("limitedBy"), actual.limitedBy.wireName)
        assertEquals("$label monthCountedThrough", expected.textOrNull("monthCountedThrough"), actual.monthCountedThrough?.toString())
        assertEquals("$label noSpendThisMonth", expected.whole("noSpendThisMonth"), actual.noSpendThisMonth)
        assertEquals("$label noSpendLastMonthSamePoint", expected.numberOrNull("noSpendLastMonthSamePoint")?.toInt(), actual.noSpendLastMonthSamePoint)
        assertEquals("$label lastSpentDate", expected.textOrNull("lastSpentDate"), actual.lastSpentDate?.toString())
        assertStreakRun(label, "current", expected.obj("current"), actual.current)
        assertStreakRun(label, "best", expected.obj("best"), actual.best)

        val expectedDays = expected.list("days").objects()
        assertEquals("$label number of days", expectedDays.size, actual.days.size)
        for ((index, expectedDay) in expectedDays.withIndex()) {
            val day = actual.days[index]
            assertEquals("$label day $index date", expectedDay.text("date"), day.date.toString())
            assertEquals("$label ${day.date} status", expectedDay.text("status"), day.status.wireName)
            assertAmount("$label ${day.date} total", expectedDay.number("total"), day.total)
            assertEquals("$label ${day.date} count", expectedDay.whole("count"), day.count)
        }
    }

    private fun assertStreakRun(label: String, which: String, expected: JsonObject, actual: StreakRun) {
        assertEquals("$label $which length", expected.whole("length"), actual.length)
        assertEquals("$label $which from", expected.textOrNull("from"), actual.from?.toString())
        assertEquals("$label $which to", expected.textOrNull("to"), actual.to?.toString())
        if (actual.length == 0) {
            assertNull("$label $which from of an empty run", actual.from)
            assertNull("$label $which to of an empty run", actual.to)
        }
    }

    private fun assertCategoryStreaks(label: String, expected: List<JsonObject>, actual: List<CategoryStreak>) {
        assertEquals("$label category streaks in order", expected.map { it.text("category") }, actual.map { it.category })
        for ((index, expectedRow) in expected.withIndex()) {
            val row = actual[index]
            val what = "$label ${row.category}"
            assertEquals("$what group", expectedRow.text("group"), row.group)
            assertStreakRun(what, "current", expectedRow.obj("current"), row.current)
            assertStreakRun(what, "best", expectedRow.obj("best"), row.best)
            assertEquals("$what lastSpentDate", expectedRow.textOrNull("lastSpentDate"), row.lastSpentDate?.toString())
        }
    }

    /** Builds a made-up database from the same { meta, txns } the website was given. */
    private fun streaksDatabaseFrom(input: JsonObject): Database {
        val meta = DatabaseJson.decodeFromJsonElement<RawMeta>(input.getValue("meta"))
        val transactions = DatabaseJson.decodeFromJsonElement<List<RawTransaction>>(input.getValue("txns"))
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile(txns = transactions)), DataSource.DRIVE, input.text("fetchedAt"))
        return buildDatabase(raw)
    }
}
