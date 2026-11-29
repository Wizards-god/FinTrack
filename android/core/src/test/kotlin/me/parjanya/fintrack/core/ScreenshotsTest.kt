// Checks the rules for shared screenshots: which files are accepted, and how clashing names are made unique.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.data.isImageOrPdf
import me.parjanya.fintrack.core.data.uniqueFileNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotsTest {
    @Test
    fun `images and PDFs are accepted, nothing else is`() {
        assertTrue(isImageOrPdf("image/png"))
        assertTrue(isImageOrPdf("image/jpeg"))
        assertTrue(isImageOrPdf("application/pdf"))
        assertFalse(isImageOrPdf("text/plain"))
        assertFalse(isImageOrPdf("video/mp4"))
        assertFalse(isImageOrPdf("application/octet-stream"))
        assertFalse(isImageOrPdf(""))
    }

    @Test
    fun `names that clash get a number before the extension`() {
        val names = uniqueFileNames(listOf("Screenshot.png", "Screenshot.png", "Screenshot.png", "Receipt.pdf"), takenNames = emptyList())
        assertEquals(listOf("Screenshot.png", "Screenshot (2).png", "Screenshot (3).png", "Receipt.pdf"), names)
    }

    @Test
    fun `names already in the folder are avoided`() {
        val names = uniqueFileNames(listOf("Screenshot.png", "Other.png"), takenNames = listOf("Screenshot.png", "Screenshot (2).png"))
        assertEquals(listOf("Screenshot (3).png", "Other.png"), names)
    }

    @Test
    fun `a name without an extension still gets numbered`() {
        assertEquals(listOf("scan", "scan (2)"), uniqueFileNames(listOf("scan", "scan"), takenNames = emptyList()))
    }
}
