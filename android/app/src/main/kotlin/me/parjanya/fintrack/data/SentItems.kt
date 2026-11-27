// What this phone sent to the FinTrack folder, remembered so a refusal can say what it was.
//
// For every inbox file it handles, the nightly sync notes in meta.processed whether it applied it or not,
// by the file's Drive id. A refusal ("couldn't apply: ... (a purchase can't be moved to Tuition)") is shown
// on Review as "Couldn't apply" with what the change or note was, and Redo. The phone knows what it sent
// (a change's edits, a note's text), so it keeps that here, by Drive id, until the refusal is dismissed or
// the list is full. The same memory as the website's data/failed-edits.js keeps in localStorage.
//
// Also kept here: the refusals you dismissed on this phone (Dismiss on the card). Signing out forgets both.

package me.parjanya.fintrack.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import me.parjanya.fintrack.core.data.SentItem
import java.io.File

/** The newest this many sent items are remembered (the website's MOST_ITEMS_REMEMBERED). */
private const val MOST_ITEMS_REMEMBERED = 100

/** The newest this many dismissals are remembered. */
private const val MOST_DISMISSALS_REMEMBERED = 200

private val memoryJson = Json { ignoreUnknownKeys = true }

/** Everything remembered: what was sent, and which refusals were dismissed. */
data class SentItemsMemory(
    val items: List<SentItem> = emptyList(),
    val dismissed: Set<String> = emptySet(),
)

class SentItems(context: Context) {
    private val sentFile = File(context.filesDir, "sent-items.json")
    private val dismissedFile = File(context.filesDir, "dismissed-failures.json")

    private val mutableMemory = MutableStateFlow(SentItemsMemory(readSent(), readDismissed().toSet()))

    /** What is remembered now, and every change to it from then on. */
    val memory: StateFlow<SentItemsMemory> = mutableMemory.asStateFlow()

    /** Remembers what was sent; one already remembered (by its file id) is left as it is. */
    @Synchronized
    fun remember(sent: List<SentItem>) {
        val current = mutableMemory.value
        val known = current.items.map { item -> item.fileId }.toSet()
        val added = sent.filter { item -> item.fileId.isNotEmpty() && item.fileId !in known }
        if (added.isEmpty()) return

        val items = (current.items + added).takeLast(MOST_ITEMS_REMEMBERED)
        sentFile.writeText(memoryJson.encodeToString(ListSerializer(SentItem.serializer()), items), Charsets.UTF_8)
        mutableMemory.value = current.copy(items = items)
    }

    /** Hides one refusal on this phone. */
    @Synchronized
    fun dismiss(fileId: String) {
        val current = mutableMemory.value
        if (fileId in current.dismissed) return

        val dismissed = (current.dismissed + fileId).toList().takeLast(MOST_DISMISSALS_REMEMBERED)
        dismissedFile.writeText(memoryJson.encodeToString(ListSerializer(String.serializer()), dismissed), Charsets.UTF_8)
        mutableMemory.value = current.copy(dismissed = dismissed.toSet())
    }

    /** Forgets everything (signing out): it belongs to the account being left. */
    @Synchronized
    fun forgetAll() {
        sentFile.delete()
        dismissedFile.delete()
        mutableMemory.value = SentItemsMemory()
    }

    private fun readSent(): List<SentItem> {
        if (!sentFile.isFile) return emptyList()
        return try {
            memoryJson.decodeFromString(ListSerializer(SentItem.serializer()), sentFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            emptyList() // damaged: start again rather than fail
        }
    }

    private fun readDismissed(): List<String> {
        if (!dismissedFile.isFile) return emptyList()
        return try {
            memoryJson.decodeFromString(ListSerializer(String.serializer()), dismissedFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            emptyList()
        }
    }
}