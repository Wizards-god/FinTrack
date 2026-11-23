// Reading a database out of a set of files, wherever they are kept: the demo that ships inside the
// app, the copy saved on the phone, or (in the tests) the website's public/demo folder.

package me.parjanya.fintrack.core.data

import kotlinx.serialization.json.JsonElement

const val META_FILE_NAME = "meta.json"
const val SETTINGS_FILE_NAME = "app-settings.json"

/**
 * Reads meta.json and the month files, and joins them into one raw database.
 *
 * @param monthFileNames the month files to read ("txns-2026-10.json", …). When left out, they are the
 *   months meta.json lists; a caller that can see the folder (the copy saved from Drive) passes the
 *   files that are really there, as the website does.
 * @param readFile gives a file's text by name, or null when there is no such file
 */
fun readRawDatabase(
    source: DataSource,
    fetchedAt: String,
    folderId: String = "",
    monthFileNames: List<String>? = null,
    readFile: (fileName: String) -> String?,
): RawDatabase {
    val metaText = readFile(META_FILE_NAME) ?: throw UnreadableDatabase("$META_FILE_NAME is missing.")
    val meta = DatabaseJson.decodeFromString<RawMeta>(metaText)

    val monthFiles = mutableListOf<RawMonthFile>()
    for (fileName in monthFileNames ?: meta.months.map(::monthFileName)) {
        val monthText = readFile(fileName) ?: throw UnreadableDatabase("$fileName is missing.")
        monthFiles.add(DatabaseJson.decodeFromString<RawMonthFile>(monthText))
    }

    // The app's own settings. A missing or damaged file is no reason to fail the whole load.
    val appSettings: JsonElement? = readFile(SETTINGS_FILE_NAME)?.let { settingsText ->
        try {
            DatabaseJson.parseToJsonElement(settingsText)
        } catch (_: Exception) {
            null
        }
    }

    return assembleRawDatabase(meta, monthFiles, source, fetchedAt, folderId, appSettings)
}
