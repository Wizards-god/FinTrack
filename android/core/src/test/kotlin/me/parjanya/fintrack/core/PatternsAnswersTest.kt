// Checks finance/Patterns.kt against what the website's patterns.js answers for the same data:
// web-answers/patterns.json (the demo plus some small made-up databases).

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.TIME_BANDS
import me.parjanya.fintrack.core.finance.WEEKDAY_NAMES
import me.parjanya.fintrack.core.finance.dailySpending
import me.parjanya.fintrack.core.finance.spendingByWeekday
import me.parjanya.fintrack.core.finance.spendingByWeekdayAndTime
import me.parjanya.fintrack.core.finance.weekdayIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class PatternsAnswersTest {
    private val web = WebAnswers.load("patterns.json")
    private val datasets = web.list("datasets").objects()

    @Test
    fun `the time bands and weekday names are the same`() {
        val expectedBands = web.list("timeBands").objects()
        assertEquals(expectedBands.size, TIME_BANDS.size)
        for ((index, expected) in expectedBands.withIndex()) {
            assertEquals(expected.text("label"), TIME_BANDS[index].label)
            assertEquals(expected.whole("from"), TIME_BANDS[index].from)
            assertEquals(expected.whole("to"), TIME_BANDS[index].to)
        }
        assertEquals(web.list("weekdayNames").texts(), WEEKDAY_NAMES)
    }

    @Test
    fun `the day of the week counts from Monday`() {
        for (expected in web.list("weekdayIndexes").objects()) {
            val date = expected.text("date")
            assertEquals("weekday of $date", expected.whole("index"), weekdayIndex(localDateOf(date)))
        }
    }

    @Test
    fun `the weekday and time-of-day grid matches`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            for (expected in dataset.list("weekdayAndTime").objects()) {
                val label = "${dataset.text("name")} / ${expected.text("subset")}"
                val transactions = transactionsOfSubset(database, dataset, expected.text("subset"))
                val grid = spendingByWeekdayAndTime(database, transactions)

                val result = expected.obj("result")
                assertEquals("$label timedCount", result.whole("timedCount"), grid.timedCount)
                assertEquals("$label untimedCount", result.whole("untimedCount"), grid.untimedCount)
                assertAmount("$label maxTotal", result.number("maxTotal"), grid.maxTotal)

                val expectedRows = result.list("rows").objects()
                assertEquals("$label row count", expectedRows.size, grid.rows.size)
                for ((rowIndex, expectedRow) in expectedRows.withIndex()) {
                    val row = grid.rows[rowIndex]
                    assertEquals("$label weekday", expectedRow.text("weekday"), row.weekday)
                    val expectedCells = expectedRow.list("cells").objects()
                    assertEquals("$label ${row.weekday} cell count", expectedCells.size, row.cells.size)
                    for ((cellIndex, expectedCell) in expectedCells.withIndex()) {
                        val cell = row.cells[cellIndex]
                        assertEquals("$label ${row.weekday} band", expectedCell.text("band"), cell.band)
                        assertAmount("$label ${row.weekday} ${cell.band} total", expectedCell.number("total"), cell.total)
                        assertEquals("$label ${row.weekday} ${cell.band} count", expectedCell.whole("count"), cell.count)
                    }
                }
            }
        }
    }

    @Test
    fun `spending by weekday matches, with and without a range`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            for (expected in dataset.list("weekday").objects()) {
                val from = localDateOrNull(expected.textOrNull("from"))
                val to = localDateOrNull(expected.textOrNull("to"))
                val label = "${dataset.text("name")} / ${expected.text("subset")} / from $from to $to"
                val transactions = transactionsOfSubset(database, dataset, expected.text("subset"))

                val weekdays = spendingByWeekday(database, transactions, from, to)
                val expectedWeekdays = expected.list("result").objects()
                assertEquals("$label weekday count", expectedWeekdays.size, weekdays.size)
                for ((index, expectedWeekday) in expectedWeekdays.withIndex()) {
                    val weekday = weekdays[index]
                    assertEquals("$label weekday name", expectedWeekday.text("weekday"), weekday.weekday)
                    assertAmount("$label ${weekday.weekday} total", expectedWeekday.number("total"), weekday.total)
                    assertEquals("$label ${weekday.weekday} count", expectedWeekday.whole("count"), weekday.count)
                    assertEquals("$label ${weekday.weekday} dayCount", expectedWeekday.whole("dayCount"), weekday.dayCount)
                    assertAmount("$label ${weekday.weekday} averagePerDay", expectedWeekday.number("averagePerDay"), weekday.averagePerDay)
                }
            }
        }
    }

    @Test
    fun `daily spending matches, quiet days included`() {
        for (dataset in datasets) {
            val database = databaseOfDataset(dataset)
            val today = localDateOf(dataset.text("today"))
            for (expected in dataset.list("daily").objects()) {
                val from = localDateOrNull(expected.textOrNull("from"))
                val to = localDateOrNull(expected.textOrNull("to"))
                val label = "${dataset.text("name")} / daily from $from to $to"

                // A range with no end stops on today, as the website's default does.
                val days = if (to == null) dailySpending(database, today, from = from) else dailySpending(database, today, from = from, to = to)
                val expectedDays = expected.list("result").objects()
                assertEquals("$label day count", expectedDays.size, days.size)
                for ((index, expectedDay) in expectedDays.withIndex()) {
                    val day = days[index]
                    assertEquals("$label date", expectedDay.text("date"), day.date.toString())
                    assertAmount("$label ${day.date} total", expectedDay.number("total"), day.total)
                    assertEquals("$label ${day.date} count", expectedDay.whole("count"), day.count)
                }
            }
        }
    }

    /** The transactions of one of the sets the answers were worked out on, in the order the answers list them. */
    private fun transactionsOfSubset(database: Database, dataset: JsonObject, subsetName: String): List<Transaction> {
        val subset = dataset.list("subsets").objects().first { it.text("name") == subsetName }
        return subset.list("transactionIds").texts().map { id -> database.transactionsById.getValue(id) }
    }
}
