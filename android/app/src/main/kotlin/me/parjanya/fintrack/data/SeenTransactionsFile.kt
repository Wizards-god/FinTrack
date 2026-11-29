// The transactions you've already seen, for "12 new since you last looked" (core/data/NewSince.kt).
//
// When the app leaves the screen, the ids of every transaction loaded then are written here, with which data
// they were (the demo or your Drive). Next time, any id that isn't in the list is new. It lives in the app's
// private storage, like the sent-items memory (SentItems.kt), and holds nothing but ids. Signing out
// forgets it.

package me.parjanya.fintrack.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.SeenTransactions
import java.io.File

/** The file as it is written: the data's source by name, and the ids. */
@Serializable
private data class SeenTransactionsOnDisk(
    val source: String = "",
    val ids: List<String> = emptyList(),
)

private val seenJson = Json { ignoreUnknownKeys = true }

class SeenTransactionsFile(context: Context) {
    private val file = File(context.filesDir, "seen-transactions.json")

    /** What was seen last time, or null when nothing has been (the first run, after signing out, or a damaged file). Call off the main thread. */
    @Synchronized
    fun read(): SeenTransactions? {
        if (!file.isFile) return null
        return try {
            val onDisk = seenJson.decodeFromString(SeenTransactionsOnDisk.serializer(), file.readText(Charsets.UTF_8))
            val source = DataSource.entries.firstOrNull { entry -> entry.name == onDisk.source } ?: return null
            SeenTransactions(source, onDisk.ids.toHashSet())
        } catch (_: Exception) {
            null // damaged: the next time the app leaves the screen writes it again
        }
    }

    /** Remembers these as seen, replacing what was there. Written beside the file first, so it is never left half-written. Call off the main thread. */
    @Synchronized
    fun write(seen: SeenTransactions) {
        val text = seenJson.encodeToString(SeenTransactionsOnDisk.serializer(), SeenTransactionsOnDisk(seen.source.name, seen.ids.toList()))
        val incoming = File(file.parentFile, "${file.name}.incoming")
        incoming.writeText(text, Charsets.UTF_8)
        if (!incoming.renameTo(file)) {
            file.delete()
            incoming.renameTo(file)
        }
    }

    /** Forgets it (signing out): it belongs to the account being left. */
    @Synchronized
    fun forget() {
        file.delete()
    }
}
