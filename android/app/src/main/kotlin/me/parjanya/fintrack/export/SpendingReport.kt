// The PDF spending report: the period's totals, where the money went by category and by merchant,
// and, only if you ask for it, every transaction in the period. Drawn with Android's PdfDocument,
// in the theme the app is in when you press the button: light, or dark (charcoal pages).
// The same report as the website's (public/js/export/spending-report.js): the same page size,
// margins, colors, sections and wording. The website writes the PDF by hand (pdf-document.js);
// here Android's PdfDocument and Canvas do that part.
//
// One difference from the website, forced by Android: a PdfDocument page can't be reopened once it
// is finished, so the "Page 2 of 5" footers can't be added at the end. Instead the whole report is
// laid out twice. The first pass draws nothing and only counts the pages; the second pass draws
// for real, with the page count known.
//
// A second difference is the same kind: PdfDocument can't make links either, so the pen notes where each
// link goes and, once the file is written, core/pdf/PdfLinks.kt adds them to it as a PDF update.

package me.parjanya.fintrack.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.finance.KIND_DESCRIPTIONS
import me.parjanya.fintrack.core.finance.MOVE_KINDS
import me.parjanya.fintrack.core.finance.ONE_TIME_GROUP
import me.parjanya.fintrack.core.finance.Totals
import me.parjanya.fintrack.core.finance.categoryLabel
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.netNote
import me.parjanya.fintrack.core.finance.oneTimeIn
import me.parjanya.fintrack.core.finance.spendingByMerchant
import me.parjanya.fintrack.core.finance.summarizeTransactions
import me.parjanya.fintrack.core.pdf.PdfLink
import me.parjanya.fintrack.core.pdf.addLinksToPdf
import me.parjanya.fintrack.core.finance.MerchantSpending
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.javascriptToFixed
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/* -------------------------------------------------------------------------- */
/* Periods                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * What the report covers: one month, a whole year, everything, or a custom range of days. The
 * website's period objects ({ mode: 'month' | 'year' | 'all' | 'range' }) as Kotlin types.
 */
sealed interface ReportPeriod {
    data class Month(val month: YearMonth) : ReportPeriod

    data class WholeYear(val year: Int) : ReportPeriod

    data object AllTime : ReportPeriod

    /** Both its first and its last day are included. */
    data class Range(val from: LocalDate, val to: LocalDate) : ReportPeriod
}

/** "October 2026", "2026", "All time", or for a custom range "Sep 1 – Oct 15, 2026". */
fun periodLabel(period: ReportPeriod): String = when (period) {
    is ReportPeriod.Month -> formatMonthAndYear(period.month)
    is ReportPeriod.WholeYear -> period.year.toString()
    is ReportPeriod.Range -> formatDateRange(period.from, period.to)
    ReportPeriod.AllTime -> "All time"
}

/** The name the saved file gets: "FinTrack spending report, October 2026.pdf". */
fun reportFileName(period: ReportPeriod): String = "FinTrack spending report, ${periodLabel(period)}.pdf"

/** The transactions in the period. A custom range includes both its first and its last day. */
private fun transactionsInPeriod(database: Database, period: ReportPeriod): List<Transaction> {
    return when (period) {
        is ReportPeriod.Month -> database.transactions.filter { transaction -> transaction.month == period.month }
        is ReportPeriod.WholeYear -> database.transactions.filter { transaction -> transaction.date.year == period.year }
        is ReportPeriod.Range -> database.transactions.filter { transaction -> !transaction.date.isBefore(period.from) && !transaction.date.isAfter(period.to) }
        ReportPeriod.AllTime -> database.transactions
    }
}

/**
 * How many days the period covers, for the "a day" averages. Days that haven't happened yet
 * don't count: October is 16 days long on October 16. "All time" starts at the first transaction, and
 * so does a year the data starts partway through (2026 is 106 days long if the data begins on Jul 3).
 *
 * @param today the day the numbers are worked out for (in the demo, the day its history ends)
 */
private fun dayCountOf(database: Database, period: ReportPeriod, today: LocalDate): Int {
    val (firstDay, lastDay) = when (period) {
        is ReportPeriod.Month -> period.month.atDay(1) to period.month.atEndOfMonth()
        is ReportPeriod.Range -> period.from to period.to
        is ReportPeriod.WholeYear -> {
            val firstOfYear = LocalDate.of(period.year, 1, 1)
            val firstDataDay = firstTransactionDate(database)
            val start = if (firstDataDay != null && firstDataDay.isAfter(firstOfYear)) firstDataDay else firstOfYear
            start to LocalDate.of(period.year, 12, 31)
        }
        ReportPeriod.AllTime -> (firstTransactionDate(database) ?: return 0) to today
    }

    val lastDayThatHappened = if (lastDay.isAfter(today)) today else lastDay
    if (lastDayThatHappened.isBefore(firstDay)) return 0
    return (ChronoUnit.DAYS.between(firstDay, lastDayThatHappened) + 1).toInt()
}

/* -------------------------------------------------------------------------- */
/* Look and layout                                                            */
/* -------------------------------------------------------------------------- */

/**
 * The colors of one theme, copied from the website's report (a PDF can't read the app's theme).
 *   page      the whole page behind everything
 *   paper     the summary boxes and the logo tile
 *   shading   every other table row
 *   track     the empty part of a bar
 *   positive  money in
 */
private class ReportColors(
    val page: Int,
    val paper: Int,
    val text: Int,
    val muted: Int,
    val faint: Int,
    val accent: Int,
    val border: Int,
    val track: Int,
    val shading: Int,
    val positive: Int,
)

/** A theme: its colors, and the nine spending-group colors (palette slot 0 is neutral gray). */
private class ReportTheme(val colors: ReportColors, val palette: IntArray)

/** "#8a6528" as the number Android's Paint wants. */
private fun hex(color: String): Int = Color.parseColor(color)

private val LIGHT_THEME = ReportTheme(
    colors = ReportColors(
        page = hex("#ffffff"),
        paper = hex("#ffffff"),
        text = hex("#1c1c1b"),
        muted = hex("#5c5a55"),
        faint = hex("#6e6c66"),
        accent = hex("#8a6528"),
        border = hex("#dedcd5"),
        track = hex("#efede7"),
        shading = hex("#f7f6f2"), // a touch darker than the app's raised surface, so it survives printing
        positive = hex("#1f7a3a"),
    ),
    palette = intArrayOf(
        hex("#a8a59d"), hex("#2a78d6"), hex("#eb6834"), hex("#1baf7a"), hex("#eda100"),
        hex("#e87ba4"), hex("#008300"), hex("#6250d6"), hex("#e34948"),
    ),
)

private val DARK_THEME = ReportTheme(
    colors = ReportColors(
        page = hex("#1c1c1b"),
        paper = hex("#242423"),
        text = hex("#ebe9e4"),
        muted = hex("#aeaca6"),
        faint = hex("#938f89"),
        accent = hex("#c6a15e"),
        border = hex("#343331"),
        track = hex("#2f2f2d"),
        shading = hex("#242423"), // rows lift slightly off the charcoal page, like cards in the app
        positive = hex("#7cc795"),
    ),
    palette = intArrayOf(
        hex("#6f6c66"), hex("#3987e5"), hex("#d95926"), hex("#199e70"), hex("#c98500"),
        hex("#d55181"), hex("#008300"), hex("#9085e9"), hex("#e66767"),
    ),
)

// The page, in points (72 to the inch). US Letter is 612 × 792.
private const val PAGE_WIDTH = 612f
private const val PAGE_HEIGHT = 792f
private const val MARGIN = 54f // three quarters of an inch on the left and right
private const val CONTENT_LEFT = MARGIN
private const val CONTENT_RIGHT = PAGE_WIDTH - MARGIN
private const val CONTENT_WIDTH = CONTENT_RIGHT - CONTENT_LEFT
private const val CONTENT_TOP = 54f
private const val CONTENT_BOTTOM = PAGE_HEIGHT - 66f // nothing but the footer goes below this
private const val FOOTER_RULE_Y = PAGE_HEIGHT - 48f
private const val FOOTER_BASELINE = PAGE_HEIGHT - 34f
private const val MADE_WITH_BASELINE = PAGE_HEIGHT - 22f // a second, centred footer line: where the report came from
private const val WEBSITE_ADDRESS = "fintrack.parjanya.me"

// Helvetica's capital letters are 0.718 of the font size tall. Used to center a line of text
// vertically in a row: the baseline goes half a capital's height below the row's middle.
private const val CAP_HEIGHT = 0.718f

private const val TOP_MERCHANTS_IN_CHART = 12

private const val BRAND_TILE_SIZE = 20f // the FinTrack logo at the top of the first page

// Section headings: a 14pt title, plus room for a 9pt grey subtitle when there is one.
private const val SECTION_HEADING_HEIGHT = 28f
private const val SECTION_SUBTITLE_HEIGHT = 18f

// Bar charts: one row per category or merchant.
private const val BAR_ROW_HEIGHT = 19f
private const val BAR_TEXT_SIZE = 9f
private const val BAR_THICKNESS = 8f
private const val BAR_DOT_CENTER = CONTENT_LEFT + 4f
private const val BAR_NAME_LEFT = CONTENT_LEFT + 14f
private const val BAR_NAME_WIDTH = 140f
private const val BAR_LEFT = CONTENT_LEFT + 164f
private const val BAR_RIGHT = CONTENT_RIGHT - 104f
private const val BAR_AMOUNT_RIGHT = CONTENT_RIGHT - 40f
private const val BAR_SHARE_RIGHT = CONTENT_RIGHT

// Tables: the merchant list and the transaction history.
private const val TABLE_HEADER_HEIGHT = 22f
private const val TABLE_ROW_HEIGHT = 18f

// The merchant table tightens its rows to this when that's all it takes to finish on the page,
// rather than leaving a row or two stranded on a page of their own.
private const val TABLE_TIGHT_ROW_HEIGHT = 16f
private const val TABLE_TWO_LINE_ROW_HEIGHT = 28f // a transaction with a note gets a second, smaller line
private const val TABLE_TEXT_SIZE = 8.5f
private const val TABLE_NOTE_SIZE = 7.5f
private const val TABLE_HEADER_SIZE = 7.5f
private const val TABLE_CELL_PADDING = 8f // space between the shaded row's edge and the first and last columns
private const val MONTH_HEADING_HEIGHT = 30f

private const val ELLIPSIS = "…"

/**
 * One table column: a left edge and a width (a right-aligned column's text ends at left + width).
 * [secondLineWidth] lets a cell's small second line run on under the next column, when that column
 * only ever holds one line.
 */
private class Column(
    val key: String,
    val title: String,
    val left: Float,
    val width: Float,
    val alignRight: Boolean = false,
    val secondLineWidth: Float? = null,
)

private val MERCHANT_COLUMNS = listOf(
    Column("merchant", "Merchant", CONTENT_LEFT + TABLE_CELL_PADDING, 164f),
    Column("category", "Category", CONTENT_LEFT + 182f, 118f),
    Column("purchases", "Purchases", CONTENT_LEFT + 300f, 48f, alignRight = true),
    Column("average", "Average", CONTENT_LEFT + 348f, 58f, alignRight = true),
    Column("total", "Total", CONTENT_LEFT + 406f, 58f, alignRight = true),
    Column("share", "Share", CONTENT_LEFT + 464f, 32f, alignRight = true),
)

// The one-time purchases: when, where, the category each came from, and the amount.
private val ONE_TIME_COLUMNS = listOf(
    Column("date", "Date", CONTENT_LEFT + TABLE_CELL_PADDING, 52f),
    Column("merchant", "Merchant", CONTENT_LEFT + 66f, 220f),
    Column("was", "Was", CONTENT_LEFT + 296f, 130f),
    Column("amount", "Amount", CONTENT_LEFT + 428f, 68f, alignRight = true),
)

private val HISTORY_COLUMNS = listOf(
    Column("date", "Date", CONTENT_LEFT + TABLE_CELL_PADDING, 40f),
    Column("merchant", "Merchant", CONTENT_LEFT + 52f, 170f, secondLineWidth = 280f), // the note runs on under Category
    Column("category", "Category", CONTENT_LEFT + 232f, 104f),
    Column("account", "Account", CONTENT_LEFT + 344f, 84f),
    Column("amount", "Amount", CONTENT_LEFT + 428f, 68f, alignRight = true),
)

/**
 * What goes in one table cell: its text, and optionally a color, bold type, a small colored dot
 * before the text, and a smaller grey second line under it.
 */
private class Cell(
    val text: String,
    val color: Int? = null,
    val isBold: Boolean = false,
    val dotColor: Int? = null,
    val secondLine: String = "",
)

/**
 * One row of a bar chart: the name, the amount that sets the bar's length, and the bar's color.
 * An [isApart] row (One-time) has no bar and no percentage, because it isn't part of the total.
 */
private class ChartRow(val label: String, val value: Double, val color: Int, val isApart: Boolean = false)

/* -------------------------------------------------------------------------- */
/* The pen: Android's PdfDocument behind a few drawing calls                  */
/* -------------------------------------------------------------------------- */

/**
 * Draws on the pages of one PdfDocument, the way the website's pdf-document.js does: text at a
 * baseline, rectangles, lines, with y counted down from the top of the page.
 *
 * With no [document] it draws nothing but still measures text and counts pages. That is the first
 * pass, which finds out how many pages the report has.
 *
 * @param footerLabel the left half of every footer, "FinTrack · October 2026"
 * @param totalPages the page count from the first pass, for "Page 2 of 5"
 */
private class Pen(
    private val document: PdfDocument?,
    val theme: ReportTheme,
    private val footerLabel: String,
    private val totalPages: Int,
) {
    /** How many pages have been started so far. */
    var pageCount = 0
        private set

    /** The clickable rectangles drawn so far, for the PDF update that makes them links once the file is written. */
    val links = mutableListOf<PdfLink>()

    private var page: PdfDocument.Page? = null
    private var canvas: Canvas? = null

    private val regularPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.SANS_SERIF }
    private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shapeBounds = RectF()

    /**
     * Finishes the page being drawn (with its footer) and starts the next one, painted with the
     * theme's page color. A PDF page has no color of its own (viewers show it white), so the dark
     * theme's charcoal is a rectangle covering the whole page, drawn before anything else.
     */
    fun startPage() {
        finishPage()
        pageCount++
        if (document != null) {
            val newPage = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt(), pageCount).create())
            page = newPage
            canvas = newPage.canvas
        }
        rect(0f, 0f, PAGE_WIDTH, PAGE_HEIGHT, fill = theme.colors.page)
    }

    /** "Made with FinTrack · fintrack.parjanya.me", centred under the footer, with the address clickable, as on the website's report. */
    private fun drawMadeWithFinTrack() {
        val colors = theme.colors
        val lead = "Made with FinTrack · "
        val size = 7f
        val leadWidth = measureText(lead, isBold = false, size = size)
        val addressWidth = measureText(WEBSITE_ADDRESS, isBold = false, size = size)
        val left = (CONTENT_LEFT + CONTENT_RIGHT) / 2f - (leadWidth + addressWidth) / 2f
        text(left, MADE_WITH_BASELINE, lead, size = size, color = colors.faint)
        text(left + leadWidth, MADE_WITH_BASELINE, WEBSITE_ADDRESS, size = size, color = colors.muted)
        // The same rectangle as the website's: from the text's top to a little below its baseline.
        link(left + leadWidth, MADE_WITH_BASELINE - size, addressWidth, size + 2f, "https://$WEBSITE_ADDRESS")
    }

    /**
     * Makes a rectangle of the current page clickable, opening [url]. Like everything else its top-left
     * corner is counted down from the top of the page; the link is written with PDF's own bottom-left origin.
     */
    fun link(left: Float, top: Float, width: Float, height: Float, url: String) {
        links.add(PdfLink(pageIndex = pageCount - 1, left = left, bottom = PAGE_HEIGHT - top - height, width = width, height = height, url = url))
    }

    /** Finishes the last page. Call it once, when the report is drawn. */
    fun finish() {
        finishPage()
    }

    /** "FinTrack · October 2026" and "Page 2 of 5" under the page's rule, then hands the page to the document. */
    private fun finishPage() {
        val finishedPage = page ?: return
        val colors = theme.colors
        line(CONTENT_LEFT, FOOTER_RULE_Y, CONTENT_RIGHT, FOOTER_RULE_Y, colors.border, 0.5f)
        text(CONTENT_LEFT, FOOTER_BASELINE, footerLabel, size = 8f, color = colors.faint)
        text(CONTENT_RIGHT, FOOTER_BASELINE, "Page $pageCount of $totalPages", size = 8f, color = colors.faint, alignRight = true)
        drawMadeWithFinTrack()
        document?.finishPage(finishedPage)
        page = null
        canvas = null
    }

    private fun paintFor(isBold: Boolean, size: Float): Paint {
        val paint = if (isBold) boldPaint else regularPaint
        paint.textSize = size
        return paint
    }

    /** How wide the text is when written at this size. */
    fun measureText(text: String, isBold: Boolean, size: Float): Float = paintFor(isBold, size).measureText(text)

    /** The text if it fits in [maxWidth]; otherwise as much of it as fits, followed by "…". */
    fun fitText(text: String, isBold: Boolean, size: Float, maxWidth: Float): String {
        if (measureText(text, isBold, size) <= maxWidth) return text

        var kept = text
        while (kept.isNotEmpty()) {
            // Drop one whole character (an emoji is two chars), then any space left at the end.
            val dropCount = if (kept.length >= 2 && Character.isLowSurrogate(kept.last())) 2 else 1
            kept = kept.dropLast(dropCount)
            val shortened = kept.trimEnd() + ELLIPSIS
            if (measureText(shortened, isBold, size) <= maxWidth) return shortened
        }
        return ""
    }

    /**
     * Writes one line of text. [baseline] is the line the letters sit on, from the top of the page.
     * With [alignRight] the END of the text is at [x]. Returns the text's width, for placing
     * whatever comes next to it.
     */
    fun text(x: Float, baseline: Float, text: String, size: Float, color: Int, isBold: Boolean = false, alignRight: Boolean = false): Float {
        val paint = paintFor(isBold, size)
        val width = paint.measureText(text)
        val left = if (alignRight) x - width else x
        paint.color = color
        canvas?.drawText(text, left, baseline, paint)
        return width
    }

    /**
     * A rectangle with its top-left corner at ([left], [top]), filled, outlined or both. [radius]
     * rounds the corners; half the height makes a pill.
     */
    fun rect(left: Float, top: Float, width: Float, height: Float, fill: Int? = null, stroke: Int? = null, lineWidth: Float = 1f, radius: Float = 0f) {
        val target = canvas ?: return
        val cornerRadius = minOf(radius, width / 2f, height / 2f)
        shapeBounds.set(left, top, left + width, top + height)

        if (fill != null) {
            shapePaint.style = Paint.Style.FILL
            shapePaint.color = fill
            if (cornerRadius > 0f) target.drawRoundRect(shapeBounds, cornerRadius, cornerRadius, shapePaint) else target.drawRect(shapeBounds, shapePaint)
        }
        if (stroke != null) {
            shapePaint.style = Paint.Style.STROKE
            shapePaint.strokeWidth = lineWidth
            shapePaint.color = stroke
            if (cornerRadius > 0f) target.drawRoundRect(shapeBounds, cornerRadius, cornerRadius, shapePaint) else target.drawRect(shapeBounds, shapePaint)
        }
    }

    /** A filled circle. */
    fun dot(centerX: Float, centerY: Float, radius: Float, color: Int) {
        val target = canvas ?: return
        shapePaint.style = Paint.Style.FILL
        shapePaint.color = color
        target.drawCircle(centerX, centerY, radius, shapePaint)
    }

    /** A straight line; [hasRoundEnds] rounds its two ends (the logo's line does). */
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float, hasRoundEnds: Boolean = false) {
        val target = canvas ?: return
        shapePaint.style = Paint.Style.STROKE
        shapePaint.strokeWidth = width
        shapePaint.strokeCap = if (hasRoundEnds) Paint.Cap.ROUND else Paint.Cap.BUTT
        shapePaint.color = color
        target.drawLine(x1, y1, x2, y2, shapePaint)
        shapePaint.strokeCap = Paint.Cap.BUTT
    }
}

/**
 * Where the next thing goes: the pen, and [y], how far down the current page the next thing starts.
 * Also knows how to move on to a new page.
 */
private class Layout(val pen: Pen) {
    var y = CONTENT_TOP

    val colors: ReportColors get() = pen.theme.colors

    /** Starts a new page and moves to its top. */
    fun startNewPage() {
        pen.startPage()
        y = CONTENT_TOP
    }

    /** Starts a new page unless [height] more points fit above the footer. Returns true when it started one. */
    fun makeRoomFor(height: Float): Boolean {
        if (y + height <= CONTENT_BOTTOM) return false
        startNewPage()
        return true
    }

    /** A spending group's color, e.g. Food → orange. */
    fun groupColor(group: String): Int = pen.theme.palette[groupPaletteSlot(group)]

    /** A transaction's color: its group's, or neutral gray when it doesn't count toward anything (like the app's dots). */
    fun transactionColor(transaction: Transaction): Int {
        return if (transaction.isExcluded) pen.theme.palette[0] else groupColor(transaction.group)
    }
}

/* -------------------------------------------------------------------------- */
/* The report                                                                 */
/* -------------------------------------------------------------------------- */

/**
 * Builds the spending report for one period and writes it to [output] as a PDF.
 * The totals are worked out exactly as the app's pages do (summarizeTransactions), so they match.
 *
 * Does a good deal of work, so call it off the main thread.
 *
 * @param includeTransactions add every transaction in the period after the charts, leaving out the
 *   moves between your own accounts (transfers, card payments and investing)
 * @param isDark charcoal pages, like the app's dark theme, instead of white ones
 * @param today the day the numbers are worked out for (the demo's last day, otherwise today)
 * @param realToday today on this phone's calendar, for "generated Oct 31, 2026"
 */
fun createSpendingReport(
    database: Database,
    period: ReportPeriod,
    includeTransactions: Boolean,
    isDark: Boolean,
    today: LocalDate,
    realToday: LocalDate,
    output: OutputStream,
) {
    val theme = if (isDark) DARK_THEME else LIGHT_THEME
    val transactions = transactionsInPeriod(database, period)
    val totals = summarizeTransactions(database, transactions)
    val merchants = spendingByMerchant(database, transactions)
    val dayCount = dayCountOf(database, period, today)
    val footerLabel = "FinTrack · ${periodLabel(period)}"

    /** Draws the whole report onto a pen: the same drawing for the page-counting pass and the real one. */
    fun drawReport(pen: Pen) {
        val layout = Layout(pen)
        pen.startPage()

        drawTitleBlock(layout, database, period, realToday)
        drawSummaryBoxes(layout, totals, dayCount)
        drawCategorySection(layout, database, totals)
        drawMerchantSection(layout, merchants, totals)
        drawOneTimeSection(layout, transactions)
        if (includeTransactions) drawTransactionHistory(layout, database, transactions)
        pen.finish()
    }

    // First pass: lay everything out without drawing, to count the pages.
    val countingPen = Pen(document = null, theme = theme, footerLabel = footerLabel, totalPages = 0)
    drawReport(countingPen)

    // Second pass: draw for real, now that "Page n of m" can say m.
    val document = PdfDocument()
    try {
        val pen = Pen(document, theme, footerLabel, countingPen.pageCount)
        drawReport(pen)

        // The file is written to memory first, so the links can be added before it goes to the real output.
        val written = ByteArrayOutputStream()
        document.writeTo(written)
        output.write(addLinksToPdf(written.toByteArray(), pen.links))
    } finally {
        document.close()
    }
}

/* -------------------------------------------------------------------------- */
/* Small drawing helpers                                                      */
/* -------------------------------------------------------------------------- */

/** The baseline that centers one line of text of this size in a row. */
private fun centeredBaseline(rowTop: Float, rowHeight: Float, fontSize: Float): Float {
    return rowTop + rowHeight / 2f + (CAP_HEIGHT * fontSize) / 2f
}

/** What share of the total an amount is: "31%", "<1%" for tiny non-zero shares, "" when there's nothing to share. */
private fun formatShare(amount: Double, total: Double): String {
    if (!(total > 0) || !(amount > 0)) return ""
    val percent = amount / total * 100
    if (percent < 0.5) return "<1%"
    return "${Math.round(percent)}%"
}

/** The biggest font size (up to [largestSize]) at which [text] still fits in [maxWidth]. For big numbers in small boxes. */
private fun fontSizeToFit(pen: Pen, text: String, isBold: Boolean, largestSize: Float, maxWidth: Float): Float {
    var size = largestSize
    while (size > 6f && pen.measureText(text, isBold, size) > maxWidth) size -= 0.5f
    return size
}

/** The space a section heading takes (more with a subtitle), so a section can check it fits before starting. */
private fun sectionHeadingHeight(subtitle: String): Float {
    return if (subtitle.isNotEmpty()) SECTION_HEADING_HEIGHT + SECTION_SUBTITLE_HEIGHT else SECTION_HEADING_HEIGHT
}

/** A section's title, and the grey line under it if there is one. */
private fun drawSectionHeading(layout: Layout, title: String, subtitle: String) {
    val pen = layout.pen
    pen.text(CONTENT_LEFT, layout.y + 14f, title, size = 14f, color = layout.colors.text, isBold = true)
    if (subtitle.isNotEmpty()) {
        pen.text(CONTENT_LEFT, layout.y + 30f, pen.fitText(subtitle, false, 9f, CONTENT_WIDTH), size = 9f, color = layout.colors.faint)
    }
    layout.y += sectionHeadingHeight(subtitle)
}

/** A quiet line of text where a chart or table would be, when there's nothing to show. */
private fun drawNothingHere(layout: Layout, message: String) {
    layout.pen.text(CONTENT_LEFT, layout.y + 12f, message, size = 9f, color = layout.colors.faint)
    layout.y += 30f
}

/* -------------------------------------------------------------------------- */
/* Title and summary                                                          */
/* -------------------------------------------------------------------------- */

/** The FinTrack logo (a rising line on a rounded tile, as in the app's icon) with the name beside it. */
private fun drawBrand(pen: Pen, left: Float, top: Float) {
    val colors = pen.theme.colors
    val tileSize = BRAND_TILE_SIZE
    val scale = tileSize / 32f // the logo is designed on a 32 × 32 grid

    pen.rect(left, top, tileSize, tileSize, fill = colors.paper, stroke = colors.border, lineWidth = 0.75f, radius = 8f * scale)

    // The line's corners, on the logo's grid.
    val gridPoints = listOf(7f to 21.5f, 12.5f to 16f, 16.5f to 19.5f, 25f to 10.5f)
    for (index in 1 until gridPoints.size) {
        val (fromX, fromY) = gridPoints[index - 1]
        val (toX, toY) = gridPoints[index]
        pen.line(left + fromX * scale, top + fromY * scale, left + toX * scale, top + toY * scale, colors.accent, 2.4f * scale, hasRoundEnds = true)
    }
    pen.dot(left + 25f * scale, top + 10.5f * scale, 2.2f * scale, colors.accent)

    // "Fin" in the text color and "Track" in gold, like the app's sidebar.
    val nameLeft = left + tileSize + 8f
    val nameBaseline = centeredBaseline(top, tileSize, 13f)
    val finWidth = pen.text(nameLeft, nameBaseline, "Fin", size = 13f, color = colors.text, isBold = true)
    pen.text(nameLeft + finWidth, nameBaseline, "Track", size = 13f, color = colors.accent, isBold = true)
}

/** "Prepared for Sam · generated Oct 31, 2026 · Demo data" */
private fun preparedLine(database: Database, realToday: LocalDate): String {
    val generatedOn = formatDateWithYear(realToday)
    val parts = mutableListOf<String>()
    if (database.ownerName.isNotEmpty()) {
        parts.add("Prepared for ${database.ownerName}")
        parts.add("generated $generatedOn")
    } else {
        parts.add("Generated $generatedOn")
    }
    if (database.source == DataSource.DEMO) parts.add("Demo data")
    return parts.joinToString(" · ")
}

/** The logo, "Spending report", the period, who it's for, and a rule under them. */
private fun drawTitleBlock(layout: Layout, database: Database, period: ReportPeriod, realToday: LocalDate) {
    val pen = layout.pen
    val colors = layout.colors

    drawBrand(pen, CONTENT_LEFT, layout.y)
    layout.y += BRAND_TILE_SIZE + 46f // the logo, then breathing room

    pen.text(CONTENT_LEFT, layout.y, "Spending report", size = 26f, color = colors.text, isBold = true)
    layout.y += 24f
    pen.text(CONTENT_LEFT, layout.y, periodLabel(period), size = 14f, color = colors.muted)
    layout.y += 20f
    pen.text(CONTENT_LEFT, layout.y, pen.fitText(preparedLine(database, realToday), false, 9f, CONTENT_WIDTH), size = 9f, color = colors.faint)
    layout.y += 20f

    pen.line(CONTENT_LEFT, layout.y, CONTENT_RIGHT, layout.y, colors.border, 0.75f)
    layout.y += 24f
}

/** One of the four figure boxes under the title. */
private class SummaryBox(val label: String, val value: String, val note: String, val valueColor: Int? = null, val secondNote: String = "")

/** Four figure boxes in a row: Spent, Money in, Net, Purchases. */
private fun drawSummaryBoxes(layout: Layout, totals: Totals, dayCount: Int) {
    val pen = layout.pen
    val colors = layout.colors

    // The daily averages only make sense once something has been bought.
    val hasPurchases = dayCount > 0 && totals.purchaseCount > 0
    val spentPerDay = if (hasPurchases) "About ${formatMoney(totals.spent / dayCount)} a day" else ""
    val purchasesPerDay = if (hasPurchases) "About ${javascriptToFixed(totals.purchaseCount.toDouble() / dayCount, 1)} a day" else ""
    val familySupport = if (totals.familySupport > 0) "${formatMoney(totals.familySupport)} Family Support" else "No Family Support"

    val boxes = listOf(
        // One-time purchases are not in "Spent"; a second small line says how much there was.
        SummaryBox("Spent", formatMoney(totals.spent), spentPerDay, secondNote = if (totals.oneTime > 0.004) "+ ${formatMoney(totals.oneTime)} one-time" else ""),
        SummaryBox("Money in", formatMoney(totals.moneyIn), familySupport),
        // The box is narrow: under "Net", "One-time included" says what the app's longer note says (as on the website's report).
        SummaryBox("Net", formatSignedMoney(totals.net), if (totals.oneTime > 0.004) "One-time included" else netNote(totals.oneTime), valueColor = if (totals.net > 0) colors.positive else colors.text),
        SummaryBox("Purchases", totals.purchaseCount.toString(), purchasesPerDay),
    )

    val gap = 12f
    val boxWidth = (CONTENT_WIDTH - gap * (boxes.size - 1)) / boxes.size
    val hasSecondNote = boxes.any { box -> box.secondNote.isNotEmpty() }
    val boxHeight = if (hasSecondNote) 82f else 70f
    val padding = 12f
    val innerWidth = boxWidth - padding * 2

    boxes.forEachIndexed { index, box ->
        val left = CONTENT_LEFT + index * (boxWidth + gap)
        val textLeft = left + padding
        pen.rect(left, layout.y, boxWidth, boxHeight, fill = colors.paper, stroke = colors.border, lineWidth = 0.75f, radius = 6f)

        pen.text(textLeft, layout.y + 21f, box.label, size = 8.5f, color = colors.muted)
        val valueSize = fontSizeToFit(pen, box.value, true, 17f, innerWidth)
        pen.text(textLeft, layout.y + 44f, box.value, size = valueSize, color = box.valueColor ?: colors.text, isBold = true)
        pen.text(textLeft, layout.y + 59f, pen.fitText(box.note, false, 7.5f, innerWidth), size = 7.5f, color = colors.faint)
        if (box.secondNote.isNotEmpty()) {
            pen.text(textLeft, layout.y + 71f, pen.fitText(box.secondNote, false, 7.5f, innerWidth), size = 7.5f, color = colors.text)
        }
    }

    layout.y += boxHeight + 34f
}

/* -------------------------------------------------------------------------- */
/* Bar charts                                                                 */
/* -------------------------------------------------------------------------- */

/**
 * A horizontal bar chart, one row per item: "● Dining Out  ██████░░░░  $86.20  31%".
 * [rows] are biggest first. The biggest bar fills the track, and the percentages are of [total].
 * An apart row (One-time) gets no bar and no percentage, and it is left out of what the other bars are
 * scaled to, so a huge one-time purchase never shrinks them.
 */
private fun drawBarChart(layout: Layout, rows: List<ChartRow>, total: Double) {
    val pen = layout.pen
    val colors = layout.colors
    val largestValue = maxOf(rows.filter { row -> !row.isApart }.maxOfOrNull { row -> row.value } ?: 0.0, 0.01)
    val trackWidth = BAR_RIGHT - BAR_LEFT

    for (row in rows) {
        layout.makeRoomFor(BAR_ROW_HEIGHT)
        val middle = layout.y + BAR_ROW_HEIGHT / 2f
        val baseline = centeredBaseline(layout.y, BAR_ROW_HEIGHT, BAR_TEXT_SIZE)

        pen.dot(BAR_DOT_CENTER, middle, 3.5f, row.color)
        pen.text(BAR_NAME_LEFT, baseline, pen.fitText(row.label, false, BAR_TEXT_SIZE, BAR_NAME_WIDTH), size = BAR_TEXT_SIZE, color = colors.text)

        if (!row.isApart) {
            val barTop = middle - BAR_THICKNESS / 2f
            val barLength = maxOf(2f, (row.value / largestValue).toFloat() * trackWidth) // even a tiny amount shows a sliver
            pen.rect(BAR_LEFT, barTop, trackWidth, BAR_THICKNESS, fill = colors.track, radius = 2f)
            pen.rect(BAR_LEFT, barTop, barLength, BAR_THICKNESS, fill = row.color, radius = 2f)
        }

        pen.text(BAR_AMOUNT_RIGHT, baseline, formatMoney(row.value), size = BAR_TEXT_SIZE, color = colors.text, alignRight = true)
        if (!row.isApart) pen.text(BAR_SHARE_RIGHT, baseline, formatShare(row.value, total), size = 8f, color = colors.faint, alignRight = true)

        layout.y += BAR_ROW_HEIGHT
    }
}

/**
 * Before a chart: if the whole chart fits on a page but not on what's left of this one, start a
 * new page, so a chart is never split when it doesn't have to be. A chart too long for any page
 * can start here if its heading and three rows fit.
 */
private fun keepChartTogether(layout: Layout, headingHeight: Float, rowCount: Int) {
    val chartHeight = headingHeight + rowCount * BAR_ROW_HEIGHT
    val fullPage = CONTENT_BOTTOM - CONTENT_TOP
    val minimumToStart = headingHeight + 3 * BAR_ROW_HEIGHT
    layout.makeRoomFor(if (chartHeight <= fullPage) chartHeight else minimumToStart)
}

/** "Spending by category": one bar per category with spending, biggest first. */
private fun drawCategorySection(layout: Layout, database: Database, totals: Totals) {
    val rows = totals.spentByCategory.entries
        .filter { (_, amount) -> amount > 0.004 } // only categories with spending; a refund-only category would be negative
        .sortedByDescending { (_, amount) -> amount }
        .map { (category, amount) -> ChartRow(category, amount, layout.groupColor(database.groupOf(category))) }

    val categoryWord = if (rows.size == 1) "category" else "categories"
    val subtitle = if (rows.isNotEmpty()) "${formatMoney(totals.spent)} across ${rows.size} $categoryWord, biggest first" else ""

    // One-time purchases get a row of their own after the regular categories, apart from their shares.
    val hasOneTime = totals.oneTime > 0.004
    val chartRowCount = rows.size + if (hasOneTime) 1 else 0

    keepChartTogether(layout, sectionHeadingHeight(subtitle), maxOf(chartRowCount, 1))
    drawSectionHeading(layout, "Spending by category", subtitle)
    if (chartRowCount == 0) {
        drawNothingHere(layout, "No spending in this period.")
    } else {
        if (rows.isNotEmpty()) drawBarChart(layout, rows, totals.spent)
        if (hasOneTime) {
            val oneTimeRow = ChartRow(ONE_TIME_GROUP, totals.oneTime, layout.groupColor(ONE_TIME_GROUP), isApart = true)
            drawBarChart(layout, listOf(oneTimeRow), totals.spent)
            layout.makeRoomFor(12f)
            layout.pen.text(BAR_NAME_LEFT, layout.y + 8f, "Not in the totals above", size = 7.5f, color = layout.colors.faint)
            layout.y += 12f
        }
    }

    layout.y += 26f
}

/** "Spending by merchant": the top twelve as bars, then the table of every merchant. */
private fun drawMerchantSection(layout: Layout, merchants: List<MerchantSpending>, totals: Totals) {
    val merchantsWithSpending = merchants.filter { merchant -> merchant.total > 0.004 }
    val chartRows = merchantsWithSpending.take(TOP_MERCHANTS_IN_CHART)
        .map { merchant -> ChartRow(merchant.merchant, merchant.total, layout.groupColor(merchant.group)) }

    val subtitle = when {
        merchantsWithSpending.size > TOP_MERCHANTS_IN_CHART -> "The top $TOP_MERCHANTS_IN_CHART of ${merchantsWithSpending.size} merchants"
        merchantsWithSpending.isNotEmpty() -> "Every merchant, biggest first"
        else -> ""
    }

    keepChartTogether(layout, sectionHeadingHeight(subtitle), maxOf(chartRows.size, 1))
    drawSectionHeading(layout, "Spending by merchant", subtitle)
    if (chartRows.isEmpty()) {
        drawNothingHere(layout, "No spending in this period.")
        return
    }
    drawBarChart(layout, chartRows, totals.spent)
    layout.y += 26f

    drawMerchantTable(layout, merchants, totals)
}

/** The one-time purchases (not their refunds) in the period: date, merchant, the category each came from, amount. */
private fun drawOneTimeSection(layout: Layout, transactions: List<Transaction>) {
    val purchases = transactions
        .filter { transaction -> transaction.parts.any { part -> part.kind == Kind.ONE_OFF && part.amount < 0 } }
        .sortedBy { transaction -> transaction.sortKey }
    if (purchases.isEmpty()) return

    val colors = layout.colors
    val subtitle = "Left out of the regular spending above"
    layout.makeRoomFor(sectionHeadingHeight(subtitle) + TABLE_HEADER_HEIGHT + 2 * TABLE_ROW_HEIGHT)
    drawSectionHeading(layout, "One-time purchases", subtitle)
    drawTableHeader(layout, ONE_TIME_COLUMNS)

    purchases.forEachIndexed { index, transaction ->
        if (layout.makeRoomFor(TABLE_ROW_HEIGHT)) drawTableHeader(layout, ONE_TIME_COLUMNS) // repeat the titles on each new page
        val cells = mapOf(
            "date" to Cell(formatShortDate(transaction.date), color = colors.muted),
            "merchant" to Cell(transaction.merchant),
            "was" to Cell(transaction.wasCategory, color = colors.muted),
            // Just the one-time parts of a split.
            "amount" to Cell(formatMoney(oneTimeIn(transaction)), isBold = true),
        )
        drawTableRow(layout, ONE_TIME_COLUMNS, cells, TABLE_ROW_HEIGHT, isShaded = index % 2 == 1)
    }
    layout.y += 26f
}

/* -------------------------------------------------------------------------- */
/* Tables                                                                     */
/* -------------------------------------------------------------------------- */

/** The column titles, with a rule underneath. */
private fun drawTableHeader(layout: Layout, columns: List<Column>) {
    val pen = layout.pen
    val colors = layout.colors
    val baseline = layout.y + 13f
    for (column in columns) {
        val x = if (column.alignRight) column.left + column.width else column.left
        pen.text(x, baseline, column.title, size = TABLE_HEADER_SIZE, color = colors.muted, isBold = true, alignRight = column.alignRight)
    }
    pen.line(CONTENT_LEFT, layout.y + TABLE_HEADER_HEIGHT - 2f, CONTENT_RIGHT, layout.y + TABLE_HEADER_HEIGHT - 2f, colors.border, 0.75f)
    layout.y += TABLE_HEADER_HEIGHT
}

/**
 * One table row. [cells] maps each column's key to what goes in it. Text too long for its column
 * ends in "…". Shaded rows get a light background.
 */
private fun drawTableRow(layout: Layout, columns: List<Column>, cells: Map<String, Cell>, height: Float, isShaded: Boolean) {
    val pen = layout.pen
    val colors = layout.colors
    if (isShaded) pen.rect(CONTENT_LEFT, layout.y, CONTENT_WIDTH, height, fill = colors.shading, radius = 3f)

    // A one-line row centers its text; a two-line row puts the first line near the top.
    val isTwoLines = height > TABLE_ROW_HEIGHT
    val baseline = if (isTwoLines) layout.y + 12f else centeredBaseline(layout.y, height, TABLE_TEXT_SIZE)

    for (column in columns) {
        val cell = cells[column.key]
        if (cell == null || cell.text.isEmpty()) continue

        val color = cell.color ?: colors.text
        var textLeft = column.left
        var roomForText = column.width

        if (cell.dotColor != null) {
            pen.dot(column.left + 3f, baseline - (CAP_HEIGHT * TABLE_TEXT_SIZE) / 2f, 2.5f, cell.dotColor)
            textLeft += 10f
            roomForText -= 10f
        }

        if (column.alignRight) {
            pen.text(column.left + column.width, baseline, cell.text, size = TABLE_TEXT_SIZE, color = color, isBold = cell.isBold, alignRight = true)
        } else {
            pen.text(textLeft, baseline, pen.fitText(cell.text, cell.isBold, TABLE_TEXT_SIZE, roomForText), size = TABLE_TEXT_SIZE, color = color, isBold = cell.isBold)
        }

        if (cell.secondLine.isNotEmpty()) {
            val roomForSecondLine = column.secondLineWidth ?: roomForText
            pen.text(textLeft, baseline + 10f, pen.fitText(cell.secondLine, false, TABLE_NOTE_SIZE, roomForSecondLine), size = TABLE_NOTE_SIZE, color = colors.faint)
        }
    }

    layout.y += height
}

/** "All merchants": every merchant in the period with its purchases, the average purchase, the total and its share of spending. */
private fun drawMerchantTable(layout: Layout, merchants: List<MerchantSpending>, totals: Totals) {
    val colors = layout.colors
    val subtitle = "${merchants.size} ${if (merchants.size == 1) "merchant" else "merchants"}, biggest first"
    layout.makeRoomFor(sectionHeadingHeight(subtitle) + TABLE_HEADER_HEIGHT + 3 * TABLE_ROW_HEIGHT)
    drawSectionHeading(layout, "All merchants", subtitle)
    drawTableHeader(layout, MERCHANT_COLUMNS)

    // Slightly tighter rows when that lets the whole table finish on this page.
    val roomLeft = CONTENT_BOTTOM - layout.y
    val fitsAtNormalHeight = merchants.size * TABLE_ROW_HEIGHT <= roomLeft
    val fitsWhenTight = merchants.size * TABLE_TIGHT_ROW_HEIGHT <= roomLeft
    val rowHeight = if (!fitsAtNormalHeight && fitsWhenTight) TABLE_TIGHT_ROW_HEIGHT else TABLE_ROW_HEIGHT

    merchants.forEachIndexed { index, merchant ->
        if (layout.makeRoomFor(rowHeight)) drawTableHeader(layout, MERCHANT_COLUMNS) // repeat the titles on each new page

        val cells = mapOf(
            "merchant" to Cell(merchant.merchant),
            "category" to Cell(merchant.category, color = colors.muted, dotColor = layout.groupColor(merchant.group)),
            "purchases" to Cell(merchant.count.toString()),
            "average" to Cell(formatMoney(merchant.total / merchant.count), color = colors.muted),
            "total" to Cell(formatMoney(merchant.total), isBold = true),
            "share" to Cell(formatShare(merchant.total, totals.spent), color = colors.faint),
        )
        drawTableRow(layout, MERCHANT_COLUMNS, cells, rowHeight, isShaded = index % 2 == 1)
    }
}

/* -------------------------------------------------------------------------- */
/* Transaction history                                                        */
/* -------------------------------------------------------------------------- */

/**
 * True for a transfer, card payment or investing move (to a brokerage, say): money moving between
 * your own accounts. The same test as the website's isMoveBetweenOwnAccounts.
 */
private fun isMoveBetweenOwnAccounts(transaction: Transaction): Boolean {
    return transaction.parts.all { part -> part.kind in MOVE_KINDS }
}

/** "October 2026" across the table, with the month's count and spending on the right. */
private fun drawMonthHeading(layout: Layout, month: YearMonth, monthSummary: String, isContinued: Boolean = false) {
    val pen = layout.pen
    val colors = layout.colors
    val baseline = layout.y + 19f
    val title = formatMonthAndYear(month) + if (isContinued) " (continued)" else ""
    pen.text(CONTENT_LEFT + TABLE_CELL_PADDING, baseline, title, size = 10f, color = colors.text, isBold = true)
    pen.text(CONTENT_RIGHT - TABLE_CELL_PADDING, baseline, monthSummary, size = 8f, color = colors.faint, alignRight = true)
    layout.y += MONTH_HEADING_HEIGHT
}

/** "23 transactions · $412.30 spent" */
private fun monthSummaryLine(database: Database, transactionsThatMonth: List<Transaction>): String {
    val totals = summarizeTransactions(database, transactionsThatMonth)
    val count = transactionsThatMonth.size
    val oneTime = if (totals.oneTime > 0.004) " · ${formatMoney(totals.oneTime)} one-time" else ""
    return "$count ${if (count == 1) "transaction" else "transactions"} · ${formatMoney(totals.spent)} spent$oneTime"
}

/** The cells for one transaction, in the style of the app's transaction rows. */
private fun historyCells(layout: Layout, database: Database, transaction: Transaction): Map<String, Cell> {
    val colors = layout.colors

    // Green for money in, grey for things that don't count (tuition pass-through, cancelled), like the app.
    val amountColor = when {
        transaction.isExcluded -> colors.faint
        transaction.amount > 0 -> colors.positive
        else -> colors.text
    }

    // A one-time purchase says where it came from: "One-time · was Travel".
    val categoryText = if (transaction.isExcluded) KIND_DESCRIPTIONS[transaction.kind]?.label ?: transaction.category else categoryLabel(transaction)
    val note = transaction.note.ifEmpty { transaction.receipt?.summary.orEmpty() }

    return mapOf(
        "date" to Cell(formatShortDate(transaction.date), color = colors.muted),
        "merchant" to Cell(transaction.merchant, secondLine = note),
        "category" to Cell(categoryText, color = colors.muted, dotColor = layout.transactionColor(transaction)),
        "account" to Cell(database.accountName(transaction.accountId), color = colors.muted),
        "amount" to Cell(formatSignedMoney(transaction.amount), color = amountColor),
    )
}

/**
 * Every transaction in the period, oldest first, a heading for each month, on its own page(s).
 * Transfers, card payments and investing moves between your own accounts are left out: they're
 * the same money changing places, not spending or money in.
 */
private fun drawTransactionHistory(layout: Layout, database: Database, transactions: List<Transaction>) {
    // Oldest first, the way you'd read a statement. A transaction without a time sorts to the end of its day.
    val listed = transactions.filter { transaction -> !isMoveBetweenOwnAccounts(transaction) }.sortedBy { transaction -> transaction.sortKey }

    layout.startNewPage()
    drawSectionHeading(layout, "Transaction history", "Oldest first. Transfers, card payments and investing moves between your own accounts are left out.")

    if (listed.isEmpty()) {
        drawNothingHere(layout, "No transactions in this period.")
        return
    }

    drawTableHeader(layout, HISTORY_COLUMNS)

    // The line on the right of each month's heading, worked out once per month.
    val summaryByMonth = listed.groupBy { transaction -> transaction.month }
        .mapValues { (_, transactionsThatMonth) -> monthSummaryLine(database, transactionsThatMonth) }

    var currentMonth: YearMonth? = null
    var rowInMonth = 0 // for the alternating shading, which restarts under each month heading

    for (transaction in listed) {
        val cells = historyCells(layout, database, transaction)
        val hasNote = cells.getValue("merchant").secondLine.isNotEmpty()
        val rowHeight = if (hasNote) TABLE_TWO_LINE_ROW_HEIGHT else TABLE_ROW_HEIGHT
        val monthSummary = summaryByMonth.getValue(transaction.month)

        if (transaction.month != currentMonth) {
            // A month heading never sits alone at the bottom of a page: it needs its first row with it.
            if (layout.makeRoomFor(MONTH_HEADING_HEIGHT + rowHeight)) drawTableHeader(layout, HISTORY_COLUMNS)
            drawMonthHeading(layout, transaction.month, monthSummary)
            currentMonth = transaction.month
            rowInMonth = 0
        } else if (layout.makeRoomFor(rowHeight)) {
            // The month carries on over the page: repeat the column titles and the month.
            drawTableHeader(layout, HISTORY_COLUMNS)
            drawMonthHeading(layout, transaction.month, monthSummary, isContinued = true)
        }

        drawTableRow(layout, HISTORY_COLUMNS, cells, rowHeight, isShaded = rowInMonth % 2 == 1)
        rowInMonth++
    }
}
