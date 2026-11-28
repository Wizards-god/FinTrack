// Screenshots and receipts shared to FinTrack, on their way to Drive.
//
// Sharing images or a PDF to FinTrack from the gallery, a banking app or a browser copies each file into
// the app's private storage first, before anything else. The gallery's content:// addresses stop working
// after a while, so a file that is only referred to could be lost; a copy can't be. A sheet then asks
// "Upload 5 screenshots to FinTrack?":
//   Upload   the copies are queued for Drive. They go into the FinTrack folder (the inbox tonight's sync
//            reads, next to the Database folder), under their own file names and mime types. What can't go
//            now (offline, sign-in needed) stays here and goes at the next sync, the 5 am one included,
//            like edits and notes. Each copy is deleted from the phone once it is in Drive.
//   Cancel   the copies are deleted.
//
// The website's Add screenshots button (public/js/data/screenshots.js) uploads straight away instead,
// because there the files are still on the computer when you pick them.
//
// The queue is a small list (screenshots/queue.json) beside the copies, in the app's private storage.

package me.parjanya.fintrack.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import me.parjanya.fintrack.core.data.MOST_SCREENSHOTS_AT_ONCE
import me.parjanya.fintrack.core.data.isImageOrPdf
import me.parjanya.fintrack.core.data.uniqueFileNames
import me.parjanya.fintrack.data.drive.DriveClient
import me.parjanya.fintrack.data.drive.DriveProblem
import java.io.File
import java.io.IOException
import java.util.UUID

/** One shared file kept on this phone until it is in Drive. */
@Serializable
data class QueuedScreenshot(
    /** Our own id for it; the copy is the file with this name in the screenshots folder. */
    val localId: String,
    /** The file's own name, as the gallery or the sharing app gave it. */
    val name: String,
    /** "image/png", "application/pdf"… */
    val mimeType: String,
    /** False while the sheet is still asking "Upload 5 screenshots?"; true once Upload was pressed. */
    val confirmed: Boolean = false,
)

/** What came of copying a share onto the phone. */
data class StageResult(
    /** How many files were copied and are waiting for the sheet's answer. */
    val added: Int,
    /** How many were left out: not an image or a PDF, or unreadable. */
    val skipped: Int,
    /** The share had more files than are allowed at once, so none were taken. */
    val tooMany: Boolean = false,
)

/** How far an upload has got: [done] of [total] files. */
data class UploadProgress(val done: Int, val total: Int)

private val queueJson = Json { ignoreUnknownKeys = true }

class ScreenshotQueue(context: Context) {
    private val folder = File(context.filesDir, "screenshots").apply { mkdirs() }
    private val queueFile = File(folder, "queue.json")

    /** Only one upload at a time (a sync and the Upload button could otherwise send the same file twice). */
    private val sendLock = Mutex()

    private val mutableAll = MutableStateFlow(readFromPhone())

    /** Everything kept on this phone: the files the sheet is asking about, and the ones waiting for Drive. Oldest first. */
    val all: StateFlow<List<QueuedScreenshot>> = mutableAll.asStateFlow()

    private val mutableProgress = MutableStateFlow<UploadProgress?>(null)

    /** Set while files are going up, for the "Uploading screenshots" notice; null otherwise. */
    val progress: StateFlow<UploadProgress?> = mutableProgress.asStateFlow()

    /** The copy of a shared file on this phone. */
    fun fileFor(screenshot: QueuedScreenshot): File = File(folder, screenshot.localId)

    /** How many files are waiting for Drive (not counting the ones the sheet is still asking about). */
    fun waitingCount(): Int = mutableAll.value.count { screenshot -> screenshot.confirmed }

    /* ---------------------------------------------------------------------- */
    /* Receiving a share                                                      */
    /* ---------------------------------------------------------------------- */

    /**
     * Copies the shared files into private storage, before anything else is done with them. A file that
     * isn't an image or a PDF, or can't be read, is skipped; the rest wait for the sheet's answer.
     */
    suspend fun stage(resolver: ContentResolver, uris: List<Uri>): StageResult = withContext(Dispatchers.IO) {
        if (uris.size > MOST_SCREENSHOTS_AT_ONCE) return@withContext StageResult(added = 0, skipped = 0, tooMany = true)

        var skipped = 0
        val copied = mutableListOf<QueuedScreenshot>()
        for (uri in uris) {
            val screenshot = copyIn(resolver, uri)
            if (screenshot == null) skipped++ else copied.add(screenshot)
        }
        if (copied.isNotEmpty()) add(copied)
        StageResult(added = copied.size, skipped = skipped)
    }

    /** Copies one shared file onto the phone, or answers null when it isn't an image or a PDF or can't be read. */
    private fun copyIn(resolver: ContentResolver, uri: Uri): QueuedScreenshot? {
        val name = displayName(resolver, uri)
        val mimeType = mimeTypeOf(resolver, uri, name)
        if (!isImageOrPdf(mimeType)) return null

        val screenshot = QueuedScreenshot(localId = UUID.randomUUID().toString(), name = nameWithExtension(name, mimeType), mimeType = mimeType)
        val copy = fileFor(screenshot)
        return try {
            val input = resolver.openInputStream(uri) ?: return null
            input.use { source -> copy.outputStream().use { target -> source.copyTo(target) } }
            screenshot
        } catch (_: IOException) {
            copy.delete() // half a file is no use
            null
        } catch (_: SecurityException) {
            copy.delete()
            null
        }
    }

    /** The name the sharing app gave the file, or "Shared file" when it gave none. */
    private fun displayName(resolver: ContentResolver, uri: Uri): String {
        val fromProvider = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
        return fromProvider?.takeIf { name -> name.isNotBlank() } ?: uri.lastPathSegment?.takeIf { name -> name.isNotBlank() } ?: "Shared file"
    }

    /** What the file is: the type Android knows it by, or failing that, the one its extension suggests. */
    private fun mimeTypeOf(resolver: ContentResolver, uri: Uri, name: String): String {
        val known = resolver.getType(uri).orEmpty()
        if (isImageOrPdf(known)) return known
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension).orEmpty()
    }

    /** Adds the file type's usual extension to a name that has none, so Drive and the nightly sync can tell what it is. */
    private fun nameWithExtension(name: String, mimeType: String): String {
        if (name.substringAfterLast('.', "").isNotEmpty()) return name
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: return name
        return "$name.$extension"
    }

    /* ---------------------------------------------------------------------- */
    /* The sheet's answer                                                     */
    /* ---------------------------------------------------------------------- */

    /** Upload was pressed: the files the sheet asked about are queued for Drive. */
    @Synchronized
    fun confirmStaged() {
        save(mutableAll.value.map { screenshot -> screenshot.copy(confirmed = true) })
    }

    /** Cancel was pressed (or the sheet was swiped away): the copies the sheet asked about are deleted. */
    @Synchronized
    fun discardStaged() {
        val (staged, kept) = mutableAll.value.partition { screenshot -> !screenshot.confirmed }
        save(kept)
        staged.forEach { screenshot -> fileFor(screenshot).delete() }
    }

    /* ---------------------------------------------------------------------- */
    /* Sending                                                                */
    /* ---------------------------------------------------------------------- */

    /**
     * Uploads every queued file to the FinTrack folder, one by one. Each is deleted from the phone as soon as
     * it is in Drive, so a failure halfway through never sends a file twice. Answers how many went.
     *
     * @param drive a Drive client whose token may save (see GoogleAuth.accessToken(canSave = true))
     * @param databaseFolderId the FinTrack/Database folder; the files go in the folder that holds it
     * @param onUploaded called after each file with how many have gone so far, so a failure can still say how many did
     * @throws IOException when Drive can't be reached or won't let FinTrack save; what hasn't gone stays queued
     */
    suspend fun sendAll(drive: DriveClient, databaseFolderId: String, onUploaded: (Int) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        sendLock.withLock {
            val waiting = mutableAll.value.filter { screenshot -> screenshot.confirmed }
            if (waiting.isEmpty()) return@withLock 0

            mutableProgress.value = UploadProgress(done = 0, total = waiting.size)
            try {
                val inboxFolderId = drive.findInboxFolder(databaseFolderId)

                // If Drive can't list the folder, the names are still made different from each other.
                val namesInFolder = try {
                    drive.listFileNames(inboxFolderId)
                } catch (_: DriveProblem) {
                    emptyList()
                }
                val driveNames = uniqueFileNames(waiting.map { screenshot -> screenshot.name }, namesInFolder)

                var uploaded = 0
                for ((index, screenshot) in waiting.withIndex()) {
                    drive.createBinaryFile(driveNames[index], inboxFolderId, fileFor(screenshot), screenshot.mimeType)
                    forget(screenshot)
                    uploaded++
                    mutableProgress.value = UploadProgress(done = uploaded, total = waiting.size)
                    onUploaded(uploaded)
                }
                uploaded
            } finally {
                mutableProgress.value = null
            }
        }
    }

    /** Deletes a copy and takes it off the list: it is in Drive now. */
    @Synchronized
    private fun forget(screenshot: QueuedScreenshot) {
        save(mutableAll.value.filter { queued -> queued.localId != screenshot.localId })
        fileFor(screenshot).delete()
    }

    /** Forgets everything, copies included (signing out, or leaving the demo). Files already in Drive stay there. */
    @Synchronized
    fun forgetAll() {
        mutableAll.value.forEach { screenshot -> fileFor(screenshot).delete() }
        save(emptyList())
    }

    /* ---------------------------------------------------------------------- */
    /* The list on the phone                                                  */
    /* ---------------------------------------------------------------------- */

    @Synchronized
    private fun add(screenshots: List<QueuedScreenshot>) {
        save(mutableAll.value + screenshots)
    }

    private fun save(screenshots: List<QueuedScreenshot>) {
        queueFile.writeText(queueJson.encodeToString(ListSerializer(QueuedScreenshot.serializer()), screenshots), Charsets.UTF_8)
        mutableAll.value = screenshots
    }

    /**
     * The list as it was left. Entries whose copy is gone are dropped, and copies no entry names (a share cut
     * short by the app being killed) are deleted, so nothing is kept that can't be sent.
     */
    private fun readFromPhone(): List<QueuedScreenshot> {
        val saved = try {
            if (queueFile.isFile) queueJson.decodeFromString(ListSerializer(QueuedScreenshot.serializer()), queueFile.readText(Charsets.UTF_8)) else emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val withCopies = saved.filter { screenshot -> fileFor(screenshot).isFile }

        val namedCopies = withCopies.map { screenshot -> screenshot.localId }.toSet()
        folder.listFiles().orEmpty()
            .filter { file -> file.isFile && file != queueFile && file.name !in namedCopies }
            .forEach { file -> file.delete() }
        return withCopies
    }
}
