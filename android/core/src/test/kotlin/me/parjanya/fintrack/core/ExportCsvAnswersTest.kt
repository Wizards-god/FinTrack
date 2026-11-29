// Checks the CSV export (export/TransactionsCsv.kt) against what the website's transactions-csv.js
// writes for the same data: web-answers/export-csv.json. The whole file's text must be the same,
// character for character (byte-order mark, quoting, line ends and all), and so must its name.

package me.parjanya.fintrack.core

import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.export.CSV_COLUMNS
import me.parjanya.fintrack.core.export.ReportPeriod
import me.parjanya.fintrack.core.export.csvFileName
import me.parjanya.fintrack.core.export.transactionsCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ExportCsvAnswersTest {
    private val web = WebAnswers.load("export-csv.json")

    /** The website's period object ({ mode: 'month', month: '2026-10' } and so on) as a [ReportPeriod]. */
    private fun periodOf(period: JsonObject): ReportPeriod = when (val mode = period.text("mode")) {
        "month" -> ReportPeriod.Month(YearMonth.parse(period.text("month")))
        "year" -> ReportPeriod.WholeYear(period.text("year").toInt())
        "all" -> ReportPeriod.AllTime
        "range" -> ReportPeriod.Range(LocalDate.parse(period.text("from")), LocalDate.parse(period.text("to")))
        else -> error("Unknown period mode $mode")
    }

    /** Every export the website made for one database, made again in Kotlin and compared whole. */
    private fun checkExports(what: String, database: Database, exports: List<JsonObject>) {
        assertTrue("$what: some exports to check", exports.isNotEmpty())
        for (expected in exports) {
            val period = periodOf(expected.obj("period"))
            assertEquals("$what $period: file name", expected.text("fileName"), csvFileName(period))
            assertEquals("$what $period: CSV", expected.text("csv"), transactionsCsv(database, period))
        }
    }

    @Test
    fun `the demo's months, year, all time and custom ranges give the website's CSV`() {
        checkExports("demo", DemoDatabase.database, web.list("demo").objects())
    }

    @Test
    fun `made-up databases with every awkward case give the website's CSV`() {
        for (madeUp in web.list("madeUp").objects()) {
            val made = MadeUpDatabase(madeUp.obj("input"))
            checkExports(made.name, made.database, madeUp.list("exports").objects())
        }
    }

    @Test
    fun `an empty period is the byte-order mark and the header row`() {
        val empty = transactionsCsv(DemoDatabase.database, ReportPeriod.Range(LocalDate.of(2030, 1, 1), LocalDate.of(2030, 1, 31)))
        assertEquals("\uFEFF" + CSV_COLUMNS.joinToString(",") + "\r\n", empty)
    }
}
