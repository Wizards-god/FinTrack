// Builds the small made-up databases that the web-answers sections save next to their answers
// (see android/tools/web-answers/made-up-databases.mjs), so a test can run the Kotlin code on exactly the
// same data the website's code was run on.

package me.parjanya.fintrack.core

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.DatabaseJson
import me.parjanya.fintrack.core.data.PendingChange
import me.parjanya.fintrack.core.data.RawMeta
import me.parjanya.fintrack.core.data.RawMonthFile
import me.parjanya.fintrack.core.data.RawTransaction
import me.parjanya.fintrack.core.data.assembleRawDatabase
import me.parjanya.fintrack.core.data.buildDatabase
import java.time.LocalDate

/** A made-up database as the export script saved it: { name, today, meta, txns, housingIsRegular }. */
class MadeUpDatabase(input: JsonObject, private val pendingChanges: List<PendingChange> = emptyList()) {
    val name: String = input.text("name")

    /** The day the database says it was last synced: "today" for anything that asks referenceDate. */
    val today: LocalDate = LocalDate.parse(input.text("today"))

    val database: Database = build(input)

    private fun build(input: JsonObject): Database {
        val meta = DatabaseJson.decodeFromJsonElement(RawMeta.serializer(), input.getValue("meta"))
        val transactions = DatabaseJson.decodeFromJsonElement(ListSerializer(RawTransaction.serializer()), input.getValue("txns"))
        // The website builds these as demo databases, so referenceDate answers the day the database was last synced.
        val raw = assembleRawDatabase(meta, listOf(RawMonthFile("", transactions)), DataSource.DEMO, fetchedAt = "2026-10-16T08:00:00Z")
        // The setting the website built it with: housing counted as regular spending, or (the default) set apart from it.
        val housingIsRegular = (input["housingIsRegular"] as? JsonPrimitive)?.booleanOrNull ?: false
        return buildDatabase(raw, pendingChanges, housingIsRegular)
    }
}
