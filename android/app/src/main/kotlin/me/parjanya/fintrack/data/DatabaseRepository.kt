// Loading the database: from the demo that ships inside the app, from the copy saved on this phone,
// or fresh from Google Drive. And sending what you changed in the app back to Drive.
// Reading, translating and sending happen off the main thread, so the screen never waits on them.
//
// What's on screen (`current`) is always the downloaded data with your pending edits laid on top:
// changes to transactions (EditQueues + the change files already in Drive) and changes to settings.
// So an edit shows the moment it's made, long before the nightly sync applies it. The screens watch
// `current`, so they redraw by themselves when the 5 am sync brings new data or an edit is made.

package me.parjanya.fintrack.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import me.parjanya.fintrack.bestEffort
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.Change
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.MONTH_FILE_NAME
import me.parjanya.fintrack.core.data.META_FILE_NAME
import me.parjanya.fintrack.core.data.PendingChange
import me.parjanya.fintrack.core.data.RawDatabase
import me.parjanya.fintrack.core.data.SENT_KIND_CHANGE
import me.parjanya.fintrack.core.data.SETTINGS_FILE_KIND
import me.parjanya.fintrack.core.data.SETTINGS_FILE_NAME
import me.parjanya.fintrack.core.data.SentItem
import me.parjanya.fintrack.core.data.SettingsChange
import me.parjanya.fintrack.core.data.TransactionForFile
import me.parjanya.fintrack.core.data.applySettingsChanges
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.data.changeFileName
import me.parjanya.fintrack.core.data.changeFileText
import me.parjanya.fintrack.core.data.changeFromJson
import me.parjanya.fintrack.core.data.changeToJson
import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.data.extraSettingsFields
import me.parjanya.fintrack.core.data.mergeSettings
import me.parjanya.fintrack.core.data.parseDateOrNull
import me.parjanya.fintrack.core.data.problemsWithDownload
import me.parjanya.fintrack.core.data.readRawDatabase
import me.parjanya.fintrack.core.data.settingsToJson
import me.parjanya.fintrack.core.data.titleOfChange
import me.parjanya.fintrack.data.drive.DriveClient
import me.parjanya.fintrack.data.drive.DriveProblem
import java.io.FileNotFoundException
import java.time.Instant

/** A sync was stopped because you signed out while it was downloading; nothing was kept from it. */
class SyncCancelled : java.io.IOException("Signed out during the sync.")

/**
 * A download from Drive failed its checks (core DownloadCheck.kt): a month file cut short, a month missing,
 * the same transaction twice. Nothing from it was kept; the saved copy is as it was.
 */
class IncompleteDownload(val problems: List<String>) : java.io.IOException("Tonight's data looks incomplete: ${problems.joinToString("; ")}")

/** A database ready to show, with the settings that travel with it (budgets, saved searches…). */
data class LoadedData(
    val database: Database,
    val settings: AppSettings,
)

/** The value FinTrack puts in a change file's appProperties: { fintrack: "change" }, as the website does. */
private const val CHANGE_FILE_KIND = "change"

private val settingsJson = Json { prettyPrint = true; prettyPrintIndent = "  " }

class DatabaseRepository(private val context: Context, private val edits: EditQueues, private val sentItems: SentItems) {
    /** Where the demo files sit inside the app (copied from public/demo when the app is built). */
    private val demoFolder = "demo"

    private val savedCopy = SavedCopy(context)

    /** The data as downloaded (or read from the demo), before any of your edits. */
    @Volatile
    private var lastRaw: RawDatabase? = null

    /** Only one send at a time, so a change can never be uploaded twice. */
    private val sendLock = Mutex()

    /** Goes up by one at each sign-out, so a sync that started before it keeps nothing. */
    @Volatile
    private var signOutCount = 0

    private val mutableCurrent = MutableStateFlow<LoadedData?>(null)

    /** The data on screen right now, with your pending edits on top; null while nothing is loaded. */
    val current: StateFlow<LoadedData?> = mutableCurrent.asStateFlow()

    /** The made-up data, for trying the app without connecting anything. */
    suspend fun loadDemo(): LoadedData = withContext(Dispatchers.IO) {
        val raw = readRawDatabase(DataSource.DEMO, fetchedAt = Instant.now().toString()) { fileName ->
            readAsset("$demoFolder/$fileName")
        }
        show(raw)
    }

    /** The copy saved from the last Drive sync, or null when there isn't one. */
    suspend fun loadSavedCopy(): LoadedData? = withContext(Dispatchers.IO) {
        savedCopy.read()?.let(::show)
    }

    /**
     * Downloads the database from Drive, keeps a copy on this phone, and shows it. Also lists the change
     * files waiting in the FinTrack folder (yours, from the website or this phone), so they show too.
     *
     * @param accessToken from GoogleAuth
     * @throws me.parjanya.fintrack.data.drive.SignInNeeded when Drive refuses the token
     * @throws IncompleteDownload when the files don't add up; the saved copy is left exactly as it was
     * @throws java.io.IOException when Drive can't be reached or the database isn't there
     */
    suspend fun syncFromDrive(accessToken: String): LoadedData = withContext(Dispatchers.IO) {
        val drive = DriveClient(accessToken)
        val signOutCountAtStart = signOutCount

        // The folder found last time, else a search by name.
        val folderId = savedCopy.folderId().ifEmpty { drive.findDatabaseFolder() }
        val filesInFolder = drive.listDatabaseFiles(folderId)
        if (META_FILE_NAME !in filesInFolder) {
            throw DriveProblem("No $META_FILE_NAME in FinTrack/Database yet. The nightly sync creates it.")
        }

        // meta.json, every month's file, and the app's settings if they exist. Downloaded side by side.
        val wanted = filesInFolder.values.filter { file ->
            file.name == META_FILE_NAME || file.name == SETTINGS_FILE_NAME || MONTH_FILE_NAME.matches(file.name)
        }
        val texts: Map<String, String> = coroutineScope {
            wanted.map { file -> async { file.name to drive.downloadText(file.id) } }.awaitAll().toMap()
        }

        // Check it before saving it: a download whose files don't add up must not replace a good saved copy.
        val monthFileNames = texts.keys.filter { name -> MONTH_FILE_NAME.matches(name) }.sorted()
        val problems = problemsWithDownload(texts.getValue(META_FILE_NAME), monthFileNames.associateWith { name -> texts.getValue(name) })
        if (problems.isNotEmpty()) throw IncompleteDownload(problems)

        // Read it before saving it too: a download that can't be read must not replace a good saved copy.
        val fetchedAt = Instant.now().toString()
        val raw = readRawDatabase(DataSource.DRIVE, fetchedAt, folderId, monthFileNames) { fileName -> texts[fileName] }

        // Change files still waiting for the nightly sync. Each one's description holds its change, so
        // nothing needs downloading. A failure here isn't a reason to fail the sync: the data is still right.
        // The listing and its use happen under the send lock: a change sent, or undone, while the listing
        // was being made would otherwise vanish from the screen, or come back.
        sendLock.withLock {
            // You signed out while this was downloading: keep nothing from it.
            if (signOutCount != signOutCountAtStart) throw SyncCancelled()

            // Settings sent from this phone while this was downloading are newer than the ones it
            // fetched: keep those, on screen and in the saved copy (the website compares "updated" too).
            var syncedRaw = raw
            var syncedTexts = texts
            val onScreen = lastRaw
            if (onScreen != null && onScreen.source == DataSource.DRIVE && settingsUpdated(onScreen.appSettings) > settingsUpdated(raw.appSettings)) {
                syncedRaw = raw.copy(appSettings = onScreen.appSettings)
                val newerText = onScreen.appSettings?.let { settings -> settingsJson.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), settings) }
                if (newerText != null) syncedTexts = texts + (SETTINGS_FILE_NAME to newerText)
            }

            bestEffort {
                val inboxFolderId = drive.findInboxFolder(folderId)
                val waiting = drive.listAppFiles(inboxFolderId, CHANGE_FILE_KIND).mapNotNull { file ->
                    val change = runCatching { changeFromJson(Json.parseToJsonElement(file.description)) }.getOrNull() ?: return@mapNotNull null
                    PendingChange(change = change, fileId = file.id, unsent = false, createdTime = file.createdTime)
                }
                edits.setSentChanges(waiting)
                rememberSentChanges(waiting, raw)
            }

            savedCopy.replace(syncedTexts, fetchedAt, folderId)
            show(syncedRaw)
        }
    }

    /**
     * What to show after a download failed its checks: the data on screen if it came from Drive, else the
     * copy saved on the phone (which then comes on screen). Null when there is no saved copy to fall back on.
     */
    suspend fun showSavedCopyAfterIncompleteDownload(): LoadedData? = withContext(Dispatchers.IO) {
        val onScreen = lastRaw
        if (onScreen != null && onScreen.source == DataSource.DRIVE) return@withContext mutableCurrent.value
        savedCopy.read()?.let(::show)
    }

    /** Remembers these change files by Drive id, so a refusal from the nightly sync can say which change it was. */
    private fun rememberSentChanges(sent: List<PendingChange>, raw: RawDatabase) {
        val findTransaction = transactionLookup(raw)
        sentItems.remember(
            sent.map { pending ->
                SentItem(
                    fileId = pending.fileId,
                    kind = SENT_KIND_CHANGE,
                    title = titleOfChange(pending.change, findTransaction),
                    change = changeToJson(pending.change),
                )
            },
        )
    }

    /** When app-settings.json was last written ("2026-11-24T18:30:00.000Z"), or "" when unknown. Sorts as text. */
    private fun settingsUpdated(appSettings: kotlinx.serialization.json.JsonElement?): String {
        val updated = (appSettings as? kotlinx.serialization.json.JsonObject)?.get("updated")
        return (updated as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { value -> value.isString }?.content.orEmpty()
    }

    /**
     * Sends what you changed in the app: change files for transactions, then settings. Needs a token
     * that may save (GoogleAuth.accessToken(canSave = true)). Anything that can't go stays queued for
     * next time; nothing is ever lost.
     *
     * @throws java.io.IOException when Drive can't be reached or won't let FinTrack save
     */
    suspend fun sendEdits(accessToken: String) = withContext(Dispatchers.IO) {
        sendLock.withLock {
            val raw = lastRaw ?: return@withLock
            if (raw.source != DataSource.DRIVE || raw.folderId.isEmpty()) return@withLock
            val drive = DriveClient(accessToken)

            // Redrawn even when a send stops halfway, so changes that did go show as sent.
            try {
                sendChanges(drive, raw)
                sendSettings(drive, raw)
            } finally {
                rebuild()
            }
        }
    }

    /** Sends each queued change as a file in the FinTrack folder, oldest first. */
    private fun sendChanges(drive: DriveClient, raw: RawDatabase) {
        // First, change files you undid that couldn't be trashed at the time.
        val stillToTrash = edits.filesToTrash().filter { fileId -> runCatching { drive.trashFile(fileId) }.isFailure }
        edits.setFilesToTrash(stillToTrash)

        val queue = edits.queuedChanges(DataSource.DRIVE)
        if (queue.isEmpty()) return

        val inboxFolderId = drive.findInboxFolder(raw.folderId)
        val findTransaction = transactionLookup(raw)
        for (pending in queue) {
            // Undone while earlier ones were uploading: don't send it at all.
            if (!edits.isQueued(DataSource.DRIVE, pending.localId)) continue

            val fileId = drive.createTextFile(
                name = changeFileName(pending.change, findTransaction),
                parentId = inboxFolderId,
                text = changeFileText(pending.change, findTransaction),
                kind = CHANGE_FILE_KIND,
                description = changeToJson(pending.change).toString(), // how the apps read pending changes back
            )
            // You pressed Undo while this one was uploading: take it straight back out of Drive.
            if (!edits.removeQueuedChange(DataSource.DRIVE, pending.localId)) {
                runCatching { drive.trashFile(fileId) }.onFailure { edits.setFilesToTrash(edits.filesToTrash() + fileId) }
                continue
            }
            // The local id stays with it, so an Undo button drawn while it was still unsent can find it.
            val sentChange = PendingChange(change = pending.change, fileId = fileId, localId = pending.localId, unsent = false, createdTime = Instant.now().toString())
            edits.addSentChange(sentChange)
            rememberSentChanges(listOf(sentChange), raw)
            rebuild()
        }
    }

    /**
     * Replays the queued settings changes onto a fresh copy of app-settings.json from Drive and uploads
     * it, the way the website does: if a failed upload once left two copies, they're combined and the
     * older one trashed; fields this version doesn't know are written back untouched.
     */
    private fun sendSettings(drive: DriveClient, raw: RawDatabase) {
        val queued = edits.queuedSettings(DataSource.DRIVE)
        if (queued.isEmpty()) return

        val files = drive.listAppFiles(raw.folderId, SETTINGS_FILE_KIND) // oldest first
        var fromDrive = AppSettings(housingIsRegular = false)
        var extraFields = emptyMap<String, kotlinx.serialization.json.JsonElement>()
        for (file in files) {
            // A failed download throws on purpose (as on the website): better to send nothing than to
            // overwrite a file that couldn't be read. Only text that isn't JSON is skipped as damaged.
            val text = drive.downloadText(file.id)
            val found = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: continue
            fromDrive = mergeSettings(fromDrive, cleanSettings(found))
            extraFields = extraSettingsFields(found)
        }

        val newSettings = applySettingsChanges(fromDrive, queued)
        val uploaded = settingsToJson(newSettings, updated = Instant.now().toString(), extraFields = extraFields)
        val text = settingsJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), uploaded)

        val newest = files.lastOrNull()
        if (newest != null) {
            drive.updateFileText(newest.id, text, "application/json")
        } else {
            drive.createTextFile(name = SETTINGS_FILE_NAME, parentId = raw.folderId, text = text, kind = SETTINGS_FILE_KIND, mimeType = "application/json")
        }

        edits.dropSentSettings(DataSource.DRIVE, queued.size)
        // The data on screen now (a sync may have finished meanwhile), and only if it is still Drive data;
        // and the copy kept for opening offline, so the settings are still there after a restart.
        lastRaw = lastRaw?.takeIf { current -> current.source == DataSource.DRIVE }?.copy(appSettings = uploaded)
        savedCopy.replaceFile(SETTINGS_FILE_NAME, text)
        for (older in files.dropLast(1)) bestEffort { drive.trashFile(older.id) }
    }

    /**
     * Takes back a change that's still on this phone. A send under way checks the queue again after each
     * upload, so dropping it here is enough even then. Answers false when it isn't queued (it was sent).
     */
    suspend fun undoQueuedChange(changeId: String): Boolean = withContext(Dispatchers.IO) {
        val source = lastRaw?.source ?: return@withContext false
        val removed = edits.removeQueuedChange(source, changeId)
        if (removed) rebuild()
        removed
    }

    /**
     * Takes back a change already in Drive by moving its file to the trash (FinTrack made the file, so it
     * may). Found by its file id, or by its local id when the Undo button was drawn before the upload
     * finished. Answers false when it's already gone (the nightly sync applied it): then the screen is
     * simply redrawn.
     *
     * @throws java.io.IOException when Drive can't be reached
     */
    suspend fun undoSentChange(changeId: String, drive: DriveClient): Boolean = withContext(Dispatchers.IO) {
        sendLock.withLock {
            val sent = edits.sentChanges().firstOrNull { pending -> pending.fileId == changeId || pending.localId == changeId }
            if (sent == null) {
                rebuild()
                return@withLock false
            }
            drive.trashFile(sent.fileId)
            edits.removeSentChange(sent.fileId)
            rebuild()
            true
        }
    }

    /** Keeps a change on the phone and shows it. Sending is up to the caller. */
    suspend fun queueChange(change: Change) = withContext(Dispatchers.IO) {
        val source = lastRaw?.source ?: return@withContext
        edits.addChange(source, change)
        rebuild()
    }

    /** Keeps a settings change on the phone and shows it. Sending is up to the caller. */
    suspend fun queueSettingsChange(change: SettingsChange) = withContext(Dispatchers.IO) {
        val source = lastRaw?.source ?: return@withContext
        edits.addSettingsChange(source, change)
        rebuild()
    }

    /** The edits on this phone that haven't reached Drive: changes to transactions plus changes to settings. */
    fun editsWaitingOnPhone(): Int {
        return edits.queuedChanges(DataSource.DRIVE).size + edits.queuedSettings(DataSource.DRIVE).size
    }

    /** True when there's something on this phone waiting to go to Drive. */
    fun hasEditsToSend(): Boolean {
        return edits.queuedChanges(DataSource.DRIVE).isNotEmpty() ||
            edits.queuedSettings(DataSource.DRIVE).isNotEmpty() ||
            edits.filesToTrash().isNotEmpty()
    }

    /** Signing out: nothing is on screen any more, the saved copy and your unsent edits are deleted. */
    suspend fun forgetEverything() = withContext(Dispatchers.IO) {
        // Under the send lock, so a send or a sync can't write anything back afterwards; a sync still
        // downloading sees the count change and keeps nothing.
        sendLock.withLock {
            signOutCount++
            savedCopy.delete()
            sentItems.forgetAll()
            edits.forget(DataSource.DRIVE)
            lastRaw = null
            mutableCurrent.value = null
        }
    }

    /** Leaving the demo: nothing is on screen any more, and the demo's edits are forgotten. A real saved copy stays. */
    fun closeDemo() {
        edits.forget(DataSource.DEMO)
        lastRaw = null
        mutableCurrent.value = null
    }

    private fun show(raw: RawDatabase): LoadedData {
        lastRaw = raw
        return rebuild()!!
    }

    /**
     * Lays your pending edits over the downloaded data again, and shows the result. One rebuild at a
     * time, so the last one to start is the last to be shown and a just-saved edit can't be hidden by an
     * older rebuild finishing late. Called off the main thread.
     */
    @Synchronized
    fun rebuild(): LoadedData? {
        val raw = lastRaw ?: return null
        val pending = if (raw.source == DataSource.DRIVE) edits.sentChanges() + edits.queuedChanges(raw.source) else edits.queuedChanges(raw.source)
        // The housing switch decides how Housing is counted, so it goes in with the data (see buildDatabase).
        val saved = cleanSettings(raw.appSettings)
        val settings = applySettingsChanges(saved.copy(housingIsRegular = saved.countsHousingAsRegular), edits.queuedSettings(raw.source))
        val loaded = LoadedData(database = buildDatabase(raw, pending, settings.countsHousingAsRegular), settings = settings)
        mutableCurrent.value = loaded
        return loaded
    }

    /** A transaction's day, merchant and amount by id, for naming and writing change files. */
    private fun transactionLookup(raw: RawDatabase): (String) -> TransactionForFile? {
        val byId = raw.transactions.associateBy { transaction -> transaction.id }
        return { id ->
            byId[id]?.let { transaction -> parseDateOrNull(transaction.date)?.let { day -> TransactionForFile(day, transaction.merchant, transaction.amt) } }
        }
    }

    /** A file bundled with the app as text, or null when there is no such file. */
    private fun readAsset(path: String): String? {
        return try {
            context.assets.open(path).bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() }
        } catch (_: FileNotFoundException) {
            null
        }
    }
}
