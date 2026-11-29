// Talking to GitHub for a new build: asking which release is the newest, and downloading its APK.
//
// Plain HttpURLConnection, as the rest of the app's Drive code does without a library. Only Android's own
// classes and :core are used here, so this file type-checks against Android's API on its own (fwcheck.sh);
// AppUpdates.kt is the part that knows about the rest of the app.
//
// A download is checked as it comes: every redirect has to stay on GitHub over https (core isAllowedRedirect),
// the size has to be the one GitHub published, and the sha256 of what arrived has to be GitHub's. It goes into
// a ".part" file first, renamed only once it has passed, and anything that goes wrong (or Cancel) deletes it.

package me.parjanya.fintrack.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.update.AppRelease
import me.parjanya.fintrack.core.update.LATEST_RELEASE_URL
import me.parjanya.fintrack.core.update.UpdateProblem
import me.parjanya.fintrack.core.update.downloadPercent
import me.parjanya.fintrack.core.update.hexOf
import me.parjanya.fintrack.core.update.isAllowedDownloadUrl
import me.parjanya.fintrack.core.update.isAllowedRedirect
import me.parjanya.fintrack.core.update.problemWithDownload
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URISyntaxException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** How long to wait for GitHub to answer at all, and between pieces of an answer. */
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000

/** GitHub asks every client to say who it is; nothing about the phone or the person goes in it. */
private const val USER_AGENT = "FinTrack-Android"

/** github.com sends a download to its file server in one hop; a few more are allowed in case that changes. */
private const val MOST_REDIRECTS = 5

/** A release's JSON is a few kilobytes; anything far bigger isn't a release. */
private const val MOST_RELEASE_JSON_BYTES = 1_000_000

private const val BUFFER_BYTES = 64 * 1024

/**
 * GitHub's answer about the repository's latest release, as text (core parseLatestRelease reads it), or ""
 * when the repository has no release at all (GitHub's 404). Blocking: call it off the main thread.
 *
 * @throws IOException when GitHub can't be reached or answers with an error (including its hourly limit)
 */
fun fetchLatestReleaseText(): String {
    val connection = URI(LATEST_RELEASE_URL).toURL().openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", USER_AGENT)

        val code = connection.responseCode
        if (code == HttpURLConnection.HTTP_NOT_FOUND) return ""
        if (code != HttpURLConnection.HTTP_OK) throw IOException("GitHub answered $code")

        val bytes = connection.inputStream.use { input -> readAtMost(input, MOST_RELEASE_JSON_BYTES) }
        return bytes.toString(Charsets.UTF_8)
    } finally {
        connection.disconnect()
    }
}

/** Reads the whole stream, but stops with an IOException past [limit] bytes. */
private fun readAtMost(input: java.io.InputStream, limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(BUFFER_BYTES)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        out.write(buffer, 0, read)
        if (out.size() > limit) throw IOException("The answer is too big to be a release")
    }
    return out.toByteArray()
}

/**
 * Downloads [release]'s APK to [destination] and checks it is exactly the file GitHub published. Answers null
 * when [destination] holds it, or what went wrong (and then nothing is left behind). Cancelling the coroutine
 * stops it and deletes what had come down.
 *
 * @param onProgress the whole percent so far, called each time it goes up (from a background thread)
 */
suspend fun downloadApk(release: AppRelease, destination: File, onProgress: (Int) -> Unit): UpdateProblem? = withContext(Dispatchers.IO) {
    val partFile = File(destination.parentFile, destination.name + ".part")
    var isFinished = false
    try {
        destination.parentFile?.mkdirs()
        destination.delete()
        val problem = downloadInto(release, partFile, onProgress)
        if (problem != null) return@withContext problem
        if (!partFile.renameTo(destination)) return@withContext UpdateProblem.DOWNLOAD_STOPPED
        isFinished = true
        null
    } catch (exception: IOException) {
        if (isOutOfSpace(exception)) UpdateProblem.NO_SPACE else UpdateProblem.DOWNLOAD_STOPPED
    } finally {
        // Whatever stopped it (a problem, an exception, Cancel), nothing half-done stays on the phone.
        partFile.delete()
        if (!isFinished) destination.delete()
    }
}

/** Follows github.com's redirect to the file server, then streams the file into [file], checking as it goes. */
private suspend fun downloadInto(release: AppRelease, file: File, onProgress: (Int) -> Unit): UpdateProblem? {
    if (!isAllowedDownloadUrl(release.apkUrl)) return UpdateProblem.UNEXPECTED_SERVER

    var address = release.apkUrl
    for (hop in 0..MOST_REDIRECTS) {
        coroutineContext.ensureActive()
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false // each hop is checked here instead
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept", "application/octet-stream")

            val code = connection.responseCode
            if (code in REDIRECT_CODES) {
                val next = resolveRedirect(address, connection.getHeaderField("Location")) ?: return UpdateProblem.UNEXPECTED_SERVER
                if (!isAllowedRedirect(next)) return UpdateProblem.UNEXPECTED_SERVER
                address = next
                continue
            }
            if (code != HttpURLConnection.HTTP_OK) return UpdateProblem.DOWNLOAD_STOPPED

            // The server says how big the file is before sending it: a different size is the wrong file.
            val announcedBytes = connection.contentLengthLong
            if (announcedBytes >= 0 && announcedBytes != release.sizeBytes) return UpdateProblem.DOWNLOAD_MISMATCH

            return streamAndCheck(connection, release, file, onProgress)
        } finally {
            connection.disconnect()
        }
    }
    return UpdateProblem.UNEXPECTED_SERVER // redirected round and round
}

/** 301, 302, 303, 307 and 308: "it's over there". */
private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

/** Where a redirect points, made absolute, or null when the Location header is missing or not an address. */
private fun resolveRedirect(from: String, location: String?): String? {
    if (location.isNullOrEmpty()) return null
    return try {
        URI(from).resolve(location).toString()
    } catch (_: URISyntaxException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Reads the body into [file], working out its sha256 on the way, and compares both size and sha256 with GitHub's. */
private suspend fun streamAndCheck(connection: HttpURLConnection, release: AppRelease, file: File, onProgress: (Int) -> Unit): UpdateProblem? {
    val digest = MessageDigest.getInstance("SHA-256")
    var bytesSoFar = 0L
    var lastPercent = -1
    onProgress(0)

    connection.inputStream.use { input ->
        file.outputStream().use { output ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                coroutineContext.ensureActive() // Cancel stops it here; downloadApk deletes the file
                val read = input.read(buffer)
                if (read < 0) break
                bytesSoFar += read
                if (bytesSoFar > release.sizeBytes) return UpdateProblem.DOWNLOAD_MISMATCH
                digest.update(buffer, 0, read)
                output.write(buffer, 0, read)

                val percent = downloadPercent(bytesSoFar, release.sizeBytes)
                if (percent > lastPercent) {
                    lastPercent = percent
                    onProgress(percent)
                }
            }
            output.fd.sync()
        }
    }
    return problemWithDownload(release, bytesSoFar, hexOf(digest.digest()))
}

/** True when an IOException means the phone's storage is full (Android says ENOSPC). */
private fun isOutOfSpace(exception: IOException): Boolean {
    val message = exception.message.orEmpty()
    return message.contains("ENOSPC") || message.contains("No space left", ignoreCase = true)
}
