// The rules for screenshots and receipts shared to FinTrack: which files may go up to Drive, how many at
// once, and what each one is called there. The same rules as the website's Add screenshots button
// (public/js/data/screenshots.js), so a file is treated the same whichever way it was chosen.

package me.parjanya.fintrack.core.data

/** A big batch is fine, but this stops a whole photo library going up by accident. */
const val MOST_SCREENSHOTS_AT_ONCE = 50

/** True for the files that may be uploaded: images and PDFs (a receipt). */
fun isImageOrPdf(mimeType: String): Boolean {
    return mimeType.startsWith("image/") || mimeType == "application/pdf"
}

/**
 * Gives each file a name that no other file in the batch, and no file already in the folder, has: a second
 * "Screenshot.png" becomes "Screenshot (2).png".
 *
 * @param names the files' own names, in order
 * @param takenNames the names the folder holds already
 * @return the names to upload them under, in the same order
 */
fun uniqueFileNames(names: List<String>, takenNames: Collection<String>): List<String> {
    val used = HashSet(takenNames)
    return names.map { fileName ->
        // A dot at the very start isn't an extension, so that name stays whole.
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val extension = if (dot > 0) fileName.substring(dot) else ""

        var name = fileName
        var copy = 2
        while (name in used) {
            name = "$stem ($copy)$extension"
            copy++
        }
        used.add(name)
        name
    }
}
