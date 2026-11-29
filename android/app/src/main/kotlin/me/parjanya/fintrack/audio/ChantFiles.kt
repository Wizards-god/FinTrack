// Getting a verse's chant onto the phone: the website's index of chants and the WAV for the verse asked
// for, fetched the first time and kept in the app's private files so every later play is instant and
// works offline.
//
// Plain HttpURLConnection, as the rest of the app does without a library. A download goes into a
// temporary file first and is renamed only once it has all arrived, so a cut-off download is never played.

package me.parjanya.fintrack.audio

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.verses.VerseChant
import me.parjanya.fintrack.core.verses.chantsFromJson
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlin.coroutines.coroutineContext

private const val CHANTS_ADDRESS = "https://fintrack.parjanya.me/audio/verses"

private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000

/** The biggest chant is about 1 MB and the index a few KB; anything far over is not what we asked for. */
private const val MOST_WAV_BYTES = 4_000_000
private const val MOST_INDEX_BYTES = 200_000

private const val BUFFER_BYTES = 32 * 1024

/** Verse ids are lowercase words joined by dashes; anything else never becomes part of a file name or address. */
private val SAFE_ID = Regex("[a-z0-9-]{1,80}")

/** What asking for a chant comes to. */
sealed interface ChantFetch {
    /** The recording is on the phone, with its line starts. */
    class Ready(val file: File, val chant: VerseChant) : ChantFetch

    /** The website has no recording for this verse. */
    data object NoChant : ChantFetch

    /** The recording isn't on the phone yet and the website couldn't be reached. */
    data object NeedsConnection : ChantFetch
}

class ChantFiles(context: Context) {
    private val folder = File(context.filesDir, "verse-audio")
    private val indexFile = File(folder, "index.json")

    /** The index as last read, so a second play in the same run doesn't read the file again. */
    @Volatile
    private var chants: Map<String, VerseChant>? = null

    private var hasClearedLeftovers = false

    /**
     * The chant for [verseId], fetching what's missing. Runs on an IO thread, and stops early if the
     * caller is cancelled (the person tapped stop while it was downloading).
     */
    suspend fun chantFor(verseId: String): ChantFetch = withContext(Dispatchers.IO) {
        if (!SAFE_ID.matches(verseId)) return@withContext ChantFetch.NoChant
        folder.mkdirs()
        clearLeftoversOnce()

        val wav = File(folder, "$verseId.wav")
        // A verse already on the phone needs no network at all, not even for the index.
        val knownChant = chants()[verseId]
        if (knownChant != null && wav.length() > 0) return@withContext ChantFetch.Ready(wav, knownChant)

        try {
            val chant = knownChant ?: chantFromFreshIndex(verseId) ?: return@withContext ChantFetch.NoChant
            if (wav.length() == 0L && !download("$CHANTS_ADDRESS/$verseId.wav", wav, MOST_WAV_BYTES)) {
                return@withContext ChantFetch.NoChant
            }
            ChantFetch.Ready(wav, chant)
        } catch (_: IOException) {
            ChantFetch.NeedsConnection
        }
    }

    /** The index saved on the phone, or nothing when there isn't one (or it can't be read). */
    private fun chants(): Map<String, VerseChant> {
        chants?.let { return it }
        val saved = runCatching { chantsFromJson(indexFile.readText()) }.getOrDefault(emptyMap())
        chants = saved
        return saved
    }

    /**
     * Asks the website for a fresh index, in case the verse was added since the one on the phone was saved.
     * With no connection, an index already on the phone that lacks the verse is the best answer there is.
     */
    private suspend fun chantFromFreshIndex(verseId: String): VerseChant? {
        try {
            return refreshedChants()[verseId]
        } catch (problem: IOException) {
            if (chants().isNotEmpty()) return null
            throw problem
        }
    }

    /**
     * Fetches the index again and keeps it. A website with no index (404) simply has no chants, so that
     * is an empty answer; an answer that isn't an index, or can't be reached, is an error.
     */
    private suspend fun refreshedChants(): Map<String, VerseChant> {
        if (!download("$CHANTS_ADDRESS/index.json", indexFile, MOST_INDEX_BYTES, mustBeIndex = true)) {
            return emptyMap()
        }
        chants = null
        return chants()
    }

    /** A download that was cut off by the app being closed leaves a temporary file; remove those once. */
    private fun clearLeftoversOnce() {
        if (hasClearedLeftovers) return
        hasClearedLeftovers = true
        folder.listFiles { file -> file.name.endsWith(".part") }?.forEach { file -> file.delete() }
    }

    /**
     * Downloads [address] into [target]. False when the website says it has no such file (404); an
     * IOException when it can't be reached, answers with an error, or sends too much.
     */
    private suspend fun download(address: String, target: File, mostBytes: Int, mustBeIndex: Boolean = false): Boolean {
        val part = File.createTempFile("chant", ".part", folder)
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS

            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return false
            if (status != HttpURLConnection.HTTP_OK) throw IOException("The website answered $status")
            if (connection.contentLengthLong > mostBytes) throw IOException("The file is bigger than expected")

            var total = 0
            val piece = ByteArray(BUFFER_BYTES)
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(piece)
                        if (count < 0) break
                        total += count
                        if (total > mostBytes) throw IOException("The file is bigger than expected")
                        output.write(piece, 0, count)
                    }
                }
            }
            if (total == 0) throw IOException("The file came empty")
            // A body that isn't the length the website promised was cut off (or isn't the file).
            if (connection.contentLengthLong >= 0 && connection.contentLengthLong != total.toLong()) throw IOException("The file was cut off")
            if (mustBeIndex && chantsFromJson(part.readText()).isEmpty()) throw IOException("Not an index of chants")

            if (!part.renameTo(target)) {
                target.delete()
                if (!part.renameTo(target)) throw IOException("Could not keep the file")
            }
            return true
        } finally {
            connection.disconnect()
            part.delete() // gone already after a successful rename; this clears a failed or cancelled one
        }
    }
}
