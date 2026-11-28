// Real, clickable links in a finished PDF.
//
// Android's PdfDocument can draw text but has no way to add a link annotation, so the report is written first
// and the links are added afterwards, the way a PDF allows: an "incremental update" appended to the end of the
// file. Nothing already in the file moves. The update holds the page objects that gain links (rewritten with
// an /Annots list), one Link annotation per link, a new cross-reference table that covers only those objects,
// and a trailer whose /Prev points at the original table.
//
// This understands what Android's PDF writer (Skia) produces: a classic "xref" table, no object streams, no
// encryption, pages reached through the /Pages tree, and page dictionaries with no strings in them. If anything
// is not as expected, the original bytes come back untouched, so a surprise costs the links and never the report.

package me.parjanya.fintrack.core.pdf

import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.TreeMap

/**
 * One clickable rectangle on a page.
 *
 * @param pageIndex the page, counting from 0
 * @param left the rectangle's left edge, in PDF points (72 to the inch) from the page's left edge
 * @param bottom the rectangle's bottom edge, in PDF points from the page's BOTTOM edge (PDF counts up, not down)
 * @param url the address the link opens; plain printable ASCII
 */
data class PdfLink(
    val pageIndex: Int,
    val left: Float,
    val bottom: Float,
    val width: Float,
    val height: Float,
    val url: String,
)

/**
 * The PDF with every link in [links] added, or [pdf] itself when there is nothing to add or the file isn't
 * laid out the way this expects (see the top of this file).
 */
fun addLinksToPdf(pdf: ByteArray, links: List<PdfLink>): ByteArray {
    if (links.isEmpty()) return pdf
    return try {
        IncrementalUpdate(pdf).withLinks(links)
    } catch (problem: NotUnderstood) {
        pdf
    } catch (problem: RuntimeException) {
        // A number that wouldn't parse, an index out of range: the file isn't what we expected either.
        pdf
    }
}

/** Thrown when the PDF is not laid out the way this code knows how to extend. */
private class NotUnderstood(why: String) : Exception(why)

private val PAGE_TREE_NODE = Regex("/Type\\s*/Pages(?![A-Za-z])")
private val PAGE = Regex("/Type\\s*/Page(?![A-Za-z])")
private val WHITESPACE = Regex("\\s+")
private val OBJECT_HEADER = Regex("(\\d+)\\s+(\\d+)\\s+obj\\s*")
private val REFERENCE = Regex("(\\d+)\\s+\\d+\\s+R")

/** A page tree is a few levels deep at most; this stops a file whose /Kids loop back from running forever. */
private const val MOST_TREE_LEVELS = 12

private class IncrementalUpdate(private val pdf: ByteArray) {
    // The file as text, one character per byte, so a position in the text is a byte offset in the file.
    private val text = String(pdf, Charsets.ISO_8859_1)

    /** Where each in-use object starts, from the original cross-reference table. */
    private val offsets = HashMap<Int, Int>()

    fun withLinks(links: List<PdfLink>): ByteArray {
        if (!text.startsWith("%PDF-")) throw NotUnderstood("not a PDF")

        val previousXref = lastStartXref()
        val trailer = readXrefTable(previousXref)
        if (trailer.contains("/Prev")) throw NotUnderstood("the file was already updated once")
        // An encrypted file's new objects would have to be encrypted too, and its trailer keeps /Encrypt.
        if (trailer.contains("/Encrypt")) throw NotUnderstood("the file is encrypted")
        val root = Regex("/Root\\s+(\\d+\\s+\\d+\\s+R)").find(trailer)?.groupValues?.get(1) ?: throw NotUnderstood("no /Root")
        val size = Regex("/Size\\s+(\\d+)").find(trailer)?.groupValues?.get(1)?.toInt() ?: throw NotUnderstood("no /Size")
        // The title and the file's ID are kept, so the new trailer describes the same document.
        val info = Regex("/Info\\s+\\d+\\s+\\d+\\s+R").find(trailer)?.value.orEmpty()
        // Only the hex form of the ID is copied: a written-out string could hold a "]" and be cut short.
        val id = Regex("/ID\\s*\\[\\s*<[0-9A-Fa-f]*>\\s*<[0-9A-Fa-f]*>\\s*]").find(trailer)?.value.orEmpty()
        if (id.isEmpty() && trailer.contains("/ID")) throw NotUnderstood("the file's ID isn't written in hex")

        val pageNumbers = pageObjectNumbers(root)
        val linksByPage = links.groupBy { link -> link.pageIndex }.toSortedMap()
        if (linksByPage.keys.any { pageIndex -> pageIndex < 0 || pageIndex >= pageNumbers.size }) throw NotUnderstood("a link is on a page the file doesn't have")

        // The update is built in memory: every new object is written, and where it starts is noted for the new table.
        val update = ByteArrayOutputStream()
        if (pdf.last() != '\n'.code.toByte()) update.write('\n'.code)
        val newOffsets = TreeMap<Int, Pair<Int, Int>>() // object number → (start in the whole file, generation)
        fun writeObject(number: Int, generation: Int, body: String) {
            newOffsets[number] = Pair(pdf.size + update.size(), generation)
            update.write("$number $generation obj\n$body\nendobj\n".toByteArray(Charsets.ISO_8859_1))
        }

        // New objects are numbered after every existing one, even if /Size says fewer, so none is overwritten.
        var nextNumber = maxOf(size, (offsets.keys.maxOrNull() ?: 0) + 1)
        for ((pageIndex, pageLinks) in linksByPage) {
            val pageNumber = pageNumbers[pageIndex]
            val annotationNumbers = pageLinks.map { nextNumber++ }
            for ((link, number) in pageLinks.zip(annotationNumbers)) writeObject(number, 0, linkAnnotation(link))
            writeObject(pageNumber, generationOf(pageNumber), pageWithAnnotations(pageNumber, annotationNumbers))
        }

        // The new cross-reference table lists only the objects of this update, a subsection for each run of numbers.
        val xrefOffset = pdf.size + update.size()
        val table = StringBuilder("xref\n")
        var runStart = -1
        var runEnd = -1
        val runs = mutableListOf<IntRange>()
        for (number in newOffsets.keys) {
            if (number == runEnd + 1 && runStart >= 0) {
                runEnd = number
            } else {
                if (runStart >= 0) runs.add(runStart..runEnd)
                runStart = number
                runEnd = number
            }
        }
        if (runStart >= 0) runs.add(runStart..runEnd)
        for (run in runs) {
            table.append("${run.first} ${run.last - run.first + 1}\n")
            for (number in run) {
                val (offset, generation) = newOffsets.getValue(number)
                // Each entry is exactly 20 bytes: ten digits, a space, five digits, a space, "n", and a two-byte line end.
                table.append(String.format(Locale.ROOT, "%010d %05d n \n", offset, generation))
            }
        }
        table.append("trailer\n<< /Size $nextNumber /Root $root /Prev $previousXref $info $id >>\n")
        table.append("startxref\n$xrefOffset\n%%EOF\n")
        update.write(table.toString().toByteArray(Charsets.ISO_8859_1))

        return pdf + update.toByteArray()
    }

    /* ---------------------------------------------------------------------- */
    /* Reading what is there                                                  */
    /* ---------------------------------------------------------------------- */

    /** The number after the last "startxref": where the newest cross-reference table starts. */
    private fun lastStartXref(): Int {
        val keywordAt = text.lastIndexOf("startxref")
        if (keywordAt < 0) throw NotUnderstood("no startxref")
        val after = text.substring(keywordAt + "startxref".length, minOf(text.length, keywordAt + 40))
        return after.trim().split(WHITESPACE).first().toInt()
    }

    /**
     * Reads the classic table at [at] into [offsets] and returns the trailer's dictionary. A cross-reference
     * STREAM (PDF 1.5) starts with an object number instead of "xref", which is not understood.
     */
    private fun readXrefTable(at: Int): String {
        if (!text.startsWith("xref", at)) throw NotUnderstood("the cross-reference data is not a classic table")
        val trailerAt = text.indexOf("trailer", at)
        if (trailerAt < 0) throw NotUnderstood("no trailer")

        // After "xref": "start count" and then count entries of "offset generation n|f", repeated for each subsection.
        val tokens = text.substring(at + "xref".length, trailerAt).trim().split(WHITESPACE).filter { token -> token.isNotEmpty() }
        var position = 0
        while (position < tokens.size) {
            val first = tokens[position++].toInt()
            val count = tokens[position++].toInt()
            for (index in 0 until count) {
                val offset = tokens[position++].toInt()
                position++ // the generation
                val isInUse = tokens[position++] == "n"
                if (isInUse) offsets[first + index] = offset
            }
        }

        val trailerEnd = text.indexOf("startxref", trailerAt)
        if (trailerEnd < 0) throw NotUnderstood("no startxref after the trailer")
        return text.substring(trailerAt + "trailer".length, trailerEnd).trim()
    }

    /** The dictionary of an object that has no stream, as written in the file. */
    private fun dictionaryOf(number: Int): String {
        val offset = offsets[number] ?: throw NotUnderstood("object $number is not in the table")
        val header = OBJECT_HEADER.find(text, offset)
        if (header == null || header.range.first != offset || header.groupValues[1].toInt() != number) throw NotUnderstood("object $number is not where the table says")
        // "12 0 obj" found one byte into "112 0 obj" is not object 12.
        if (offset > 0 && text[offset - 1].isDigit()) throw NotUnderstood("object $number is not where the table says")
        val bodyStart = header.range.last + 1
        val bodyEnd = text.indexOf("endobj", bodyStart)
        if (bodyEnd < 0) throw NotUnderstood("object $number never ends")
        val body = text.substring(bodyStart, bodyEnd).trim()
        if (!body.startsWith("<<") || !body.endsWith(">>") || body.contains("stream")) throw NotUnderstood("object $number is not a plain dictionary")
        // A string could hold "endobj" or ">>" and so cut the dictionary short, and Skia's page dictionaries have none.
        if (body.contains('(') || body.contains(')')) throw NotUnderstood("object $number holds a string")
        if (Regex("<<").findAll(body).count() != Regex(">>").findAll(body).count()) throw NotUnderstood("object $number is not a whole dictionary")
        return body
    }

    private fun generationOf(number: Int): Int {
        val offset = offsets.getValue(number)
        return OBJECT_HEADER.find(text, offset)!!.groupValues[2].toInt()
    }

    /** The numbers of the page objects, in page order, found by walking the /Pages tree from the catalog. */
    private fun pageObjectNumbers(root: String): List<Int> {
        val catalogNumber = REFERENCE.find(root)!!.groupValues[1].toInt()
        val treeNumber = Regex("/Pages\\s+(\\d+)\\s+\\d+\\s+R").find(dictionaryOf(catalogNumber))?.groupValues?.get(1)?.toInt()
            ?: throw NotUnderstood("the catalog has no /Pages")

        val pages = mutableListOf<Int>()
        // A page or node listed twice would be rewritten twice, and the second copy would drop the first one's links.
        val seen = HashSet<Int>()
        fun walk(number: Int, level: Int) {
            if (level > MOST_TREE_LEVELS) throw NotUnderstood("the page tree is too deep")
            if (!seen.add(number)) throw NotUnderstood("object $number is in the page tree twice")
            val dictionary = dictionaryOf(number)
            when {
                PAGE_TREE_NODE.containsMatchIn(dictionary) -> {
                    val kids = Regex("/Kids\\s*\\[([^\\]]*)]").find(dictionary)?.groupValues?.get(1) ?: throw NotUnderstood("a page tree node has no /Kids")
                    for (kid in REFERENCE.findAll(kids)) walk(kid.groupValues[1].toInt(), level + 1)
                }
                PAGE.containsMatchIn(dictionary) -> pages.add(number)
                else -> throw NotUnderstood("object $number is neither a page nor a page tree node")
            }
        }
        walk(treeNumber, level = 0)
        return pages
    }

    /* ---------------------------------------------------------------------- */
    /* Writing the new objects                                                */
    /* ---------------------------------------------------------------------- */

    /** The page's own dictionary, untouched, plus the list of its annotations before the closing ">>". */
    private fun pageWithAnnotations(pageNumber: Int, annotationNumbers: List<Int>): String {
        val dictionary = dictionaryOf(pageNumber)
        if (dictionary.contains("/Annots")) throw NotUnderstood("page $pageNumber already has annotations")
        val references = annotationNumbers.joinToString(" ") { number -> "$number 0 R" }
        return dictionary.removeSuffix(">>").trimEnd() + "\n/Annots [$references]\n>>"
    }

    /** A link with no visible border that opens its address. */
    private fun linkAnnotation(link: PdfLink): String {
        val rectangle = listOf(link.left, link.bottom, link.left + link.width, link.bottom + link.height).joinToString(" ") { value -> pdfNumber(value) }
        return "<< /Type /Annot /Subtype /Link /Rect [$rectangle] /Border [0 0 0] /A << /S /URI /URI (${pdfString(link.url)}) >> >>"
    }

    private fun pdfNumber(value: Float): String {
        // "NaN" or "Infinity" would make the annotation unreadable.
        if (!value.isFinite()) throw NotUnderstood("a link rectangle that isn't a real number")
        return String.format(Locale.ROOT, "%.2f", value)
    }

    /** The text of a PDF string: backslashes and parentheses are escaped, and only plain printable ASCII is allowed. */
    private fun pdfString(value: String): String {
        val escaped = StringBuilder()
        for (character in value) {
            if (character.code < 0x20 || character.code > 0x7E) throw NotUnderstood("a link address with characters outside ASCII")
            if (character == '\\' || character == '(' || character == ')') escaped.append('\\')
            escaped.append(character)
        }
        return escaped.toString()
    }
}
