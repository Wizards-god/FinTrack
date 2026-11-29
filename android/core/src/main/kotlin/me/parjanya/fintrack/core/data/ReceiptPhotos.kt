// Snap a receipt: a photo taken with the phone's camera from Review goes up to the FinTrack folder in Drive,
// the same way a screenshot shared to FinTrack does (app's data/ScreenshotQueue.kt). This file holds the
// parts that don't need Android: what the photo is called in Drive, what kind of picture the camera app
// saved, and the words the upload sheet and its toasts use when the batch is receipts rather than screenshots.
//
// The share path's wording stays exactly as it was: a batch with no receipt photos in it reads
// "Upload 5 screenshots to FinTrack?" as before.

package me.parjanya.fintrack.core.data

import me.parjanya.fintrack.core.format.countOf
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "Nov 29, 9.35", the part of a receipt photo's name before am or pm. */
private val RECEIPT_PHOTO_TIME = DateTimeFormatter.ofPattern("MMM d, h.mm", Locale.US)

/**
 * What a receipt photo is called in Drive: "Receipt - Nov 29, 9.35 am.jpg". Named the way notes from the phone
 * are ("Note from phone - Nov 17, 9.35 am.txt"): dots, not colons, since Drive allows colons but a copy
 * downloaded onto Windows wouldn't. Am and pm are written out here rather than left to the phone's locale, so
 * the name is the same on every phone.
 *
 * @param takenAt when the photo was taken, on this phone's clock
 * @param extension the picture's extension without the dot ("jpg", "heic"…)
 */
fun receiptPhotoFileName(takenAt: LocalDateTime, extension: String = "jpg"): String {
    val halfOfDay = if (takenAt.hour < 12) "am" else "pm"
    return "Receipt - ${takenAt.format(RECEIPT_PHOTO_TIME)} $halfOfDay.$extension"
}

/** What kind of picture a file holds, by its type and usual extension. */
data class PhotoType(val mimeType: String, val extension: String) {
    companion object {
        val JPEG = PhotoType("image/jpeg", "jpg")
        val PNG = PhotoType("image/png", "png")
        val HEIC = PhotoType("image/heic", "heic")
        val WEBP = PhotoType("image/webp", "webp")
    }
}

/** How many bytes from the start of a file [photoTypeOf] needs to see. */
const val PHOTO_HEADER_BYTES = 12

/**
 * Tells what kind of picture a camera app saved from the first few bytes of the file. Camera apps save a
 * JPEG when they're handed a file to write into, but a phone set to "high efficiency pictures" could save a
 * HEIC instead, and Drive and the nightly sync should be told the truth.
 *
 * @param header the file's first bytes ([PHOTO_HEADER_BYTES] is enough; fewer is fine)
 * @return the picture's type, or null when it isn't one of the kinds a camera saves
 */
fun photoTypeOf(header: ByteArray): PhotoType? {
    fun byteAt(index: Int): Int = if (index < header.size) header[index].toInt() and 0xFF else -1
    fun textAt(index: Int, length: Int): String {
        if (index + length > header.size) return ""
        return String(header, index, length, Charsets.ISO_8859_1)
    }

    return when {
        byteAt(0) == 0xFF && byteAt(1) == 0xD8 && byteAt(2) == 0xFF -> PhotoType.JPEG
        byteAt(0) == 0x89 && textAt(1, 3) == "PNG" -> PhotoType.PNG
        textAt(0, 4) == "RIFF" && textAt(8, 4) == "WEBP" -> PhotoType.WEBP
        // HEIC and HEIF: an "ftyp" box at byte 4, then the brand.
        textAt(4, 4) == "ftyp" && textAt(8, 4) in setOf("heic", "heix", "hevc", "heim", "heis", "mif1", "msf1") -> PhotoType.HEIC
        else -> null
    }
}

/** What a batch waiting for Drive is made of, which decides whether it's called screenshots, receipts or files. */
private enum class BatchKind { SCREENSHOTS, RECEIPTS, MIXED }

private fun batchKind(files: Int, receiptPhotos: Int): BatchKind = when {
    receiptPhotos <= 0 -> BatchKind.SCREENSHOTS
    receiptPhotos >= files -> BatchKind.RECEIPTS
    else -> BatchKind.MIXED
}

/**
 * The upload sheet's question. "Upload 5 screenshots to FinTrack?" for a share, as it always was; "Upload this
 * receipt to FinTrack?" for one photo from Snap a receipt; "Upload 3 files to FinTrack?" when a share and a
 * photo happen to be waiting together.
 *
 * @param files how many files the sheet is asking about
 * @param receiptPhotos how many of them are photos from Snap a receipt
 */
fun uploadQuestion(files: Int, receiptPhotos: Int): String = when (batchKind(files, receiptPhotos)) {
    BatchKind.SCREENSHOTS -> "Upload ${countOf(files, "screenshot")} to FinTrack?"
    BatchKind.RECEIPTS -> if (files == 1) "Upload this receipt to FinTrack?" else "Upload ${countOf(files, "receipt")} to FinTrack?"
    BatchKind.MIXED -> "Upload ${countOf(files, "file")} to FinTrack?"
}

/**
 * The first words of the progress banner at the top of the pages while files go up: "Uploading screenshots",
 * "Uploading receipt", "Uploading receipts" or "Uploading files" (a share and a photo waiting together).
 *
 * @param files how many files are going up
 * @param receiptPhotos how many of them are photos from Snap a receipt
 */
fun uploadingBannerText(files: Int, receiptPhotos: Int): String = when (batchKind(files, receiptPhotos)) {
    BatchKind.SCREENSHOTS -> "Uploading screenshots"
    BatchKind.RECEIPTS -> if (files == 1) "Uploading receipt" else "Uploading receipts"
    BatchKind.MIXED -> "Uploading files"
}

/**
 * The toast once files are in Drive: "Uploaded 5 screenshots. Tonight's sync reads them." or "Uploaded the
 * receipt. Tonight's sync reads it."
 *
 * @param files how many went
 * @param receiptPhotos how many of them were photos from Snap a receipt
 */
fun uploadedMessage(files: Int, receiptPhotos: Int): String {
    val what = when (batchKind(files, receiptPhotos)) {
        BatchKind.SCREENSHOTS -> countOf(files, "screenshot")
        BatchKind.RECEIPTS -> if (files == 1) "the receipt" else countOf(files, "receipt")
        BatchKind.MIXED -> countOf(files, "file")
    }
    return "Uploaded $what. Tonight's sync reads ${if (files == 1) "it" else "them"}."
}

/**
 * What to say when nothing could go yet: the files are safe on the phone. "Your screenshots are saved on this
 * phone and will be uploaded at the next sync." for a share, as it always was; "Your receipt is saved…" for a photo.
 *
 * @param files how many are waiting
 * @param receiptPhotos how many of them are photos from Snap a receipt
 */
fun keptOnPhoneMessage(files: Int, receiptPhotos: Int): String {
    val what = when (batchKind(files, receiptPhotos)) {
        BatchKind.SCREENSHOTS -> "Your screenshots are"
        BatchKind.RECEIPTS -> if (files == 1) "Your receipt is" else "Your receipts are"
        BatchKind.MIXED -> "Your files are"
    }
    return "$what saved on this phone and will be uploaded at the next sync."
}
