// Notes for the nightly sync, written in the app.
//
// A note is a few lines in plain English ("The cash deposit on Aug 17 was from home", "Always put
// Walmart under Groceries"). The app saves it as a .txt file in the FinTrack folder in Drive, and the
// next nightly Claude run applies every line, the same as a note dropped in that folder by hand
// (runbook step 3d, "Override note"). Its name never starts with "FinTrack app", which the runbook
// keeps for the website's change files.
//
// How a note travels: it's kept on this phone first (notes.json in the app's private storage), so
// writing one never fails, even offline. It's sent the moment Drive can be reached, and again after
// every sync (the 5 am one too) until it goes. Once sent, it shows as waiting until the nightly run
// moves it to FinTrack/Processed, which is how the app knows it has been applied.
// Undo deletes a note that hasn't gone yet, and moves a sent one to Drive's trash.
//
// In the demo, notes stay on this phone and are never sent.

package me.parjanya.fintrack.data

import android.content.Context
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
import me.parjanya.fintrack.core.data.SENT_KIND_NOTE
import me.parjanya.fintrack.core.data.SentItem
import me.parjanya.fintrack.core.data.titleOfNote
import me.parjanya.fintrack.data.drive.DriveClient
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** The value FinTrack puts in a note file's appProperties, so it can find its own notes again. */
private const val NOTE_FILE_KIND = "note"

/** "Note from phone - Nov 17, 9.35 am.txt". Dots, not colons: Drive allows colons but a downloaded copy on Windows wouldn't. */
private val NOTE_FILE_NAME = DateTimeFormatter.ofPattern("'Note from phone - 'MMM d, h.mm a'.txt'", Locale.US)

/** One note, as kept on this phone. */
@Serializable
data class PendingNote(
    /** Our own id for it, so it can be found again before Drive has given it one. */
    val localId: String,
    val text: String,
    /** When it was written: "2026-11-17T09:35:12". */
    val writtenAt: String,
    /** Drive's id for the file once it has been sent; empty until then. */
    val fileId: String = "",
) {
    val isSent: Boolean get() = fileId.isNotEmpty()
}

private val notesJson = Json { ignoreUnknownKeys = true }

/**
 * @param sentItems where what was sent is remembered by Drive id, so a note the nightly sync refuses can be
 *   named on Review and redone
 */
class Notes(context: Context, private val sentItems: SentItems) {
    private val file = File(context.filesDir, "notes.json")

    /** Only one change to the list at a time (a sync and an Undo could otherwise cross). */
    private val lock = Mutex()

    private val mutableAll = MutableStateFlow(readFromPhone())

    /** Every note still waiting: not sent yet, or sent and not yet applied. Oldest first. */
    val all: StateFlow<List<PendingNote>> = mutableAll.asStateFlow()

    /** Keeps a new note on this phone. It's sent with the next [sendAndCheck]. */
    suspend fun add(text: String): PendingNote = lock.withLock {
        val note = PendingNote(
            localId = UUID.randomUUID().toString(),
            text = text.trim(),
            writtenAt = LocalDateTime.now().withNano(0).toString(),
        )
        save(mutableAll.value + note)
        note
    }

    /**
     * Sends every note that hasn't gone yet, then checks which sent notes the nightly run has applied
     * (they've left the FinTrack folder) and forgets those.
     *
     * @param drive a Drive client whose token may save (see GoogleAuth.accessToken(canSave = true))
     * @param databaseFolderId the FinTrack/Database folder; the notes go in the folder that holds it
     * @throws java.io.IOException when Drive can't be reached or won't let FinTrack save; nothing is lost
     */
    suspend fun sendAndCheck(drive: DriveClient, databaseFolderId: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val inboxFolderId = drive.findInboxFolder(databaseFolderId)

            // Send what hasn't gone. Each one is saved as sent straight away, so a failure halfway
            // through never sends a note twice.
            for (note in mutableAll.value.filter { note -> !note.isSent }) {
                val name = LocalDateTime.parse(note.writtenAt).format(NOTE_FILE_NAME)
                val fileId = drive.createTextFile(name = name, parentId = inboxFolderId, text = note.text, kind = NOTE_FILE_KIND)
                save(mutableAll.value.map { current -> if (current.localId == note.localId) current.copy(fileId = fileId) else current })
            }

            // A sent note that's no longer in the FinTrack folder has been applied and moved to Processed.
            val stillWaiting = drive.listAppFiles(inboxFolderId, NOTE_FILE_KIND).map { driveFile -> driveFile.id }.toSet()
            save(mutableAll.value.filter { note -> !note.isSent || note.fileId in stillWaiting })

            // Remember the ones waiting in the folder, so a refusal from tonight's run can say which note it was.
            sentItems.remember(
                mutableAll.value.filter { note -> note.isSent }.map { note ->
                    SentItem(fileId = note.fileId, kind = SENT_KIND_NOTE, title = titleOfNote(note.text), text = note.text)
                },
            )
        }
    }

    /**
     * Takes a note back: deletes it if it hasn't gone yet, otherwise moves its file to Drive's trash
     * (which needs [drive]). Answers false when a sent note couldn't be taken back because there's no
     * connection.
     */
    suspend fun undo(note: PendingNote, drive: DriveClient?): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            // The note as it is now: it may have been sent since the Undo button was drawn (a sync was
            // uploading it), and then its file has to come back out of Drive too.
            val current = mutableAll.value.firstOrNull { saved -> saved.localId == note.localId } ?: return@withLock true
            if (current.isSent) {
                if (drive == null) return@withLock false
                drive.trashFile(current.fileId)
            }
            save(mutableAll.value.filter { saved -> saved.localId != note.localId })
            true
        }
    }

    /** Forgets every note (signing out, or leaving the demo). Notes already in Drive stay there. */
    suspend fun forgetAll() = lock.withLock {
        save(emptyList())
    }

    private fun save(notes: List<PendingNote>) {
        file.writeText(notesJson.encodeToString(ListSerializer(PendingNote.serializer()), notes), Charsets.UTF_8)
        mutableAll.value = notes
    }

    private fun readFromPhone(): List<PendingNote> {
        if (!file.isFile) return emptyList()
        return try {
            notesJson.decodeFromString(ListSerializer(PendingNote.serializer()), file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            emptyList()
        }
    }
}
