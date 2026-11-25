// The edits made on this phone that haven't reached Drive yet, kept in the app's private storage:
//   changes   a transaction's category, note, "looks right", "always for this place" (core/data/Changes.kt)
//   settings  budgets, items marked as fine, subscription decisions, saved searches (core/data/SettingsChanges.kt)
// Your Drive data and the demo each have their own queues, so nothing from the demo can ever be sent.
//
// Also kept here: the change files already in Drive that the nightly sync hasn't applied yet (listed at
// each sync, so they show on screen offline too), and files you undid that couldn't be trashed yet.

package me.parjanya.fintrack.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import me.parjanya.fintrack.core.data.Change
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.PendingChange
import me.parjanya.fintrack.core.data.QueuedChange
import me.parjanya.fintrack.core.data.SettingsChange
import me.parjanya.fintrack.core.data.changeFromJson
import me.parjanya.fintrack.core.data.changeToJson
import java.io.File
import java.util.UUID

private val queueJson = Json { ignoreUnknownKeys = true }

/** A change file in Drive that the nightly sync hasn't applied yet, as kept on the phone. */
@Serializable
private data class SentChange(
    val fileId: String,
    val createdTime: String,
    val change: JsonElement,
    /** The id it had while it waited on this phone, so an Undo button drawn then can still find it. */
    val localId: String = "",
)

class EditQueues(context: Context) {
    private val folder = File(context.filesDir, "edits").apply { mkdirs() }

    /** Goes up by one every time something here changes, so the screen knows to rebuild. */
    private val mutableVersion = MutableStateFlow(0)
    val version: StateFlow<Int> = mutableVersion.asStateFlow()

    private fun changesFile(source: DataSource) = File(folder, "changes-${source.name.lowercase()}.json")
    private fun settingsFile(source: DataSource) = File(folder, "settings-${source.name.lowercase()}.json")
    private val sentFile = File(folder, "sent-changes.json")
    private val toTrashFile = File(folder, "files-to-trash.json")

    /* ---------------------------------------------------------------------- */
    /* Changes waiting on this phone                                          */
    /* ---------------------------------------------------------------------- */

    /** The changes waiting on this phone for [source], oldest first, as pending changes. */
    @Synchronized
    fun queuedChanges(source: DataSource): List<PendingChange> {
        return readQueuedChanges(source).mapNotNull { queued ->
            val change = changeFromJson(queued.changeJson) ?: return@mapNotNull null
            PendingChange(change = change, localId = queued.localId, unsent = true, createdTime = queued.createdTime)
        }
    }

    /** Keeps a new change on this phone. Answers its local id. */
    @Synchronized
    fun addChange(source: DataSource, change: Change): String {
        val localId = "local-${UUID.randomUUID().toString().take(12)}"
        writeQueuedChanges(source, readQueuedChanges(source) + QueuedChange(localId, change.madeAt, changeToJson(change)))
        mutableVersion.value++
        return localId
    }

    /** True while a change is still waiting on this phone (it hasn't been sent or undone). */
    @Synchronized
    fun isQueued(source: DataSource, localId: String): Boolean = readQueuedChanges(source).any { queued -> queued.localId == localId }

    /** Takes a change off the queue: it was sent, or undone. Answers true when it was there. */
    @Synchronized
    fun removeQueuedChange(source: DataSource, localId: String): Boolean {
        val queue = readQueuedChanges(source)
        val remaining = queue.filter { queued -> queued.localId != localId }
        if (remaining.size == queue.size) return false
        writeQueuedChanges(source, remaining)
        mutableVersion.value++
        return true
    }

    private fun readQueuedChanges(source: DataSource): List<QueuedChange> =
        readList(changesFile(source), QueuedChange.serializer())

    private fun writeQueuedChanges(source: DataSource, queue: List<QueuedChange>) =
        writeList(changesFile(source), QueuedChange.serializer(), queue)

    /* ---------------------------------------------------------------------- */
    /* Change files already in Drive                                          */
    /* ---------------------------------------------------------------------- */

    /** The change files in Drive the nightly sync hasn't applied yet, leaving out any you undid. */
    @Synchronized
    fun sentChanges(): List<PendingChange> {
        val undone = filesToTrash().toSet()
        return readList(sentFile, SentChange.serializer()).mapNotNull { sent ->
            if (sent.fileId in undone) return@mapNotNull null
            val change = changeFromJson(sent.change) ?: return@mapNotNull null
            PendingChange(change = change, fileId = sent.fileId, localId = sent.localId, unsent = false, createdTime = sent.createdTime)
        }
    }

    /** Replaces the list of change files in Drive (after a sync listed them). */
    @Synchronized
    fun setSentChanges(changes: List<PendingChange>) {
        writeList(sentFile, SentChange.serializer(), changes.map { pending -> SentChange(pending.fileId, pending.createdTime, changeToJson(pending.change)) })
        mutableVersion.value++
    }

    /** Adds one change file just sent to Drive. */
    @Synchronized
    fun addSentChange(pending: PendingChange) {
        val sent = readList(sentFile, SentChange.serializer())
        if (sent.any { existing -> existing.fileId == pending.fileId }) return
        writeList(sentFile, SentChange.serializer(), sent + SentChange(pending.fileId, pending.createdTime, changeToJson(pending.change), pending.localId))
        mutableVersion.value++
    }

    /** Forgets one change file (it was undone and trashed). */
    @Synchronized
    fun removeSentChange(fileId: String) {
        writeList(sentFile, SentChange.serializer(), readList(sentFile, SentChange.serializer()).filter { sent -> sent.fileId != fileId })
        mutableVersion.value++
    }

    /** Change files you undid that couldn't be trashed yet (no connection): tried again at each send. */
    @Synchronized
    fun filesToTrash(): List<String> = readList(toTrashFile, String.serializer())

    @Synchronized
    fun setFilesToTrash(fileIds: List<String>) {
        writeList(toTrashFile, String.serializer(), fileIds)
        mutableVersion.value++
    }

    /* ---------------------------------------------------------------------- */
    /* Settings changes waiting on this phone                                 */
    /* ---------------------------------------------------------------------- */

    @Synchronized
    fun queuedSettings(source: DataSource): List<SettingsChange> = readList(settingsFile(source), JsonObject.serializer())

    @Synchronized
    fun addSettingsChange(source: DataSource, change: SettingsChange) {
        writeList(settingsFile(source), JsonObject.serializer(), queuedSettings(source) + change)
        mutableVersion.value++
    }

    /** Drops the oldest [count] settings changes: they've reached Drive (any added meanwhile stay). */
    @Synchronized
    fun dropSentSettings(source: DataSource, count: Int) {
        writeList(settingsFile(source), JsonObject.serializer(), queuedSettings(source).drop(count))
        mutableVersion.value++
    }

    /* ---------------------------------------------------------------------- */

    /** Forgets everything for [source] (signing out, or leaving the demo). Files already in Drive stay there. */
    @Synchronized
    fun forget(source: DataSource) {
        changesFile(source).delete()
        settingsFile(source).delete()
        if (source == DataSource.DRIVE) {
            sentFile.delete()
            toTrashFile.delete()
        }
        mutableVersion.value++
    }

    private fun <T> readList(file: File, serializer: kotlinx.serialization.KSerializer<T>): List<T> {
        if (!file.isFile) return emptyList()
        return try {
            queueJson.decodeFromString(ListSerializer(serializer), file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            emptyList() // damaged: start again rather than fail
        }
    }

    private fun <T> writeList(file: File, serializer: kotlinx.serialization.KSerializer<T>, items: List<T>) {
        if (items.isEmpty()) {
            file.delete()
            return
        }
        // Written to a new file first and then moved over the old one, so a crash can't leave half a queue.
        val incoming = File(file.parentFile, "${file.name}.incoming")
        incoming.writeText(queueJson.encodeToString(ListSerializer(serializer), items), Charsets.UTF_8)
        if (!incoming.renameTo(file)) {
            file.delete()
            incoming.renameTo(file)
        }
    }
}
