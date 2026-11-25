// The Receipt part of the transaction sheet: what was bought, the receipt picture when it can be
// downloaded from Drive, and a button that opens the file in Drive.
// The same as the website's receiptSection() and showReceiptImage() (public/js/ui/transaction-sheet.js).

package me.parjanya.fintrack.ui.screens.transaction

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Receipt
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.data.drive.DownloadedFile
import me.parjanya.fintrack.data.drive.driveFileLink
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme

/** A receipt picture is shrunk to about this many pixels on its longer side, so a phone photo doesn't fill memory. */
private const val LONGEST_SIDE_PIXELS = 1600

/**
 * @param loadReceipt downloads the receipt file from Drive; answers null when it can't be had
 */
@Composable
fun ReceiptSection(
    database: Database,
    transaction: Transaction,
    loadReceipt: suspend (fileId: String) -> DownloadedFile?,
) {
    val receipt = transaction.receipt ?: return
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    SectionTitle("Receipt")
    if (receipt.summary.isNotEmpty()) {
        Text(text = receipt.summary, style = type.body, color = colors.text, modifier = Modifier.hiddenWhenPrivate())
    }

    // The demo has no real files to open, so it just names the receipt.
    if (database.source == DataSource.DEMO) {
        Row(modifier = Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(FinTrackIcons.Receipt, contentDescription = null, tint = colors.faint, modifier = Modifier.size(16.dp))
            Text(text = receipt.fileName.ifEmpty { "receipt" } + " (demo)", style = type.secondary, color = colors.faint)
        }
        return
    }

    ReceiptImage(receipt, loadReceipt)
    OpenReceiptButton(receipt)
}

/**
 * The receipt picture, shown above the button once it has downloaded. Images only: a PDF receipt, or
 * one that can't be downloaded, just shows the button, which opens it in Drive.
 */
@Composable
private fun ReceiptImage(receipt: Receipt, loadReceipt: suspend (String) -> DownloadedFile?) {
    var picture by remember(receipt.fileId) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(receipt.fileId) {
        val file = loadReceipt(receipt.fileId) ?: return@LaunchedEffect
        if (!file.contentType.startsWith("image/")) return@LaunchedEffect
        picture = withContext(Dispatchers.Default) { decodeShrunk(file.bytes) }
    }

    val shown = picture ?: return
    Image(
        bitmap = shown.asImageBitmap(),
        contentDescription = "Receipt: ${receipt.fileName}",
        contentScale = ContentScale.FillWidth,
        modifier = Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)),
    )
}

/** "Open receipt" (or the file's name): opens the file in the Drive app or the browser. */
@Composable
private fun OpenReceiptButton(receipt: Receipt) {
    val context = LocalContext.current
    FinTrackButton(
        text = receipt.fileName.ifEmpty { "Open receipt" },
        icon = FinTrackIcons.ExternalLink,
        style = ButtonStyle.TONAL,
        onClick = {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(driveFileLink(receipt.fileId))))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "No app can open the receipt", Toast.LENGTH_SHORT).show()
            }
        },
        modifier = Modifier.padding(top = 10.dp),
    )
}

/** Decodes a picture at a size no bigger than needed; null when the bytes aren't a picture after all. */
private fun decodeShrunk(bytes: ByteArray): Bitmap? {
    // First only measure it, to pick how much to shrink by.
    val measuring = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, measuring)
    val longestSide = maxOf(measuring.outWidth, measuring.outHeight)
    if (longestSide <= 0) return null

    var shrinkBy = 1
    while (longestSide / (shrinkBy * 2) >= LONGEST_SIDE_PIXELS) shrinkBy *= 2

    val decoding = BitmapFactory.Options().apply { inSampleSize = shrinkBy }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decoding)
}
