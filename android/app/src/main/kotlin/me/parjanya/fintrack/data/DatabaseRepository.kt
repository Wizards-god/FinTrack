// Loading the database: from the demo that ships inside the app, from the copy saved on this phone,
// or fresh from Google Drive. Reading and translating the files happens off the main thread, so the
// screen never waits on it.
//
// Whatever was loaded last is kept in `current`. The screens watch it, so when the 5 am sync brings
// new data while the app is open, they redraw by themselves.

package me.parjanya.fintrack.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.MONTH_FILE_NAME
import me.parjanya.fintrack.core.data.META_FILE_NAME
import me.parjanya.fintrack.core.data.RawDatabase
import me.parjanya.fintrack.core.data.SETTINGS_FILE_NAME
import me.parjanya.fintrack.core.data.buildDatabase
import me.parjanya.fintrack.core.data.cleanSettings
import me.parjanya.fintrack.core.data.readRawDatabase
import me.parjanya.fintrack.data.drive.DriveClient
import me.parjanya.fintrack.data.drive.DriveProblem
import java.io.FileNotFoundException
import java.time.Instant

/** A database ready to show, with the settings that travel with it (budgets, saved searches…). */
data class LoadedData(
    val database: Database,
    val settings: AppSettings,
)

class DatabaseRepository(private val context: Context) {
    /** Where the demo files sit inside the app (copied from public/demo when the app is built). */
    private val demoFolder = "demo"

    private val savedCopy = SavedCopy(context)

    private val mutableCurrent = MutableStateFlow<LoadedData?>(null)

    /** The data on screen right now; null while nothing is loaded. */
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
     * Downloads the database from Drive, keeps a copy on this phone, and shows it.
     *
     * @param accessToken from GoogleAuth
     * @throws me.parjanya.fintrack.data.drive.SignInNeeded when Drive refuses the token
     * @throws java.io.IOException when Drive can't be reached or the database isn't there
     */
    suspend fun syncFromDrive(accessToken: String): LoadedData = withContext(Dispatchers.IO) {
        val drive = DriveClient(accessToken)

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

        // Read it before saving it: a download that can't be read must not replace a good saved copy.
        val fetchedAt = Instant.now().toString()
        val monthFileNames = texts.keys.filter { name -> MONTH_FILE_NAME.matches(name) }.sorted()
        val raw = readRawDatabase(DataSource.DRIVE, fetchedAt, folderId, monthFileNames) { fileName -> texts[fileName] }
        val loaded = LoadedData(database = buildDatabase(raw), settings = cleanSettings(raw.appSettings))

        savedCopy.replace(texts, fetchedAt, folderId)
        mutableCurrent.value = loaded
        loaded
    }

    /** Signing out, or leaving the demo: nothing is on screen any more, and the saved copy is deleted. */
    suspend fun forgetEverything() = withContext(Dispatchers.IO) {
        savedCopy.delete()
        mutableCurrent.value = null
    }

    /** Leaving the demo: nothing is on screen any more. A real saved copy, if there is one, stays. */
    fun closeDemo() {
        mutableCurrent.value = null
    }

    private fun show(raw: RawDatabase): LoadedData {
        val loaded = LoadedData(database = buildDatabase(raw), settings = cleanSettings(raw.appSettings))
        mutableCurrent.value = loaded
        return loaded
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
