// The handful of Google Drive calls FinTrack makes, all of them reads: find the FinTrack/Database
// folder, list its files, download one. The same calls as the website's (public/js/google/drive.js).
//
// Every function here blocks while it talks to Google, so call them from a background thread.

package me.parjanya.fintrack.data.drive

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val DRIVE_API = "https://www.googleapis.com/drive/v3"
private const val DRIVE_UPLOAD_API = "https://www.googleapis.com/upload/drive/v3"

/** The key in a file's appProperties that marks it as one FinTrack made: { fintrack: "note" }. The website uses it too. */
private const val APP_PROPERTY = "fintrack"
private const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"

/** Where the database lives in Drive: a folder named Database inside a folder named FinTrack. */
private const val ROOT_FOLDER_NAME = "FinTrack"
private const val DATABASE_FOLDER_NAME = "Database"

/** How long to wait for Google before giving up, in milliseconds. */
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000

/** Drive answers an upload only once it has all arrived, so a big file on a slow connection is given longer. */
private const val UPLOAD_READ_TIMEOUT_MS = 120_000

/** The kind kept with an uploaded screenshot or receipt, so FinTrack recognises its own uploads. */
private const val SCREENSHOT_KIND = "screenshot"

/** Opens a file in Drive's own viewer (the website's driveFileLink). */
fun driveFileLink(fileId: String): String = "https://drive.google.com/file/d/${URLEncoder.encode(fileId, "UTF-8")}/view"

/** Opens a folder in Drive (the website's driveFolderLink). */
fun driveFolderLink(folderId: String): String = "https://drive.google.com/drive/folders/${URLEncoder.encode(folderId, "UTF-8")}"

/** Drive refused the access token (it expired or was withdrawn). Ask for a fresh one and try again. */
class SignInNeeded : IOException("Google sign-in has expired.")

/** Drive refused to save: FinTrack hasn't been given permission to save notes yet. */
class SavingNotAllowed : IOException("Allow FinTrack to save to your Drive first.")

/** Drive answered with an error, or the database isn't where it should be. */
class DriveProblem(message: String) : IOException(message)

/** A file's bytes as Drive sent them, with the type Drive says it is ("image/jpeg", "application/pdf"). */
class DownloadedFile(val bytes: ByteArray, val contentType: String)

@Serializable
private data class DriveAbout(val user: DriveUser? = null)

@Serializable
private data class DriveUser(val emailAddress: String = "")

/** One file in Drive, as much of it as FinTrack asks for. */
@Serializable
data class DriveFile(
    val id: String,
    val name: String = "",
    val modifiedTime: String = "",
    /** The note Drive keeps with a file. FinTrack's change files hold their change here, as JSON. */
    val description: String = "",
    val createdTime: String = "",
)

@Serializable
private data class DriveFileList(
    val nextPageToken: String? = null,
    val files: List<DriveFile> = emptyList(),
)

@Serializable
private data class DriveParents(val parents: List<String> = emptyList())

/** What Drive is told about a new file. */
@Serializable
private data class DriveNewFile(
    val name: String,
    val parents: List<String>,
    val mimeType: String,
    val appProperties: Map<String, String>,
    val description: String? = null,
)

@Serializable
private data class DriveErrorBody(val error: DriveErrorDetail? = null)

@Serializable
private data class DriveErrorDetail(
    val message: String = "",
    val errors: List<DriveErrorReason> = emptyList(),
)

/** Why Drive refused, in its own words: "insufficientPermissions", "rateLimitExceeded"… */
@Serializable
private data class DriveErrorReason(val reason: String = "")

/** The reasons that mean FinTrack hasn't been given permission to save (drive.file). */
private val NO_PERMISSION_REASONS = setOf("insufficientPermissions", "insufficientScopes", "appNotAuthorizedToFile", "forbidden")

private val driveJson = Json { ignoreUnknownKeys = true }

class DriveClient(private val accessToken: String) {
    /** Finds FinTrack/Database by name and answers its folder id. */
    fun findDatabaseFolder(): String {
        val isFolder = "mimeType = '$FOLDER_MIME_TYPE' and trashed = false"
        val rootFolders = searchFiles("name = ${quoted(ROOT_FOLDER_NAME)} and $isFolder")
        for (rootFolder in rootFolders) {
            val databaseFolders = searchFiles("name = ${quoted(DATABASE_FOLDER_NAME)} and '${rootFolder.id}' in parents and $isFolder")
            if (databaseFolders.isNotEmpty()) return databaseFolders.first().id
        }
        throw DriveProblem("Couldn't find a \"$ROOT_FOLDER_NAME/$DATABASE_FOLDER_NAME\" folder in your Drive.")
    }

    /**
     * Lists the database files by name. If a name shows up twice (a nightly run that died halfway
     * through replacing a file), the newest copy wins.
     */
    fun listDatabaseFiles(folderId: String): Map<String, DriveFile> {
        val files = searchFiles("'$folderId' in parents and trashed = false and mimeType != '$FOLDER_MIME_TYPE'")
        val newestByName = LinkedHashMap<String, DriveFile>()
        for (file in files) {
            val alreadySeen = newestByName[file.name]
            if (alreadySeen == null || file.modifiedTime > alreadySeen.modifiedTime) newestByName[file.name] = file
        }
        return newestByName
    }

    /** A file's content as text. */
    fun downloadText(fileId: String): String {
        return get("/files/${encode(fileId)}", mapOf("alt" to "media"))
    }

    /**
     * The email of the Google account that is signed in, or "" when Drive doesn't say. Like the
     * website's rememberWhoIsSignedIn(), it's only for showing in Accounts.
     */
    fun signedInEmail(): String {
        val answer = get("/about", mapOf("fields" to "user(emailAddress)"))
        return driveJson.decodeFromString<DriveAbout>(answer).user?.emailAddress.orEmpty()
    }

    /**
     * A file's raw bytes, for a receipt photo. Receipts can be large, so a file over [maxBytes] is
     * refused (null) rather than held in memory.
     */
    fun downloadFile(fileId: String, maxBytes: Int): DownloadedFile? {
        val address = "$DRIVE_API/files/${encode(fileId)}?alt=media"
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $accessToken")

            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_UNAUTHORIZED) throw SignInNeeded()
            if (status !in 200..299) throw DriveProblem("Drive returned $status")
            if (connection.contentLength > maxBytes) return null

            // Read in pieces, so a file that turns out bigger than it said stops being read at the limit.
            val collected = ByteArrayOutputStream()
            val piece = ByteArray(16 * 1024)
            connection.inputStream.use { stream ->
                while (true) {
                    val count = stream.read(piece)
                    if (count < 0) break
                    collected.write(piece, 0, count)
                    if (collected.size() > maxBytes) return null
                }
            }
            return DownloadedFile(collected.toByteArray(), connection.contentType.orEmpty())
        } finally {
            connection.disconnect()
        }
    }

    /* ---------------------------------------------------------------------- */
    /* Saving (needs the drive.file permission, see GoogleAuth)               */
    /* ---------------------------------------------------------------------- */

    /**
     * The FinTrack folder: where the nightly sync looks for new files. It's the parent of the Database
     * folder, so it's found from that.
     */
    fun findInboxFolder(databaseFolderId: String): String {
        val answer = get("/files/${encode(databaseFolderId)}", mapOf("fields" to "parents"))
        return driveJson.decodeFromString<DriveParents>(answer).parents.firstOrNull()
            ?: throw DriveProblem("Couldn't find the \"$ROOT_FOLDER_NAME\" folder that holds your database.")
    }

    /**
     * Creates a text file in [parentId]. [kind] is kept with the file (in its appProperties) so FinTrack
     * recognises its own files again without opening them, and [description] is a note Drive keeps with
     * it (a change file keeps its change there). Answers the new file's id.
     */
    fun createTextFile(
        name: String,
        parentId: String,
        text: String,
        kind: String,
        mimeType: String = "text/plain",
        description: String = "",
    ): String {
        val details = DriveNewFile(
            name = name,
            parents = listOf(parentId),
            mimeType = mimeType,
            appProperties = mapOf(APP_PROPERTY to kind),
            description = description.ifEmpty { null },
        )
        val detailsJson = driveJson.encodeToString(DriveNewFile.serializer(), details)

        // A "multipart" upload is one request holding two parts: the file's details, then its content.
        val boundary = "fintrack-${System.currentTimeMillis()}"
        val lineBreak = "\r\n"
        val body = "--$boundary${lineBreak}Content-Type: application/json; charset=UTF-8$lineBreak$lineBreak$detailsJson$lineBreak" +
            "--$boundary${lineBreak}Content-Type: $mimeType; charset=UTF-8$lineBreak$lineBreak$text$lineBreak" +
            "--$boundary--"

        val answer = send("POST", "$DRIVE_UPLOAD_API/files?uploadType=multipart&fields=id", body, "multipart/related; boundary=$boundary")
        return driveJson.decodeFromString<DriveFile>(answer).id
    }

    /**
     * Creates a file from one kept on this phone (a screenshot, a receipt PDF) in [parentId], with its own
     * [mimeType]. Answers the new file's id.
     *
     * The file is streamed from disk rather than read into memory first, because a phone photo can be
     * several megabytes and a batch of them would not fit.
     */
    fun createBinaryFile(name: String, parentId: String, file: File, mimeType: String): String {
        val details = DriveNewFile(
            name = name,
            parents = listOf(parentId),
            mimeType = mimeType,
            appProperties = mapOf(APP_PROPERTY to SCREENSHOT_KIND),
        )
        val detailsJson = driveJson.encodeToString(DriveNewFile.serializer(), details)

        // The same two-part "multipart" upload as createTextFile, but the content part is the raw bytes.
        val boundary = "fintrack-${System.currentTimeMillis()}"
        val lineBreak = "\r\n"
        val beforeContent = "--$boundary${lineBreak}Content-Type: application/json; charset=UTF-8$lineBreak$lineBreak$detailsJson$lineBreak" +
            "--$boundary${lineBreak}Content-Type: $mimeType$lineBreak$lineBreak"
        val afterContent = "$lineBreak--$boundary--"
        val beforeBytes = beforeContent.toByteArray(Charsets.UTF_8)
        val afterBytes = afterContent.toByteArray(Charsets.UTF_8)

        val address = "$DRIVE_UPLOAD_API/files?uploadType=multipart&fields=id"
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = UPLOAD_READ_TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            // The length is known up front, so the body is sent as it is read instead of being held in memory.
            connection.setFixedLengthStreamingMode(beforeBytes.size + file.length() + afterBytes.size)
            connection.outputStream.use { stream ->
                stream.write(beforeBytes)
                file.inputStream().use { content -> content.copyTo(stream) }
                stream.write(afterBytes)
            }
            return driveJson.decodeFromString<DriveFile>(readResponse(connection, hasBody = true)).id
        } finally {
            connection.disconnect()
        }
    }

    /**
     * The names of the files FinTrack can see directly inside a folder (with drive.file, the files it put
     * there itself). Used to give an upload a name nothing there has.
     */
    fun listFileNames(parentId: String): List<String> {
        return searchFiles("'$parentId' in parents and trashed = false").map { file -> file.name }
    }

    /** Replaces the content of a file FinTrack created earlier (app-settings.json). */
    fun updateFileText(fileId: String, text: String, mimeType: String) {
        send("PATCH", "$DRIVE_UPLOAD_API/files/${encode(fileId)}?uploadType=media&fields=id", text, "$mimeType; charset=UTF-8")
    }

    /** Moves a file FinTrack created to Drive's trash (that's how a note or a change is undone). */
    fun trashFile(fileId: String) {
        send("PATCH", "$DRIVE_API/files/${encode(fileId)}?fields=id", """{"trashed":true}""", "application/json; charset=UTF-8")
    }

    /** The files of one [kind] that FinTrack created in a folder and that aren't in the trash, oldest first. */
    fun listAppFiles(parentId: String, kind: String): List<DriveFile> {
        return searchFiles("'$parentId' in parents and trashed = false and appProperties has { key='$APP_PROPERTY' and value=${quoted(kind)} }", orderBy = "createdTime")
    }

    /** Runs a Drive search. Results come back in pages; keep asking until there are no more. */
    private fun searchFiles(query: String, orderBy: String = "modifiedTime desc"): List<DriveFile> {
        val files = mutableListOf<DriveFile>()
        var pageToken: String? = null
        do {
            val parameters = buildMap {
                put("q", query)
                put("fields", "nextPageToken,files(id,name,modifiedTime,description,createdTime)")
                put("pageSize", "1000")
                put("orderBy", orderBy)
                pageToken?.let { token -> put("pageToken", token) }
            }
            val page = driveJson.decodeFromString<DriveFileList>(get("/files", parameters))
            files.addAll(page.files)
            pageToken = page.nextPageToken
        } while (pageToken != null)
        return files
    }

    /** Sends one GET request to Drive with the access token and answers the response as text. */
    private fun get(path: String, parameters: Map<String, String>): String {
        val query = parameters.entries.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        return send("GET", "$DRIVE_API$path?$query", body = null, contentType = null)
    }

    /** Sends one request to Google with the access token, and answers the response as text. */
    private fun send(method: String, address: String, body: String?, contentType: String?): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            // HttpURLConnection doesn't know PATCH, so it goes as a POST that Google reads as a PATCH.
            if (method == "PATCH") {
                connection.requestMethod = "POST"
                connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else {
                connection.requestMethod = method
            }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { stream -> stream.write(body.toByteArray(Charsets.UTF_8)) }
            }

            return readResponse(connection, hasBody = body != null)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Reads Drive's answer to a request that has been sent, as text. An expired token, a refused save and
     * other errors become the exceptions the callers know.
     *
     * @param hasBody true for a request that sends something (a save), where a 403 means "not allowed to save"
     */
    private fun readResponse(connection: HttpURLConnection, hasBody: Boolean): String {
        val status = connection.responseCode
        if (status == HttpURLConnection.HTTP_UNAUTHORIZED) throw SignInNeeded()
        if (status !in 200..299) {
            val detail = readError(connection)
            // A save refused for lack of permission means FinTrack hasn't been allowed to save yet.
            // Other refusals (too many requests, a full Drive) are reported as they are.
            val isNoPermission = detail?.errors.orEmpty().any { error -> error.reason in NO_PERMISSION_REASONS }
            if (status == HttpURLConnection.HTTP_FORBIDDEN && hasBody && (detail == null || isNoPermission)) throw SavingNotAllowed()
            throw DriveProblem(detail?.message?.ifEmpty { null } ?: "Drive returned $status")
        }

        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() }
    }

    /** Reads Google's error answer, or null when it sent none that can be read. */
    private fun readError(connection: HttpURLConnection): DriveErrorDetail? {
        return try {
            val body = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { reader -> reader.readText() }.orEmpty()
            driveJson.decodeFromString<DriveErrorBody>(body).error
        } catch (_: Exception) {
            null
        }
    }

    /** Drive's search language puts names in single quotes, so quotes and backslashes need escaping. */
    private fun quoted(text: String): String = "'" + text.replace("\\", "\\\\").replace("'", "\\'") + "'"

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8")
}
