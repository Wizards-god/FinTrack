// The copy of the database kept on this phone, so the app opens instantly and works offline.
//
// It is the Drive files themselves (meta.json, txns-2026-10.json, …, app-settings.json) saved as they
// were downloaded, in the app's private storage, where no other app can read them. Android leaves
// this folder out of backups (see res/xml/data_extraction_rules.xml), and signing out deletes it.
//
// One generation back is kept as well: when a new copy replaces the saved one, the old one is moved aside
// instead of deleted. It is only read if the newest copy can't be (damaged), so a bad write never leaves
// the phone with nothing to show.

package me.parjanya.fintrack.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.MONTH_FILE_NAME
import me.parjanya.fintrack.core.data.RawDatabase
import me.parjanya.fintrack.core.data.readRawDatabase
import java.io.File

/** A note kept beside the files: when they were downloaded, and from which Drive folder. */
@Serializable
private data class SavedCopyInfo(
    val fetchedAt: String = "",
    val folderId: String = "",
)

private const val INFO_FILE_NAME = "saved-copy.json"

class SavedCopy(context: Context) {
    private val folder = File(context.filesDir, "database")
    private val incomingFolder = File(context.filesDir, "database-incoming")
    private val previousFolder = File(context.filesDir, "database-previous")

    /**
     * Replaces the saved copy with freshly downloaded files.
     * The new files are written to a folder of their own first and swapped in only once they are all
     * there, so a download that is interrupted can never leave half a database behind.
     *
     * @param files each file's name and text
     */
    fun replace(files: Map<String, String>, fetchedAt: String, folderId: String) {
        incomingFolder.deleteRecursively()
        incomingFolder.mkdirs()
        for ((name, text) in files) {
            File(incomingFolder, name).writeText(text, Charsets.UTF_8)
        }
        File(incomingFolder, INFO_FILE_NAME).writeText(Json.encodeToString(SavedCopyInfo.serializer(), SavedCopyInfo(fetchedAt, folderId)), Charsets.UTF_8)

        // The copy being replaced becomes the previous one (the one before that is dropped).
        previousFolder.deleteRecursively()
        if (folder.isDirectory && !folder.renameTo(previousFolder)) folder.deleteRecursively()
        if (!incomingFolder.renameTo(folder)) {
            // Renaming failed (it shouldn't, inside one folder): copy instead.
            incomingFolder.copyRecursively(folder, overwrite = true)
            incomingFolder.deleteRecursively()
        }
    }

    /**
     * Replaces one file of the saved copy (app-settings.json after the app uploaded new settings), so
     * the copy opened offline matches Drive. Does nothing when there is no saved copy.
     */
    fun replaceFile(name: String, text: String) {
        if (!folder.isDirectory) return
        val incoming = File(folder, "$name.incoming")
        incoming.writeText(text, Charsets.UTF_8)
        val target = File(folder, name)
        if (!incoming.renameTo(target)) {
            target.delete()
            incoming.renameTo(target)
        }
    }

    /**
     * The saved copy as a raw database, or null when there is none or it can't be read. When the newest
     * copy is damaged, the one before it is used.
     */
    fun read(): RawDatabase? = readFolder(folder) ?: readFolder(previousFolder)

    /** The raw database in one of the saved folders, or null when there is none or it can't be read. */
    private fun readFolder(folder: File): RawDatabase? {
        if (!folder.isDirectory) return null
        return try {
            val info = File(folder, INFO_FILE_NAME).takeIf { file -> file.isFile }
                ?.let { file -> Json.decodeFromString(SavedCopyInfo.serializer(), file.readText(Charsets.UTF_8)) }
                ?: SavedCopyInfo()
            val monthFileNames = folder.list().orEmpty().filter { name -> MONTH_FILE_NAME.matches(name) }.sorted()

            readRawDatabase(DataSource.DRIVE, fetchedAt = info.fetchedAt, folderId = info.folderId, monthFileNames = monthFileNames) { fileName ->
                File(folder, fileName).takeIf { file -> file.isFile }?.readText(Charsets.UTF_8)
            }
        } catch (_: Exception) {
            null // damaged or half-written: the next sync replaces it
        }
    }

    /** The Drive folder the copy came from, so the next sync doesn't have to search for it; empty when unknown. */
    fun folderId(): String = read()?.folderId.orEmpty()

    /** Deletes the saved copy (signing out). */
    fun delete() {
        folder.deleteRecursively()
        incomingFolder.deleteRecursively()
        previousFolder.deleteRecursively()
    }
}
