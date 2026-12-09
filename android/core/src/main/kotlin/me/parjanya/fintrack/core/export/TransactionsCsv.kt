// Every transaction in a period as a CSV file, for a spreadsheet: the other half of the export
// sheet, next to the PDF spending report. The same as public/js/export/transactions-csv.js on the
// website, byte for byte (ExportCsvAnswersTest checks the two give the very same text). The app's
// sheet only writes this text's UTF-8 bytes to a file.
//
// Unlike the PDF's transaction history, nothing is left out here: transfers, card payments,
// investing, tuition pass-through and cancelled items are all rows. A spreadsheet can filter them,
// and the Type column says what each one is.
//
// One difference the app can't avoid: a kind or status this version doesn't know (the nightly sync's
// validator lets none through) is shown by the website as it is stored, but the app's records keep
// no name for it (Kind.UNKNOWN, TransactionStatus.SETTLED), so here its cell is empty.

package me.parjanya.fintrack.core.export

import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Kind
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.core.data.TransactionStatus
import me.parjanya.fintrack.core.finance.KIND_DESCRIPTIONS
import me.parjanya.fintrack.core.format.javascriptToFixed
import kotlin.math.abs

/** The header row, in the order every row lists its fields. */
val CSV_COLUMNS: List<String> = listOf(
    "Date", "Time", "Merchant", "Amount", "Category", "Was category", "Type", "One-time", "Account", "Status", "Note", "Bank description",
)

// A byte-order mark at the very start. Without it Excel guesses the file is in the computer's old
// local code page and shows "₹" or "é" as junk; with it, it reads the file as UTF-8.
private const val BYTE_ORDER_MARK = "\uFEFF"

// Rows end with CR LF, as RFC 4180 (the CSV standard) asks, including the last one.
private const val ROW_END = "\r\n"

// A cell that begins with one of these is read by Excel, Google Sheets and LibreOffice as a formula
// (or as the start of one), even in a CSV file. A merchant name or a note could then run something
// like =HYPERLINK(...) or worse when the file is opened: the "CSV injection" problem. Starting such
// a text cell with an apostrophe makes the spreadsheet show it as plain text. Amounts, dates and
// times are left alone: the app writes those itself, and a negative amount must stay a number.
private val FORMULA_STARTS = listOf("=", "+", "-", "@", "\t", "\r")

/** The MIME type the app saves and shares the file as. */
const val CSV_MIME_TYPE = "text/csv"

/**
 * The CSV text for every transaction in the period, oldest first (as in the PDF's history: by date
 * and time, a transaction without a time at the end of its day, ties in the database's order).
 * A split transaction gives one row per part, so a spreadsheet's sums by category come out right.
 * An empty period still gives the header row.
 */
fun transactionsCsv(database: Database, period: ReportPeriod): String {
    val rows = mutableListOf(CSV_COLUMNS)
    for (transaction in oldestFirst(transactionsInPeriod(database, period))) rows += transactionRows(database, transaction)

    val text = StringBuilder(BYTE_ORDER_MARK)
    for (row in rows) {
        row.joinTo(text, separator = ",") { field -> csvField(field) }
        text.append(ROW_END)
    }
    return text.toString()
}

/** The name the saved file gets: "FinTrack transactions, October 2026.csv". */
fun csvFileName(period: ReportPeriod): String = "FinTrack transactions, ${periodLabel(period)}.csv"

/* -------------------------------------------------------------------------- */
/* Rows                                                                       */
/* -------------------------------------------------------------------------- */

/**
 * One row for an ordinary transaction, or one row per part for a split, each with that part's kind,
 * category and amount (a part already carries the transaction's sign). Each field is plain text,
 * ready for [csvField]. Every field but Date, Time and Amount gets the formula guard.
 */
private fun transactionRows(database: Database, transaction: Transaction): List<List<String>> {
    val isSplit = transaction.split != null
    val partCount = transaction.parts.size
    // The same second line as the PDF's history: your note, or what the receipt says was bought.
    val note = transaction.note.ifEmpty { transaction.receipt?.summary.orEmpty() }
    // "13:39". Padded by hand: String.format would write the digits of the phone's language.
    val time = transaction.time?.let { time -> "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}" }.orEmpty()

    return transaction.parts.mapIndexed { index, part ->
        val splitNote = if (isSplit) " (split ${index + 1} of $partCount)" else ""
        listOf(
            transaction.date.toString(),
            time,
            guardAgainstFormula(transaction.merchant),
            formatCsvAmount(part.amount),
            guardAgainstFormula(part.category),
            guardAgainstFormula(transaction.wasCategory),
            // The saved kind, not the in-memory housing one (a Housing purchase is exported as Spending).
            guardAgainstFormula(kindLabel(part.storedKind) + splitNote),
            guardAgainstFormula(if (part.storedKind == Kind.ONE_OFF) "Yes" else ""),
            guardAgainstFormula(database.accountName(transaction.accountId)),
            guardAgainstFormula(statusLabel(transaction.status)),
            guardAgainstFormula(note),
            guardAgainstFormula(transaction.bankText),
        )
    }
}

/** "Spending", "Card payment"…; a kind the app doesn't know has no name here (see the top of the file). */
private fun kindLabel(kind: Kind): String = KIND_DESCRIPTIONS[kind]?.label ?: kind.wireName

/** transaction.status as words: empty for an ordinary settled transaction. */
private fun statusLabel(status: TransactionStatus): String = when (status) {
    TransactionStatus.SETTLED -> ""
    TransactionStatus.PENDING -> "Pending"
    TransactionStatus.REVERSED -> "Reversed"
}

/**
 * An amount as a spreadsheet reads it: always two decimals, '.' for the point, a plain '-' in front
 * when it's negative, and no currency sign or thousands separators. "-1598.00", "45.10".
 * Amounts are from their own account's point of view, as stored. Rounded as JavaScript's toFixed
 * rounds, so it matches the website to the last digit.
 */
private fun formatCsvAmount(amount: Double): String {
    val digits = javascriptToFixed(abs(amount), 2)
    return if (amount < 0 && digits != "0.00") "-$digits" else digits
}

/* -------------------------------------------------------------------------- */
/* CSV encoding                                                               */
/* -------------------------------------------------------------------------- */

/** A text cell that a spreadsheet would read as a formula, with an apostrophe in front so it stays text (see FORMULA_STARTS). */
private fun guardAgainstFormula(text: String): String {
    return if (FORMULA_STARTS.any { start -> text.startsWith(start) }) "'$text" else text
}

/**
 * One field as RFC 4180 writes it: as it is, or in double quotes (with any quote inside doubled)
 * when it holds a comma, a quote or a line break.
 */
private fun csvField(text: String): String {
    val needsQuotes = text.any { character -> character == '"' || character == ',' || character == '\r' || character == '\n' }
    return if (needsQuotes) "\"${text.replace("\"", "\"\"")}\"" else text
}
