// Builds the databases the patterns, projection and budgets answers were worked out on: the demo,
// or one of the small made-up ones whose files (meta and transactions) the export script wrote
// into the answers (see android/tools/web-answers/finance-scenarios.mjs).

package me.parjanya.fintrack.core

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Budgets
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.RawDatabase
import me.parjanya.fintrack.core.data.RawMeta
import me.parjanya.fintrack.core.data.RawMonthFile
import me.parjanya.fintrack.core.data.RawTransaction
import me.parjanya.fintrack.core.data.assembleRawDatabase
import me.parjanya.fintrack.core.data.buildDatabase
import java.time.LocalDate
import java.time.YearMonth

/**
 * The database a dataset in the answers was worked out on. `input` is null for the demo, otherwise
 * the made-up { meta, txns } the website built its database from.
 */
fun databaseOfDataset(dataset: JsonObject): Database {
    val input = dataset.objOrNull("input") ?: return DemoDatabase.database

    val meta = DatabaseJson.decodeFromString<RawMeta>(input.getValue("meta").toString())
    val transactions = DatabaseJson.decodeFromString<List<RawTransaction>>(input.getValue("txns").toString())
    val raw: RawDatabase = assembleRawDatabase(
        meta = meta,
        monthFiles = listOf(RawMonthFile(month = "", txns = transactions)),
        source = DataSource.DRIVE,
        fetchedAt = "2026-10-16T08:00:00Z",
    )
    return buildDatabase(raw)
}

/** The budgets as the settings hold them ({ total, categories }), in the order the answers list them. */
fun budgetsOf(budgets: JsonObject): Budgets {
    val categories = LinkedHashMap<String, Double>()
    for ((name, limit) in budgets.obj("categories")) {
        categories[name] = limit.toString().toDouble()
    }
    return Budgets(total = budgets.numberOrNull("total"), categories = categories)
}

fun localDateOf(text: String): LocalDate = LocalDate.parse(text)

fun localDateOrNull(text: String?): LocalDate? = text?.let(LocalDate::parse)

fun yearMonthOf(text: String): YearMonth = YearMonth.parse(text)
