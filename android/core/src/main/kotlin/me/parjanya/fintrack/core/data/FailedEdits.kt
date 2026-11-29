// Changes and notes the nightly sync couldn't apply. The same logic as public/js/data/failed-edits.js.
//
// For every inbox file it handles, the nightly sync writes an entry in meta.processed (ProcessedFile):
// "result" is "applied" or "couldn't apply: <the line> (<why>)". Older entries may hold other free text, so
// anything that doesn't start with "couldn't apply" counts as applied.
//
// Review shows each refusal in a "Couldn't apply" card with Redo and Dismiss. To say what a change or note
// was, and to be able to redo it, the phone remembers what it sent (SentItem, keyed by the file's Drive id).
// A refusal for a file the phone doesn't remember (sent from the website, or dropped in the folder by hand)
// still shows, named after its file, but it has no Redo.
//
// This file is the pure part. Remembering what was sent, and Dismiss, are kept by the app (data/SentItems.kt).

package me.parjanya.fintrack.core.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.parseTimestamp
import java.time.Duration

private const val FAILURE_PREFIX = "couldn't apply"

/** The kinds of inbox file that came from this app (or a note), so a refusal is worth showing even if the phone doesn't remember it. */
private val TYPES_FROM_THE_APP_OR_A_NOTE = listOf("app_change", "override")

/** A refusal stays this many days, counted back from the sync that wrote the data (so the demo keeps its example). */
private const val DAYS_A_REFUSAL_STAYS = 14L

/** How much of a note's first line is quoted to say which note it was. */
private const val LONGEST_NOTE_QUOTED = 60

/** What kind of thing the phone sent, as it is written in the file that remembers it. */
const val SENT_KIND_CHANGE = "change"
const val SENT_KIND_NOTE = "note"

/**
 * Something this phone sent to the FinTrack folder, remembered by the Drive file's id so a refusal can say
 * what it was and offer Redo. A change keeps its JSON ([change]); a note keeps its text.
 */
@Serializable
data class SentItem(
    val fileId: String,
    /** [SENT_KIND_CHANGE] or [SENT_KIND_NOTE]. */
    val kind: String,
    /** "Campus Burrito, Oct 16 → Groceries", or the note's first line. */
    val title: String,
    val change: JsonElement? = null,
    val text: String = "",
)

/** What a refused file was, as far as the phone knows. */
enum class FailedKind {
    CHANGE,
    NOTE,

    /** Not remembered: it can be dismissed but not redone. */
    UNKNOWN,
}

/** One "Couldn't apply" card entry. */
data class FailedEdit(
    val fileId: String,
    val title: String,
    /** Why, in the nightly sync's words: "a purchase can't be moved to Tuition". */
    val reason: String,
    val kind: FailedKind,
    /** The change to queue again, for a remembered change; null otherwise. */
    val change: Change?,
    /** The note's text, for a remembered note; empty otherwise. */
    val text: String,
    /** When the sync handled it, for putting the newest first. */
    val at: String,
)

/* -------------------------------------------------------------------------- */
/* What the phone sent                                                        */
/* -------------------------------------------------------------------------- */

/** "Campus Burrito, Oct 16 → Groceries": what a change did to one transaction, or to a merchant. */
private fun describeEditForRedo(edit: Edit, findTransaction: (String) -> TransactionForFile?): String {
    val answer = when (edit.type) {
        "category", "merchant-category" -> edit.category
        "note" -> if (edit.note.isNullOrEmpty()) "note cleared" else "new note"
        "looks-right" -> "looks right"
        else -> "changed"
    }

    if (edit.type == "merchant-category") return "Always ${edit.merchant} → $answer"
    val transaction = findTransaction(edit.transactionId) ?: return "A transaction → $answer"
    return "${transaction.merchant}, ${formatShortDate(transaction.date)} → $answer"
}

/** What a change was, for the card: one phrase per edit, joined with "; ". */
fun titleOfChange(change: Change, findTransaction: (String) -> TransactionForFile?): String {
    return change.edits.joinToString("; ") { edit -> describeEditForRedo(edit, findTransaction) }
}

/** The first line of a note, shortened, to say which note it was. */
fun titleOfNote(text: String): String {
    val firstLine = text.trim().lines().first()
    return if (firstLine.length <= LONGEST_NOTE_QUOTED) firstLine else firstLine.take(LONGEST_NOTE_QUOTED - 1) + "…"
}

/* -------------------------------------------------------------------------- */
/* What was refused                                                           */
/* -------------------------------------------------------------------------- */

private fun isRefusal(processedFile: ProcessedFile): Boolean = processedFile.result.trim().lowercase().startsWith(FAILURE_PREFIX)

/** The reason out of "couldn't apply: <the line> (<why>)": the last bracketed part, or everything after the colon. */
private fun reasonFrom(result: String): String {
    val afterColon = result.replace(Regex("""^[^:]*:\s*"""), "").trim()
    val bracketed = Regex("""\(([^()]*)\)\s*$""").find(afterColon)
    return if (bracketed != null) bracketed.groupValues[1] else afterColon
}

/** "FinTrack app - Oct 16 Campus Burrito.txt" → "Oct 16 Campus Burrito". */
private fun nameWithoutDecoration(fileName: String): String {
    return fileName.replace(Regex("^FinTrack app - "), "").replace(Regex("""\.txt$"""), "")
}

/**
 * The refusals to show on Review, newest first.
 *
 * @param remembered what this phone sent (a refusal for one of these can say what it was, and be redone)
 * @param dismissed Drive ids of refusals you dismissed on this phone
 */
fun failedEdits(database: Database, remembered: List<SentItem>, dismissed: Set<String>): List<FailedEdit> {
    val rememberedByFile = remembered.associateBy { item -> item.fileId }
    val lastSync = parseTimestamp(database.lastSyncAt)
    val oldestAllowed = lastSync?.minus(Duration.ofDays(DAYS_A_REFUSAL_STAYS))

    val items = mutableListOf<FailedEdit>()
    for (processedFile in database.processed) {
        if (!isRefusal(processedFile) || processedFile.fileId.isEmpty() || processedFile.fileId in dismissed) continue
        val processedAt = parseTimestamp(processedFile.at)
        if (oldestAllowed != null && processedAt != null && processedAt.isBefore(oldestAllowed)) continue

        val known = rememberedByFile[processedFile.fileId]
        if (known == null && processedFile.type !in TYPES_FROM_THE_APP_OR_A_NOTE) continue

        items.add(
            FailedEdit(
                fileId = processedFile.fileId,
                title = known?.title?.ifEmpty { null } ?: nameWithoutDecoration(processedFile.name).ifEmpty { "A change" },
                reason = reasonFrom(processedFile.result),
                kind = when (known?.kind) {
                    SENT_KIND_CHANGE -> FailedKind.CHANGE
                    SENT_KIND_NOTE -> FailedKind.NOTE
                    else -> FailedKind.UNKNOWN
                },
                change = known?.change?.let(::changeFromJson),
                text = known?.text.orEmpty(),
                at = processedFile.at,
            ),
        )
    }
    return items.sortedByDescending { item -> item.at }
}
