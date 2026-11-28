// Checks addLinksToPdf (pdf/PdfLinks.kt) on a small PDF written by hand in the layout Android's PDF writer
// uses: a classic cross-reference table, a page tree with a node inside a node, and pages with a content stream.
// The result is read back the way a PDF viewer would (through startxref, the tables and /Prev), so a table
// that pointed at the wrong byte would fail here, and a file that isn't understood must come back unchanged.

package me.parjanya.fintrack.core

import me.parjanya.fintrack.core.pdf.PdfLink
import me.parjanya.fintrack.core.pdf.addLinksToPdf
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PdfLinksTest {
    /* ---------------------------------------------------------------------- */
    /* A small PDF, written by hand                                           */
    /* ---------------------------------------------------------------------- */

    /** Object 1 is the catalog; 2 the page tree, holding the node 3 (pages 4 and 5) and then page 6; 7 is a content stream. */
    private fun pageObject(parent: Int) = "<< /Type /Page /Parent $parent 0 R /MediaBox [0 0 612 792] /Contents 7 0 R /Resources << /ProcSet [/PDF] >> >>"

    private fun smallPdf(
        pageSix: String = pageObject(2),
        trailerExtra: String = "",
        topKids: String = "3 0 R 6 0 R",
        id: String = "/ID [<aa><bb>]",
    ): ByteArray {
        val bodies = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [$topKids] /Count 3 >>",
            "<< /Type /Pages /Parent 2 0 R /Kids [4 0 R 5 0 R] /Count 2 >>",
            pageObject(3),
            pageObject(3),
            pageSix,
            "<< /Length 24 >>\nstream\n0 0 m 10 10 l S % endobj\nendstream",
        )
        val file = ByteArrayOutputStream()
        file.write("%PDF-1.4\n%Óëéá\n".toByteArray(Charsets.ISO_8859_1))
        val offsets = mutableListOf<Int>()
        for ((index, body) in bodies.withIndex()) {
            offsets.add(file.size())
            file.write("${index + 1} 0 obj\n$body\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        }
        val xrefAt = file.size()
        val table = StringBuilder("xref\n0 ${bodies.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) table.append(String.format("%010d 00000 n \n", offset))
        table.append("trailer\n<< /Size ${bodies.size + 1} /Root 1 0 R /Info 2 0 R $id $trailerExtra >>\nstartxref\n$xrefAt\n%%EOF\n")
        file.write(table.toString().toByteArray(Charsets.ISO_8859_1))
        return file.toByteArray()
    }

    private val address = "https://fintrack.parjanya.me"

    private fun link(pageIndex: Int, url: String = address) = PdfLink(pageIndex, left = 250.5f, bottom = 14f, width = 90f, height = 9f, url = url)

    /* ---------------------------------------------------------------------- */
    /* Reading a PDF the way a viewer does                                    */
    /* ---------------------------------------------------------------------- */

    /** What a viewer finds: each object's text, from the newest table backwards, and the newest trailer. */
    private class ReadPdf(val objects: Map<Int, String>, val newestTrailer: String)

    private fun readLikeAViewer(bytes: ByteArray): ReadPdf {
        val text = String(bytes, Charsets.ISO_8859_1)
        val startxref = text.substring(text.lastIndexOf("startxref") + 9).trim().split(Regex("\\s+")).first().toInt()

        val offsets = HashMap<Int, Int>() // object → offset, the newest table's entry winning
        var tableAt: Int? = startxref
        var newestTrailer: String? = null
        while (tableAt != null) {
            assertTrue("a table must start with xref at $tableAt", text.startsWith("xref", tableAt))
            val trailerAt = text.indexOf("trailer", tableAt)
            val tokens = text.substring(tableAt + 4, trailerAt).trim().split(Regex("\\s+"))
            var position = 0
            while (position < tokens.size) {
                val first = tokens[position++].toInt()
                val count = tokens[position++].toInt()
                for (index in 0 until count) {
                    val offset = tokens[position++].toInt()
                    position++
                    if (tokens[position++] == "n") offsets.putIfAbsent(first + index, offset)
                }
            }
            val trailer = text.substring(trailerAt + 7, text.indexOf("startxref", trailerAt)).trim()
            if (newestTrailer == null) newestTrailer = trailer
            tableAt = Regex("/Prev\\s+(\\d+)").find(trailer)?.groupValues?.get(1)?.toInt()
        }

        val objects = HashMap<Int, String>()
        for ((number, offset) in offsets) {
            val header = Regex("(\\d+) (\\d+) obj\n").find(text, offset)
            assertTrue("object $number should start at $offset", header != null && header.range.first == offset && header.groupValues[1].toInt() == number)
            val end = text.indexOf("endobj", offset)
            objects[number] = text.substring(header!!.range.last + 1, end).trim()
        }
        return ReadPdf(objects, newestTrailer!!)
    }

    private fun annotationsOf(read: ReadPdf, pageNumber: Int): List<Int> {
        val list = Regex("/Annots \\[([^\\]]*)]").find(read.objects.getValue(pageNumber))?.groupValues?.get(1) ?: return emptyList()
        return Regex("(\\d+) 0 R").findAll(list).map { match -> match.groupValues[1].toInt() }.toList()
    }

    /* ---------------------------------------------------------------------- */
    /* The tests                                                              */
    /* ---------------------------------------------------------------------- */

    @Test
    fun `the small PDF reads back as written`() {
        val read = readLikeAViewer(smallPdf())
        assertEquals(7, read.objects.size)
    }

    @Test
    fun `links land on their pages, with a table that points at every new object`() {
        val original = smallPdf()
        val result = addLinksToPdf(original, listOf(link(0), link(2, "https://example.test/two"), link(0, "https://example.test/second")))

        // Appended, not rewritten: the original file is the start of the new one, and /Prev points at its table.
        assertArrayEquals(original, result.copyOfRange(0, original.size))
        val originalXref = String(original, Charsets.ISO_8859_1).substringAfterLast("startxref").trim().substringBefore("\n").toInt()
        val read = readLikeAViewer(result)
        assertTrue(read.newestTrailer.contains("/Prev $originalXref"))
        assertTrue(read.newestTrailer.contains("/Root 1 0 R"))
        assertTrue("the title and ID are kept", read.newestTrailer.contains("/Info 2 0 R") && read.newestTrailer.contains("/ID [<aa><bb>]"))

        // 7 objects and the free entry make /Size 8; three annotations take it to 11.
        assertTrue(read.newestTrailer.contains("/Size 11"))
        assertEquals(10, read.objects.size)

        // Page 0 is object 4, page 1 is 5 (no links), page 2 is 6.
        val pageZero = annotationsOf(read, 4)
        val pageTwo = annotationsOf(read, 6)
        assertEquals(listOf(8, 9), pageZero)
        assertEquals(listOf(10), pageTwo)
        assertEquals(emptyList<Int>(), annotationsOf(read, 5))

        // The page keeps everything else it had.
        assertTrue(read.objects.getValue(4).startsWith("<< /Type /Page /Parent 3 0 R /MediaBox [0 0 612 792] /Contents 7 0 R"))
        assertTrue(read.objects.getValue(4).endsWith(">>"))

        val first = read.objects.getValue(8)
        assertTrue(first.contains("/Subtype /Link"))
        assertTrue(first.contains("/Rect [250.50 14.00 340.50 23.00]"))
        assertTrue(first.contains("/Border [0 0 0]"))
        assertTrue(first.contains("/URI ($address)"))
        assertTrue(read.objects.getValue(9).contains("/URI (https://example.test/second)"))
        assertTrue(read.objects.getValue(10).contains("/URI (https://example.test/two)"))
    }

    @Test
    fun `a page that gets links on its own is the only one rewritten`() {
        val original = smallPdf()
        val read = readLikeAViewer(addLinksToPdf(original, listOf(link(1))))
        assertEquals(listOf(8), annotationsOf(read, 5))
        assertEquals(emptyList<Int>(), annotationsOf(read, 4))
        assertEquals(emptyList<Int>(), annotationsOf(read, 6))
    }

    @Test
    fun `an address with brackets is written as an escaped PDF string`() {
        val read = readLikeAViewer(addLinksToPdf(smallPdf(), listOf(link(0, "https://example.test/a(b)\\c"))))
        assertTrue(read.objects.getValue(8).contains("/URI (https://example.test/a\\(b\\)\\\\c)"))
    }

    @Test
    fun `a PDF with no final line break still gets a valid update`() {
        val original = smallPdf().let { bytes -> bytes.copyOfRange(0, bytes.size - 1) } // "%%EOF" with no newline
        val read = readLikeAViewer(addLinksToPdf(original, listOf(link(0))))
        assertEquals(listOf(8), annotationsOf(read, 4))
    }

    @Test
    fun `no links leaves the very same bytes`() {
        val original = smallPdf()
        assertSame(original, addLinksToPdf(original, emptyList()))
    }

    @Test
    fun `a file that is not understood comes back unchanged`() {
        val original = smallPdf()
        val text = String(original, Charsets.ISO_8859_1)
        val notUnderstood = mapOf(
            "not a PDF at all" to "just some text".toByteArray(),
            "a page that already has annotations" to smallPdf(pageSix = pageObject(2).removeSuffix(">>") + " /Annots [] >>"),
            "a file that was already updated once" to smallPdf(trailerExtra = "/Prev 15"),
            // The table's "xref" is gone, as it is when the file uses a cross-reference stream instead.
            "a cross-reference stream" to text.replace("xref\n0 8", "8 0 obj").toByteArray(Charsets.ISO_8859_1),
            "no startxref" to text.replace("startxref", "startxrf").toByteArray(Charsets.ISO_8859_1),
            "an encrypted file" to smallPdf(trailerExtra = "/Encrypt 9 0 R"),
            // A written-out ID could hold a "]", so only the hex form is copied into the new trailer.
            "an ID written as strings" to smallPdf(id = "/ID [(a]b) (cd)]"),
            // The "endobj" inside the string would cut the page short, just after a ">>".
            "a page with a string in it" to smallPdf(pageSix = pageObject(2).removeSuffix(">>") + "/Note (a >>endobj) >>"),
            // Rewriting page six twice would leave only the second copy's links.
            "a page listed twice" to smallPdf(topKids = "3 0 R 6 0 R 6 0 R"),
            "a page whose dictionary doesn't close" to smallPdf(pageSix = pageObject(2) + " >>"),
            // The same length, so the table still points at the header, which now names another object.
            "a table entry pointing at another object" to text.replace("\n6 0 obj\n", "\n9 0 obj\n").toByteArray(Charsets.ISO_8859_1),
            // The table points one byte into "16 0 obj", where "6 0 obj" looks like the right header.
            "a table entry pointing inside a longer number" to text.replace("\n6 0 obj\n", "16 0 obj\n").toByteArray(Charsets.ISO_8859_1),
        )
        // Links on the first and the last page, so the page that already has annotations (page six) is one of them.
        for ((why, bytes) in notUnderstood) {
            assertSame(why, bytes, addLinksToPdf(bytes, listOf(link(0), link(2))))
        }
    }

    @Test
    fun `a link that isn't a real rectangle leaves the file unchanged`() {
        val original = smallPdf()
        assertSame(original, addLinksToPdf(original, listOf(link(0).copy(left = Float.NaN))))
        assertSame(original, addLinksToPdf(original, listOf(link(0).copy(width = Float.POSITIVE_INFINITY))))
    }

    @Test
    fun `new objects are numbered after every existing one, even when the trailer's size is too small`() {
        val sizeTooSmall = String(smallPdf(), Charsets.ISO_8859_1).replace("/Size 8", "/Size 5").toByteArray(Charsets.ISO_8859_1)
        val read = readLikeAViewer(addLinksToPdf(sizeTooSmall, listOf(link(0))))
        assertEquals(listOf(8), annotationsOf(read, 4))
        assertTrue(read.objects.getValue(7).contains("/Length 24"))
    }

    @Test
    fun `a link on a page the file does not have leaves the file unchanged`() {
        val original = smallPdf()
        assertSame(original, addLinksToPdf(original, listOf(link(0), link(3))))
        assertSame(original, addLinksToPdf(original, listOf(link(-1))))
    }

    @Test
    fun `an address with letters outside ASCII is refused rather than written wrongly`() {
        val original = smallPdf()
        assertSame(original, addLinksToPdf(original, listOf(link(0, "https://example.test/é"))))
    }
}
