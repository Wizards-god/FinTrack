// The database files exactly as the nightly sync writes them to Google Drive: one meta.json, one
// txns-YYYY-MM.json per month, and the app's own app-settings.json.
//
// The files use short keys to stay small ("amt", "acct", "cp"). These classes only describe that
// shape so the JSON can be read. Nothing else in the app uses them: DatabaseBuilder.kt translates
// each one, once, into a record with plain names (Records.kt).

package me.parjanya.fintrack.core.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** How FinTrack reads its JSON: keys it doesn't know are skipped, so a newer sync never breaks an older app. */
val DatabaseJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/** meta.json: accounts, categories, rules, the card's details and the sync log. */
@Serializable
data class RawMeta(
    val schema: Int = 0,
    val updated: String = "",
    val owner: String = "",
    val accounts: List<RawAccount> = emptyList(),
    val external: Map<String, String> = emptyMap(),
    val card: RawCard? = null,
    val months: List<String> = emptyList(),
    val categories: List<RawCategory> = emptyList(),
    val rules: List<RawRule> = emptyList(),
    @SerialName("receipts_pending") val receiptsPending: List<RawPendingReceipt> = emptyList(),
    val log: List<RawLogEntry> = emptyList(),
    val alerts: List<RawAlert> = emptyList(),
    /** Every inbox file the nightly sync has handled, and how it went (see [RawProcessed]). */
    val processed: List<RawProcessed> = emptyList(),
)

@Serializable
data class RawAccount(
    val id: String,
    val name: String = "",
    val inst: String = "",
    val type: String = "",
    val mask: String = "",
    val bal: Double? = null,
    val avail: Double? = null,
    @SerialName("as_of") val asOf: String = "",
    val synced: String = "",
    val limit: Double? = null,
)

@Serializable
data class RawCard(
    val acct: String = "",
    val limit: Double? = null,
    @SerialName("opening_owed") val openingOwed: Double? = null,
    @SerialName("itemized_since") val itemizedSince: String = "",
    val snapshots: List<RawSnapshot> = emptyList(),
    val gaps: List<RawGap?> = emptyList(),
)

@Serializable
data class RawSnapshot(
    val at: String = "",
    val avail: Double? = null,
    val owed: Double = 0.0,
    val file: String = "",
)

@Serializable
data class RawGap(
    val from: String = "",
    val to: String = "",
    val note: String = "",
)

@Serializable
data class RawCategory(
    val name: String,
    val kind: String = "",
    val group: String = "",
)

@Serializable
data class RawRule(
    @SerialName("when") val whenText: String = "",
    @SerialName("then") val thenText: String = "",
    val src: String = "",
)

@Serializable
data class RawPendingReceipt(
    val name: String = "",
    val merchant: String = "",
    val date: String = "",
    val amt: Double? = null,
    val summary: String = "",
    val since: String = "",
    val stale: Boolean = false,
)

@Serializable
data class RawLogEntry(
    val at: String = "",
    val by: String = "",
    val summary: String = "",
)

@Serializable
data class RawAlert(
    val msg: String = "",
)

/**
 * One inbox file the nightly sync has handled (a change from the app, a note, a receipt…).
 * The Drive id of the file is in "file" (not "id"). "result" is "applied" or "couldn't apply: <the line>
 * (<why>)"; older entries hold other free text, so it is read as whatever JSON it is and turned into text
 * when the database is built.
 */
@Serializable
data class RawProcessed(
    val file: String = "",
    val name: String = "",
    val type: String = "",
    val at: String = "",
    val result: JsonElement? = null,
)

/** One txns-YYYY-MM.json file. [n] is the number of transactions its header says it holds (checked by DownloadCheck.kt). */
@Serializable
data class RawMonthFile(
    val month: String = "",
    val txns: List<RawTransaction> = emptyList(),
    val n: Int? = null,
)

@Serializable
data class RawTransaction(
    val id: String = "",
    val acct: String = "",
    val date: String = "",
    val time: String = "",
    val amt: Double = 0.0,
    val merchant: String = "",
    val desc: String = "",
    val kind: String = "",
    val cat: String = "",
    /** The spending category a one-time purchase came from ("Travel"); empty for everything else. */
    val was: String = "",
    val status: String = "",
    val note: String = "",
    val receipt: RawReceipt? = null,
    val flag: RawFlag? = null,
    val split: List<RawSplitPart>? = null,
    val cp: String = "",
    val pair: String = "",
    val src: String = "",
    val by: String = "",
)

@Serializable
data class RawReceipt(
    val file: String = "",
    val name: String = "",
    val summary: String = "",
)

@Serializable
data class RawFlag(
    val type: String = "",
    val msg: String = "",
)

@Serializable
data class RawSplitPart(
    val kind: String = "",
    val cat: String = "",
    val amt: Double = 0.0,
)

/**
 * The files of one database, joined together and not yet translated.
 *
 * `appSettings` is app-settings.json as it was read (budgets, saved searches…). It stays plain JSON
 * here because the settings code reads it piece by piece and has to cope with older shapes.
 */
data class RawDatabase(
    val meta: RawMeta,
    val transactions: List<RawTransaction>,
    val source: DataSource,
    /** When this device downloaded it, as an ISO timestamp ("2026-10-16T08:01:22Z"). */
    val fetchedAt: String,
    /** The Drive folder it came from; empty for the demo. */
    val folderId: String = "",
    val appSettings: JsonElement? = null,
)

/** Where a database came from. */
enum class DataSource {
    /** Your own data, downloaded from Google Drive. */
    DRIVE,

    /** The made-up data that ships with the app. */
    DEMO,
}

/** Thrown when the files can't be a FinTrack database (meta.json missing, or a schema this app doesn't know). */
class UnreadableDatabase(message: String) : Exception(message)

private const val SUPPORTED_SCHEMA = 1

/** Matches "txns-2026-10.json", the name of one month's transactions. */
val MONTH_FILE_NAME = Regex("""^txns-(\d{4}-\d{2})\.json$""")

/** The name of one month's file: "txns-2026-10.json". */
fun monthFileName(month: String): String = "txns-$month.json"

/**
 * Joins meta.json with the month files into one raw database.
 * A transaction id seen twice is only counted once (the first one wins).
 */
fun assembleRawDatabase(
    meta: RawMeta,
    monthFiles: List<RawMonthFile>,
    source: DataSource,
    fetchedAt: String,
    folderId: String = "",
    appSettings: JsonElement? = null,
): RawDatabase {
    if (meta.schema != SUPPORTED_SCHEMA) {
        throw UnreadableDatabase("meta.json is missing or has an unknown schema version.")
    }

    val transactions = mutableListOf<RawTransaction>()
    val seenIds = mutableSetOf<String>()
    for (monthFile in monthFiles) {
        for (transaction in monthFile.txns) {
            if (transaction.id.isEmpty()) continue
            val isNew = seenIds.add(transaction.id)
            if (isNew) transactions.add(transaction)
        }
    }

    return RawDatabase(meta, transactions, source, fetchedAt, folderId, appSettings)
}
