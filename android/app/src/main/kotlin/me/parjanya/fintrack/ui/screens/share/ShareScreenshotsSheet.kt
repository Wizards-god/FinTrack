// What happens when images or a PDF are shared to FinTrack: a sheet asks "Upload 5 screenshots to FinTrack?"
// with a small thumbnail of each, and Upload or Cancel. The files are already copied onto the phone by then
// (data/ScreenshotQueue.kt), so nothing is lost whatever the answer. A photo from Review's Snap a receipt
// gets the same sheet, asking "Upload this receipt to FinTrack?" (the words are in :core, ReceiptPhotos.kt).
// Also here: the "Uploading screenshots" notice that shows while they go up.

package me.parjanya.fintrack.ui.screens.share

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.data.uploadQuestion
import me.parjanya.fintrack.core.data.uploadingBannerText
import me.parjanya.fintrack.core.format.BannerPart
import me.parjanya.fintrack.data.QueuedScreenshot
import me.parjanya.fintrack.data.UploadProgress
import me.parjanya.fintrack.ui.components.Banner
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.ConfirmAction
import me.parjanya.fintrack.ui.components.ConfirmSheet
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Shapes
import java.io.File

/** How big each thumbnail is drawn. */
private val THUMBNAIL_SIZE = 64.dp

/** Thumbnails are decoded no bigger than this, so fifty photos don't fill the phone's memory. */
private const val THUMBNAIL_PIXELS = 192

/**
 * "Upload 5 screenshots to FinTrack?", or "Upload this receipt to FinTrack?" for a photo from Snap a receipt.
 *
 * @param screenshots the shared files the sheet asks about (never empty)
 * @param copyOf where a file's copy on the phone is
 * @param onUpload queues them for Drive and sends them
 * @param onCancel deletes the copies
 */
@Composable
fun ShareScreenshotsSheet(
    screenshots: List<QueuedScreenshot>,
    copyOf: (QueuedScreenshot) -> File,
    onUpload: () -> Unit,
    onCancel: () -> Unit,
) {
    // Upload and Cancel close the sheet, which also reports a dismissal. Only a swipe away, with neither
    // pressed, counts as Cancel; this remembers that a button was already pressed for this batch.
    var answered by remember(screenshots.map { screenshot -> screenshot.localId }) { mutableStateOf(false) }
    val message = if (screenshots.size == 1) {
        "It goes into the FinTrack folder in Drive, and tonight's sync reads it."
    } else {
        "They go into the FinTrack folder in Drive, and tonight's sync reads them."
    }

    ConfirmSheet(
        title = uploadQuestion(files = screenshots.size, receiptPhotos = screenshots.count { screenshot -> screenshot.isReceiptPhoto }),
        message = message,
        actions = listOf(
            ConfirmAction("Upload", ButtonStyle.PRIMARY, onClick = {
                answered = true
                onUpload()
            }, icon = FinTrackIcons.ArrowUp),
            ConfirmAction("Cancel", ButtonStyle.TEXT, onClick = {
                answered = true
                onCancel()
            }),
        ),
        onDismiss = { if (!answered) onCancel() },
        content = {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(screenshots, key = { screenshot -> screenshot.localId }) { screenshot ->
                    Thumbnail(screenshot, copyOf(screenshot))
                }
            }
        },
    )
}

/** One small picture of a shared image, or a "PDF" tile for a receipt. */
@Composable
private fun Thumbnail(screenshot: QueuedScreenshot, copy: File) {
    val colors = FinTrackTheme.colors

    val picture: ImageBitmap? by produceState<ImageBitmap?>(initialValue = null, copy) {
        value = if (screenshot.mimeType.startsWith("image/")) withContext(Dispatchers.IO) { decodeSmall(copy) } else null
    }

    Box(
        modifier = Modifier
            .size(THUMBNAIL_SIZE)
            .clip(Shapes.inner)
            .background(colors.track),
        contentAlignment = Alignment.Center,
    ) {
        val shown = picture
        if (shown != null) {
            Image(bitmap = shown, contentDescription = screenshot.name, contentScale = ContentScale.Crop, modifier = Modifier.size(THUMBNAIL_SIZE))
        } else {
            Text(text = if (screenshot.mimeType == "application/pdf") "PDF" else "…", style = FinTrackTheme.type.secondary, color = colors.muted)
        }
    }
}

/** Reads an image file at a reduced size, or null when it can't be read as a picture. */
private fun decodeSmall(file: File): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    // Halve the picture's size until it is about the thumbnail's size: much cheaper than decoding it whole.
    var sampleSize = 1
    while (bounds.outWidth / (sampleSize * 2) >= THUMBNAIL_PIXELS && bounds.outHeight / (sampleSize * 2) >= THUMBNAIL_PIXELS) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
    return upright(bitmap, file).asImageBitmap()
}

/**
 * Turns a photo the right way up. A camera app often saves the picture as the sensor saw it and only notes
 * in the photo's EXIF how it should be turned, so a receipt photo would show on its side otherwise.
 * Screenshots carry no such note and come back as they are.
 */
private fun upright(bitmap: Bitmap, file: File): Bitmap {
    val degrees = try {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } catch (_: Exception) {
        0f // not a picture with EXIF (a PNG, say), or unreadable: shown as it is
    }
    if (degrees == 0f) return bitmap
    val turn = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
}

/** The notice shown at the top of every page while files go up: "Uploading screenshots, 2 of 5 done." ("Uploading receipt, 0 of 1 done." for a Snap a receipt photo.) */
fun uploadingBanner(progress: UploadProgress): Banner {
    return Banner(
        parts = listOf(
            BannerPart(uploadingBannerText(files = progress.total, receiptPhotos = progress.receiptPhotos), isBold = true),
            BannerPart(", ${progress.done} of ${progress.total} done."),
        ),
    )
}
