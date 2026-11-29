// Where a finished export goes: into the Downloads folder, or to another app through the share
// sheet (Drive, Gmail, Samsung Notes…). The website just downloads the file (saveFile in
// public/js/ui/export-sheet.js); a phone has these two ways instead. The same two ways serve the PDF
// spending report and the CSV of transactions; only the file's MIME type differs.

package me.parjanya.fintrack.export

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** The only folder of the app's cache that other apps may be handed files from (res/xml/report_file_paths.xml). */
private const val REPORTS_FOLDER = "reports"

/** The PDF spending report's MIME type. The CSV's is CSV_MIME_TYPE in core/export/TransactionsCsv.kt. */
const val PDF_MIME_TYPE = "application/pdf"

/**
 * A shared report is kept this long, so the app it went to (a Gmail draft, Drive's upload) can still
 * read it, and then deleted: a PDF or CSV of your finances shouldn't sit in the cache for good.
 */
private const val KEEP_SHARED_REPORTS_MS = 60 * 60 * 1000L

/**
 * Saves a report in the phone's Downloads folder (where Files and "My Files" show it) and returns
 * the file's name as saved. Android adds " (1)" itself when a file with that name is already there.
 * Needs no permission on Android 10 and later, which is all the app supports.
 *
 * Call it off the main thread.
 *
 * @param mimeType [PDF_MIME_TYPE] or CSV_MIME_TYPE, so Files opens the file with the right app
 * @param writeReport writes the file's bytes to the stream it is given
 * @throws IOException when Downloads can't be written to
 */
fun saveReportToDownloads(context: Context, fileName: String, mimeType: String, writeReport: (OutputStream) -> Unit) {
    val resolver = context.contentResolver

    // IS_PENDING hides the file from other apps until it is complete, so nobody opens half a file.
    val details = android.content.ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
        put(MediaStore.Downloads.MIME_TYPE, mimeType)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, details) ?: throw IOException("Couldn't create the file in Downloads")

    try {
        val stream = resolver.openOutputStream(uri) ?: throw IOException("Couldn't open the file in Downloads")
        stream.use(writeReport)

        details.clear()
        details.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, details, null, null)
    } catch (problem: Exception) {
        resolver.delete(uri, null, null) // don't leave a broken file behind
        throw problem
    }
}

/**
 * Deletes shared reports older than an hour. Called when the app starts and before each new share.
 * Call it off the main thread.
 */
fun forgetOldReports(context: Context) {
    val folder = File(context.cacheDir, REPORTS_FOLDER)
    val oldestKept = System.currentTimeMillis() - KEEP_SHARED_REPORTS_MS
    folder.listFiles()?.filter { report -> report.lastModified() < oldestKept }?.forEach { report -> report.delete() }
}

/**
 * Writes a report into the app's private cache, ready to be shared. Reports shared more than an hour
 * ago are deleted first (see [forgetOldReports]).
 *
 * Call it off the main thread.
 *
 * @return the file; pass it to [shareReport]
 */
fun writeReportToCache(context: Context, fileName: String, writeReport: (OutputStream) -> Unit): File {
    val folder = File(context.cacheDir, REPORTS_FOLDER)
    folder.mkdirs()
    forgetOldReports(context)

    val file = File(folder, fileName)
    try {
        file.outputStream().use(writeReport)
    } catch (problem: Exception) {
        file.delete()
        throw problem
    }
    return file
}

/**
 * Opens Android's share sheet for a report written by [writeReportToCache]. The other app is
 * given read access to just this one file, through the FileProvider declared in the manifest.
 *
 * @param mimeType [PDF_MIME_TYPE] or CSV_MIME_TYPE: the share sheet offers the apps that take that kind of file
 */
fun shareReport(context: Context, file: File, mimeType: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
        clipData = ClipData.newRawUri(file.name, uri) // what carries the read permission to the chosen app
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val chooser = Intent.createChooser(send, if (mimeType == PDF_MIME_TYPE) "Share spending report" else "Share transactions")
    if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
}
