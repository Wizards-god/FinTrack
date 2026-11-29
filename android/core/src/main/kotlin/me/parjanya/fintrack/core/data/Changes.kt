// Changes you make in the app to a transaction: its category, its note, "this looks right", and
// "always put this merchant under that category". The same as public/js/data/changes.js, so the
// website and the phone write exactly the same files and read each other's.
//
// A change is one save; it may hold several edits:
//   { v: 1, madeAt: "2026-11-06T14:03:00.000Z", edits: [
//       { type: "category", transactionId: "demo-0082", category: "Groceries" },
//       { type: "note", transactionId: "demo-0082", note: "Lunch with Sam" },     // note "" clears the note
//       { type: "looks-right", transactionId: "demo-0083" },                       // clears the flag
//       { type: "merchant-category", merchant: "Campus Burrito", category: "Groceries" } ] }
//
// Each change becomes one small .txt in the FinTrack folder ("FinTrack app - Oct 16 Campus Burrito.txt"),
// which the nightly sync applies (runbook step 3e). The file's Drive description holds the change as
// JSON, which is how the apps read pending changes back without downloading anything. Until the nightly
// sync applies it, the change is "pending" and shown on top of the data (withPendingChanges).
//
// This file is the pure part: the format, applying changes on screen, and the file's name and text.
// Keeping the queue, sending and undoing live in the app (app/data/Changes.kt).

package me.parjanya.fintrack.core.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.finance.merchantKey
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The format version written into every change. */
const val CHANGE_FORMAT_VERSION = 1

/** The nightly sync recognises the app's change files by the start of their name… */
const val CHANGE_FILE_NAME_START = "FinTrack app - "

/** …and by the start of their text. */
const val CHANGE_FILE_TEXT_START = "Changes made in the FinTrack app"

/** How many characters of a note are quoted in "Note → …". */
private const val LONGEST_NOTE_SHOWN = 60

/** How long the "about" part of a change file's name may be. */
private const val LONGEST_NAME_IN_FILE_NAME = 60

/** One edit inside a change. The fields are the ones its type uses; the others stay empty. */
data class Edit(
    /** "category", "note", "looks-right" or "merchant-category". */
    val type: String,
    val transactionId: String = "",
    val category: String = "",
    /** For a note edit; empty clears the note. Null when the edit isn't a note edit. */
    val note: String? = null,
    val merchant: String = "",
) {
    companion object {
        fun category(transactionId: String, category: String) = Edit(type = "category", transactionId = transactionId, category = category)
        fun note(transactionId: String, note: String) = Edit(type = "note", transactionId = transactionId, note = note)
        fun looksRight(transactionId: String) = Edit(type = "looks-right", transactionId = transactionId)
        fun merchantCategory(merchant: String, category: String) = Edit(type = "merchant-category", merchant = merchant, category = category)
    }
}

/** One save: the edits it holds, and when it was made (an ISO moment, "2026-11-06T14:03:00.000Z"). */
data class Change(
    val madeAt: String,
    val edits: List<Edit>,
    val version: Int = CHANGE_FORMAT_VERSION,
)

/** A change that hasn't been applied by the nightly sync yet: in Drive (fileId), or only on this phone (localId). */
data class PendingChange(
    val change: Change,
    /** Drive's id for its file once sent; empty until then. */
    val fileId: String = "",
    /** The phone's own id for it while it's only on the phone; empty once sent. */
    val localId: String = "",
    /** True while it's only on this phone. */
    val unsent: Boolean = false,
    /** When the file was created in Drive, or when the change was made. */
    val createdTime: String = "",
) {
    /** The id Undo uses: the phone's own while unsent, otherwise Drive's. */
    val changeId: String get() = localId.ifEmpty { fileId }
}

/** What one pending change did to one transaction, for its detail sheet: "Category → Groceries · Note → …". */
data class PendingOnTransaction(
    val changeId: String,
    val unsent: Boolean,
    val describe: String,
)

/** One line of a pending change, for the Review page. `transactionId` is empty on an "every purchase here" line. */
data class PendingChangeLine(
    val transactionId: String,
    val merchant: String,
    val describe: String,
)

/** A pending change as the Review page lists it. */
data class PendingChangeListEntry(
    val changeId: String,
    val fileId: String,
    val localId: String,
    val unsent: Boolean,
    val madeAt: String,
    val lines: List<PendingChangeLine>,
)

/** The raw transactions with every pending change applied on top, and what each change did. */
data class WithPendingChanges(
    val transactions: List<RawTransaction>,
    /** By transaction id: what each pending change did to it. */
    val pendingByTransaction: Map<String, List<PendingOnTransaction>>,
    val pendingChangeList: List<PendingChangeListEntry>,
)

/* -------------------------------------------------------------------------- */
/* Reading and writing a change as JSON                                       */
/* -------------------------------------------------------------------------- */

/** A change as the JSON the website writes (and keeps in the Drive file's description). */
fun changeToJson(change: Change): JsonObject = buildJsonObject {
    put("v", change.version)
    put("madeAt", change.madeAt)
    put("edits", buildJsonArray {
        for (edit in change.edits) {
            add(buildJsonObject {
                put("type", edit.type)
                when (edit.type) {
                    "merchant-category" -> {
                        put("merchant", edit.merchant)
                        put("category", edit.category)
                    }
                    "category" -> {
                        put("transactionId", edit.transactionId)
                        put("category", edit.category)
                    }
                    "note" -> {
                        put("transactionId", edit.transactionId)
                        put("note", edit.note.orEmpty())
                    }
                    else -> put("transactionId", edit.transactionId)
                }
            })
        }
    })
}

/**
 * A change read from JSON (a Drive file's description, or the phone's queue), or null when it isn't
 * one. Edits that don't make sense are kept as they are and skipped later by [isWellFormedEdit],
 * as the website does.
 */
fun changeFromJson(element: JsonElement?): Change? {
    val fields = element as? JsonObject ?: return null
    val edits = fields["edits"] as? JsonArray ?: return null
    return Change(
        madeAt = textOf(fields["madeAt"]) ?: "",
        version = (fields["v"] as? JsonPrimitive)?.content?.toIntOrNull() ?: CHANGE_FORMAT_VERSION,
        edits = edits.mapNotNull { item ->
            val edit = item as? JsonObject ?: return@mapNotNull null
            Edit(
                type = textOf(edit["type"]) ?: "",
                transactionId = textOf(edit["transactionId"]) ?: "",
                category = textOf(edit["category"]) ?: "",
                note = textOf(edit["note"]),
                merchant = textOf(edit["merchant"]) ?: "",
            )
        },
    )
}

/** A JSON string's text, or null when it isn't a string. */
private fun textOf(element: JsonElement?): String? {
    val primitive = element as? JsonPrimitive ?: return null
    return if (primitive.isString) primitive.content else null
}

/* -------------------------------------------------------------------------- */
/* Applying pending changes on screen                                         */
/* -------------------------------------------------------------------------- */

/** True for an edit with the pieces its type needs. Files in Drive could say anything. */
fun isWellFormedEdit(edit: Edit): Boolean = when (edit.type) {
    "category" -> edit.transactionId.isNotBlank() && edit.category.isNotBlank()
    "note" -> edit.transactionId.isNotBlank() && edit.note != null
    "looks-right" -> edit.transactionId.isNotBlank()
    "merchant-category" -> edit.merchant.isNotBlank() && edit.category.isNotBlank()
    else -> false
}

/**
 * Which kinds of category a transaction may be moved to (see finance/Kinds.kt). Empty means its category
 * can't be changed in the app: transfers, card payments, investing and tuition are about moving money,
 * and a split already names its own categories.
 *   a purchase (money out)                          → spending categories, or One-time
 *   money in (income, Family Support or a refund)  → Family Support, income categories, spending (it becomes a refund) or One-time
 * The same as allowedCategoryKinds in public/js/data/records.js.
 */
fun allowedCategoryKinds(kind: Kind, amount: Double, isSplit: Boolean): List<Kind> {
    if (isSplit) return emptyList()
    if (amount < 0 && kind in setOf(Kind.SPEND, Kind.ONE_OFF)) return listOf(Kind.SPEND, Kind.ONE_OFF)
    if (amount > 0 && kind in setOf(Kind.SPEND, Kind.REFUND, Kind.FAMILY, Kind.INCOME, Kind.ONE_OFF)) {
        return listOf(Kind.FAMILY, Kind.INCOME, Kind.SPEND, Kind.ONE_OFF)
    }
    return emptyList()
}

/** The same rule for a built transaction. */
fun allowedCategoryKinds(transaction: Transaction): List<Kind> = allowedCategoryKinds(transaction.kind, transaction.amount, transaction.split != null)

/**
 * The raw transactions with every pending change applied on top, so a new category or note shows up
 * straight away, and a record of what each change did. Never changes the list it's given.
 * Edits that don't fit are skipped quietly: a transaction that no longer exists, a category that was
 * removed, a split transaction.
 *
 * @param categories the database's categories (name → its kind on the wire, "spend", "family"…)
 */
fun withPendingChanges(transactions: List<RawTransaction>, categories: List<RawCategory>, pendingChanges: List<PendingChange>): WithPendingChanges {
    val categoryKinds = categoriesWithOneTime(categories).associate { category -> category.name to category.kind }
    val updated = transactions.toMutableList()
    val indexById = HashMap<String, Int>()
    transactions.forEachIndexed { index, transaction -> indexById[transaction.id] = index }

    val pendingByTransaction = LinkedHashMap<String, MutableList<PendingOnTransaction>>()
    val pendingChangeList = mutableListOf<PendingChangeListEntry>()

    for (pending in pendingChanges) {
        val edits = pending.change.edits.filter(::isWellFormedEdit)
        val changeId = pending.changeId
        val describedByTransaction = LinkedHashMap<Int, MutableList<String>>()
        val lines = mutableListOf<PendingChangeLine>()

        for (edit in edits) {
            if (edit.type == "merchant-category") {
                val description = describeEdit(edit)
                for (index in indexesOfMerchantsPurchases(updated, edit.merchant)) {
                    val changed = applyCategory(updated[index], edit.category, categoryKinds)
                    if (changed != null) {
                        updated[index] = changed
                        describedByTransaction.getOrPut(index) { mutableListOf() }.add(description)
                    }
                }
                lines.add(PendingChangeLine(transactionId = "", merchant = edit.merchant, describe = description))
                continue
            }

            val index = indexById[edit.transactionId] ?: continue // that transaction isn't in the data (any more)
            val changed = applyEditToTransaction(updated[index], edit, categoryKinds) ?: continue
            updated[index] = changed
            describedByTransaction.getOrPut(index) { mutableListOf() }.add(describeEdit(edit))
            lines.add(PendingChangeLine(transactionId = edit.transactionId, merchant = "", describe = describeEdit(edit)))
        }

        // One entry per change on each transaction it touched, so the sheet shows one Undo per change.
        for ((index, descriptions) in describedByTransaction) {
            pendingByTransaction.getOrPut(updated[index].id) { mutableListOf() }
                .add(PendingOnTransaction(changeId = changeId, unsent = pending.unsent, describe = descriptions.joinToString(" · ")))
        }

        if (lines.isNotEmpty()) {
            pendingChangeList.add(
                PendingChangeListEntry(
                    changeId = changeId,
                    fileId = pending.fileId,
                    localId = pending.localId,
                    unsent = pending.unsent,
                    madeAt = pending.change.madeAt.ifEmpty { pending.createdTime },
                    lines = lines,
                ),
            )
        }
    }

    return WithPendingChanges(updated, pendingByTransaction, pendingChangeList)
}

/** The indexes of every purchase and refund at one merchant (split transactions are left alone). */
private fun indexesOfMerchantsPurchases(transactions: List<RawTransaction>, merchant: String): List<Int> {
    val wantedKey = merchantKey(merchant)
    val indexes = mutableListOf<Int>()
    transactions.forEachIndexed { index, transaction ->
        val isPurchaseOrRefund = Kind.fromWireName(transaction.kind).isSpending && transaction.split.isNullOrEmpty()
        if (isPurchaseOrRefund && merchantKey(transaction.merchant) == wantedKey) indexes.add(index)
    }
    return indexes
}

/** Applies one edit (not a merchant one) to a transaction. The changed copy, or null when nothing changed. */
private fun applyEditToTransaction(transaction: RawTransaction, edit: Edit, categoryKinds: Map<String, String>): RawTransaction? {
    return when (edit.type) {
        "category" -> applyCategory(transaction, edit.category, categoryKinds)
        "note" -> {
            val note = edit.note.orEmpty().trim()
            if (note == transaction.note) null else transaction.copy(note = note)
        }
        "looks-right" -> if (transaction.flag == null) null else transaction.copy(flag = null)
        else -> null
    }
}

/**
 * Moves a transaction to another category and sets its kind to match: a spending category makes it
 * spending, or a refund when the money came in; the other categories (Family Support, income…) carry
 * their own kind. The changed copy, or null when nothing changed.
 *
 * One-time works in both directions. Moving a purchase INTO One-time remembers the spending category it
 * came from (`was`), so it can show "One-time · was Travel". Moving it OUT again drops that note, and the
 * category you pick decides the kind (spend, or refund when the money came in).
 */
private fun applyCategory(transaction: RawTransaction, categoryName: String, categoryKinds: Map<String, String>): RawTransaction? {
    val categoryKind = categoryKinds[categoryName] ?: return null
    if (categoryKind.isEmpty() || transaction.cat == categoryName) return null

    val allowed = allowedCategoryKinds(Kind.fromWireName(transaction.kind), transaction.amt, !transaction.split.isNullOrEmpty())
    if (Kind.fromWireName(categoryKind) !in allowed) return null

    val wasOneTime = Kind.fromWireName(transaction.kind) == Kind.ONE_OFF
    val becomesOneTime = Kind.fromWireName(categoryKind) == Kind.ONE_OFF
    val comesFromSpending = categoryKinds[transaction.cat] == "spend"
    val newWas = when {
        becomesOneTime && !wasOneTime && comesFromSpending -> transaction.cat
        becomesOneTime -> transaction.was // already one-time (or came from something that isn't spending): keep what's there
        else -> "" // leaving One-time (or never was): the note means nothing any more
    }

    val newKind = if (categoryKind == "spend" && transaction.amt > 0) "refund" else categoryKind
    return transaction.copy(cat = categoryName, kind = newKind, was = newWas, by = "user")
}

/** What an edit did, in a few words, for the sheet and the Review page: "Category → Groceries". */
fun describeEdit(edit: Edit): String = when (edit.type) {
    "category" -> "Category → ${edit.category}"
    "note" -> {
        val note = edit.note.orEmpty().trim()
        if (note.isNotEmpty()) "Note → ${shortened(note, LONGEST_NOTE_SHOWN)}" else "Note cleared"
    }
    "looks-right" -> "Marked as looking right"
    "merchant-category" -> "Always → ${edit.category}"
    else -> ""
}

/** Text cut to [longest] characters with "…" (counted in UTF-16 units, as JavaScript counts). */
private fun shortened(text: String, longest: Int): String = if (text.length <= longest) text else text.substring(0, longest - 1) + "…"

/**
 * A note as the database can hold it. The nightly sync never stores a double quote or a backslash in a
 * value, so they become ' and / before the note is shown or sent.
 */
fun cleanNote(text: String): String = text.trim().replace("\"", "'").replace("\\", "/")

/* -------------------------------------------------------------------------- */
/* The file Drive gets                                                        */
/* -------------------------------------------------------------------------- */

/** What the file needs to know about a transaction to name it: its day, merchant and amount. */
data class TransactionForFile(
    val date: LocalDate,
    val merchant: String,
    val amount: Double,
)

/** A transaction as one short piece of text: "Aug 31 · Alex (Zelle) · +$28.00". */
fun transactionSummary(transaction: TransactionForFile): String {
    return "${formatShortDate(transaction.date)} · ${transaction.merchant} · ${formatSignedMoney(transaction.amount)}"
}

private val WHEN_DAY = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val WHEN_TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/** "Nov 6, 2026 at 2:03 pm", in [zone]. */
private fun whenText(madeAt: String, zone: ZoneId): String {
    val moment = runCatching { Instant.parse(madeAt) }.getOrNull() ?: return "an unknown time"
    val local = moment.atZone(zone)
    return "${local.format(WHEN_DAY)} at ${local.format(WHEN_TIME).lowercase()}"
}

/** What one edit asks for, written the way an override note line asks for it. */
private fun instructionFor(edit: Edit): String = when (edit.type) {
    "category", "merchant-category" -> "category: ${edit.category}"
    "note" -> {
        val note = edit.note.orEmpty().trim()
        if (note.isNotEmpty()) "note: $note" else "clear the note"
    }
    "looks-right" -> "looks right, clear the flag"
    else -> ""
}

/**
 * The text inside the change file. The nightly sync reads it, and so can you:
 *
 *   Changes made in the FinTrack app on Nov 6, 2026 at 2:03 pm. Apply each line exactly like an override note line.
 *   [id demo-0082] Oct 16 · Campus Burrito · −$13.14 → category: Groceries
 *   [merchant Campus Burrito] every purchase here, past and future → category: Groceries
 *
 * @param findTransaction a transaction's day, merchant and amount by id, or null when it isn't known
 * @param zone the time zone "at 2:03 pm" is written in (the phone's)
 */
fun changeFileText(change: Change, findTransaction: (String) -> TransactionForFile?, zone: ZoneId = ZoneId.systemDefault()): String {
    val lines = mutableListOf("$CHANGE_FILE_TEXT_START on ${whenText(change.madeAt, zone)}. Apply each line exactly like an override note line.")
    for (edit in change.edits.filter(::isWellFormedEdit)) {
        if (edit.type == "merchant-category") {
            lines.add("[merchant ${edit.merchant}] every purchase here, past and future → ${instructionFor(edit)}")
            continue
        }
        val summary = findTransaction(edit.transactionId)?.let { transaction -> "${transactionSummary(transaction)} " }.orEmpty()
        lines.add("[id ${edit.transactionId}] $summary→ ${instructionFor(edit)}")
    }
    return lines.joinToString("\n")
}

private val AWKWARD_CHARACTERS = Regex("[\\\\/:*?\"<>|\r\n]+")
private val RUNS_OF_SPACE = Regex("\\s+")

/** e.g. "FinTrack app - Oct 16 Campus Burrito.txt", named after the first thing the change is about. */
fun changeFileName(change: Change, findTransaction: (String) -> TransactionForFile?): String {
    val firstEdit = change.edits.firstOrNull(::isWellFormedEdit)

    var about = runCatching { formatShortDate(LocalDate.parse(change.madeAt.take(10))) }.getOrDefault("")
    if (firstEdit?.type == "merchant-category") {
        about = "Always ${firstEdit.merchant}"
    } else if (firstEdit != null) {
        val transaction = findTransaction(firstEdit.transactionId)
        if (transaction != null) about = "${formatShortDate(transaction.date)} ${transaction.merchant}"
    }
    val tidy = about.replace(AWKWARD_CHARACTERS, " ").replace(RUNS_OF_SPACE, " ").trim()
    return "$CHANGE_FILE_NAME_START${shortened(tidy, LONGEST_NAME_IN_FILE_NAME)}.txt"
}

/* -------------------------------------------------------------------------- */
/* Checking a change before it's saved                                        */
/* -------------------------------------------------------------------------- */

/**
 * The reason a change can't be saved, or "" when it's fine. [database] already has the pending
 * changes on it, so a second "Looks right" is refused rather than sending an empty change.
 */
fun problemWith(change: Change, database: Database): String {
    if (change.edits.isEmpty()) return "There's nothing to save."
    for (edit in change.edits) {
        if (!isWellFormedEdit(edit)) return "That change isn't complete."
        if (edit.category.isNotEmpty() && edit.category !in database.categories) return "That category doesn't exist any more."
        if (edit.transactionId.isNotEmpty() && edit.transactionId !in database.transactionsById) return "That transaction isn't in your data any more."

        // A category change has to be one this transaction is allowed to make (a split, say, can't be moved),
        // or applying it would skip it silently while the app said it was saved.
        if (edit.type == "category") {
            val transaction = database.transactionsById.getValue(edit.transactionId)
            val kindWanted = database.categories[edit.category]?.kind
            if (kindWanted !in allowedCategoryKinds(transaction)) return "That purchase can't be moved to that category."
        }
        if (edit.type == "merchant-category" && database.categories[edit.category]?.kind != Kind.SPEND) {
            return "Only a spending category can be used for every purchase at a place."
        }
        if (edit.type == "looks-right" && database.transactionsById[edit.transactionId]?.flag == null) {
            return "That's already marked as looking right."
        }
    }
    return ""
}

/** A change's JSON wrapper kept on the phone: the queue entry. */
@Serializable
data class QueuedChange(
    val localId: String,
    val createdTime: String,
    @SerialName("change") val changeJson: JsonElement,
)
