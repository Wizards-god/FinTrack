// Checks Snap a receipt's rules: the photo's name in Drive, telling a JPEG from a HEIC, and the sheet's and
// toasts' words, which must stay exactly as they were for screenshots shared to FinTrack.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.PhotoType
import me.parjanya.fintrack.core.data.keptOnPhoneMessage
import me.parjanya.fintrack.core.data.photoTypeOf
import me.parjanya.fintrack.core.data.receiptPhotoFileName
import me.parjanya.fintrack.core.data.uploadQuestion
import me.parjanya.fintrack.core.data.uploadingBannerText
import me.parjanya.fintrack.core.data.uploadedMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ReceiptPhotosTest {
    @Test
    fun `a receipt photo is named like a note from the phone`() {
        assertEquals("Receipt - Nov 29, 9.35 am.jpg", receiptPhotoFileName(LocalDateTime.of(2026, 11, 29, 9, 35, 12)))
        assertEquals("Receipt - Dec 3, 9.05 pm.jpg", receiptPhotoFileName(LocalDateTime.of(2026, 12, 3, 21, 5)))
        assertEquals("Receipt - Jan 1, 12.00 pm.heic", receiptPhotoFileName(LocalDateTime.of(2027, 1, 1, 12, 0), extension = "heic"))
        assertEquals("Receipt - Jan 1, 12.07 am.jpg", receiptPhotoFileName(LocalDateTime.of(2027, 1, 1, 0, 7)))
    }

    @Test
    fun `the kind of picture is read from its first bytes`() {
        fun bytes(vararg values: Int) = ByteArray(values.size) { index -> values[index].toByte() }
        fun ascii(text: String) = text.toByteArray(Charsets.ISO_8859_1)

        assertEquals(PhotoType.JPEG, photoTypeOf(bytes(0xFF, 0xD8, 0xFF, 0xE1, 0, 0)))
        assertEquals(PhotoType.PNG, photoTypeOf(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)))
        assertEquals(PhotoType.WEBP, photoTypeOf(ascii("RIFF") + bytes(0, 0, 0, 0) + ascii("WEBP")))
        assertEquals(PhotoType.HEIC, photoTypeOf(bytes(0, 0, 0, 0x18) + ascii("ftypheic")))
        assertEquals(PhotoType.HEIC, photoTypeOf(bytes(0, 0, 0, 0x18) + ascii("ftypmif1")))

        // Not a picture, an MP4, too short to tell, or nothing at all.
        assertNull(photoTypeOf(ascii("%PDF-1.7")))
        assertNull(photoTypeOf(bytes(0, 0, 0, 0x18) + ascii("ftypisom")))
        assertNull(photoTypeOf(bytes(0xFF, 0xD8)))
        assertNull(photoTypeOf(ByteArray(0)))
    }

    @Test
    fun `shared screenshots keep their words`() {
        assertEquals("Upload 5 screenshots to FinTrack?", uploadQuestion(files = 5, receiptPhotos = 0))
        assertEquals("Upload 1 screenshot to FinTrack?", uploadQuestion(files = 1, receiptPhotos = 0))
        assertEquals("Uploaded 5 screenshots. Tonight's sync reads them.", uploadedMessage(files = 5, receiptPhotos = 0))
        assertEquals("Uploaded 1 screenshot. Tonight's sync reads it.", uploadedMessage(files = 1, receiptPhotos = 0))
        assertEquals("Your screenshots are saved on this phone and will be uploaded at the next sync.", keptOnPhoneMessage(files = 1, receiptPhotos = 0))
        assertEquals("Your screenshots are saved on this phone and will be uploaded at the next sync.", keptOnPhoneMessage(files = 0, receiptPhotos = 0))
    }

    @Test
    fun `a receipt photo is called a receipt`() {
        assertEquals("Upload this receipt to FinTrack?", uploadQuestion(files = 1, receiptPhotos = 1))
        assertEquals("Upload 2 receipts to FinTrack?", uploadQuestion(files = 2, receiptPhotos = 2))
        assertEquals("Uploaded the receipt. Tonight's sync reads it.", uploadedMessage(files = 1, receiptPhotos = 1))
        assertEquals("Uploaded 2 receipts. Tonight's sync reads them.", uploadedMessage(files = 2, receiptPhotos = 2))
        assertEquals("Your receipt is saved on this phone and will be uploaded at the next sync.", keptOnPhoneMessage(files = 1, receiptPhotos = 1))
        assertEquals("Your receipts are saved on this phone and will be uploaded at the next sync.", keptOnPhoneMessage(files = 3, receiptPhotos = 3))
    }

    @Test
    fun `a photo waiting with shared screenshots makes them files`() {
        assertEquals("Upload 3 files to FinTrack?", uploadQuestion(files = 3, receiptPhotos = 1))
        assertEquals("Uploaded 3 files. Tonight's sync reads them.", uploadedMessage(files = 3, receiptPhotos = 1))
        assertEquals("Your files are saved on this phone and will be uploaded at the next sync.", keptOnPhoneMessage(files = 3, receiptPhotos = 2))
    }

    @Test
    fun `the upload banner names what is going up`() {
        assertEquals("Uploading screenshots", uploadingBannerText(files = 5, receiptPhotos = 0))
        assertEquals("Uploading receipt", uploadingBannerText(files = 1, receiptPhotos = 1))
        assertEquals("Uploading receipts", uploadingBannerText(files = 2, receiptPhotos = 2))
        assertEquals("Uploading files", uploadingBannerText(files = 3, receiptPhotos = 1))
    }
}
