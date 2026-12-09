// Every transaction in a period as a CSV file, for a spreadsheet: the other half of the export
// sheet, next to the PDF spending report. Pure: it takes the database and a period and returns the
// file's text, so it can be checked in Node, and the Android app's copy (android/core,
// TransactionsCsv.kt) is tested against it byte for byte.
//
// Unlike the PDF's transaction history, nothing is left out here: transfers, card payments,
// investing, tuition pass-through and cancelled items are all rows. A spreadsheet can filter them,
// and the Type column says what each one is.
//
// The file is made on the device and handed straight to the browser as a download. Nothing is
// uploaded anywhere.

import { accountName } from '../data/records.js';
import { KIND_DESCRIPTIONS, ONE_TIME_KIND } from '../finance/kinds.js';
import { oldestFirst, periodLabel, transactionsInPeriod } from './periods.js';

/** The header row, in the order every row lists its fields. */
export const CSV_COLUMNS = ['Date', 'Time', 'Merchant', 'Amount', 'Category', 'Was category', 'Type', 'One-time', 'Account', 'Status', 'Note', 'Bank description'];

// The fields that hold numbers, dates and times the app writes itself. Every other field is text that
// came from a bank, a card app, a receipt or you, and gets the formula guard below.
const NOT_TEXT_COLUMNS = new Set(['Date', 'Time', 'Amount']);

// A byte-order mark at the very start. Without it Excel guesses the file is in the computer's old
// local code page and shows "₹" or "é" as junk; with it, it reads the file as UTF-8.
const BYTE_ORDER_MARK = '\uFEFF';

// Rows end with CR LF, as RFC 4180 (the CSV standard) asks, including the last one.
const ROW_END = '\r\n';

// A cell that begins with one of these is read by Excel, Google Sheets and LibreOffice as a formula
// (or as the start of one), even in a CSV file. A merchant name or a note could then run something
// like =HYPERLINK(...) or worse when the file is opened: the "CSV injection" problem. Starting such
// a text cell with an apostrophe makes the spreadsheet show it as plain text. Amounts, dates and
// times are left alone: the app writes those itself, and a negative amount must stay a number.
const FORMULA_STARTS = ['=', '+', '-', '@', '\t', '\r'];

// transaction.status as words. Anything else (the nightly sync's validator allows nothing else) is shown as it is stored.
const STATUS_LABELS = { '': '', pending: 'Pending', reversed: 'Reversed' };

/**
 * The CSV text for every transaction in the period, oldest first (as in the PDF's history: by date
 * and time, a transaction without a time at the end of its day, ties in the database's order).
 * A split transaction gives one row per part, so a spreadsheet's sums by category come out right.
 * An empty period still gives the header row.
 *
 *   transactionsCsv(database, { mode: 'month', month: '2026-10' })
 *
 * period is the same as the PDF report's: { mode: 'month', month }, { mode: 'year', year },
 * { mode: 'all' } or { mode: 'range', from, to } (both days included).
 */
export function transactionsCsv(database, period) {
  const transactions = [...transactionsInPeriod(database, period)].sort(oldestFirst);
  const rows = [CSV_COLUMNS];
  for (const transaction of transactions) rows.push(...transactionRows(database, transaction));
  return BYTE_ORDER_MARK + rows.map((row) => row.map(csvField).join(',') + ROW_END).join('');
}

/** The name the downloaded file gets: "FinTrack transactions, October 2026.csv". */
export function csvFileName(period) {
  return `FinTrack transactions, ${periodLabel(period)}.csv`;
}

/* -------------------------------------------------------------------------- */
/* Rows                                                                       */
/* -------------------------------------------------------------------------- */

/**
 * One row for an ordinary transaction, or one row per part for a split, each with that part's kind,
 * category and amount (a part already carries the transaction's sign). Each field is plain text,
 * ready for csvField.
 */
function transactionRows(database, transaction) {
  const isSplit = Boolean(transaction.split);
  return transaction.parts.map((part, index) => {
    const splitNote = isSplit ? ` (split ${index + 1} of ${transaction.parts.length})` : '';
    const cells = {
      Date: transaction.date,
      Time: transaction.time,
      Merchant: transaction.merchant,
      Amount: formatCsvAmount(part.amount),
      Category: part.category,
      'Was category': transaction.wasCategory,
      // The saved kind, not the in-memory 'housing' (a Housing purchase is exported as Spending).
      Type: kindLabel(part.storedKind) + splitNote,
      'One-time': part.storedKind === ONE_TIME_KIND ? 'Yes' : '',
      Account: accountName(database, transaction.accountId),
      Status: STATUS_LABELS[transaction.status] ?? transaction.status,
      // The same second line as the PDF's history: your note, or what the receipt says was bought.
      Note: transaction.note || transaction.receipt?.summary || '',
      'Bank description': transaction.bankText,
    };
    return CSV_COLUMNS.map((column) => (NOT_TEXT_COLUMNS.has(column) ? cells[column] : guardAgainstFormula(cells[column])));
  });
}

/** "Spending", "Card payment"…; a kind the app doesn't know is shown as it is stored. */
function kindLabel(kind) {
  return KIND_DESCRIPTIONS[kind]?.label || kind;
}

/**
 * An amount as a spreadsheet reads it: always two decimals, '.' for the point, a plain '-' in front
 * when it's negative, and no currency sign or thousands separators. "-1598.00", "45.10".
 * Amounts are from their own account's point of view, as stored.
 */
function formatCsvAmount(amount) {
  const digits = Math.abs(amount).toFixed(2);
  return amount < 0 && digits !== '0.00' ? `-${digits}` : digits;
}

/* -------------------------------------------------------------------------- */
/* CSV encoding                                                               */
/* -------------------------------------------------------------------------- */

/** A text cell that a spreadsheet would read as a formula, with an apostrophe in front so it stays text (see FORMULA_STARTS). */
function guardAgainstFormula(text) {
  const value = text || '';
  return FORMULA_STARTS.some((start) => value.startsWith(start)) ? `'${value}` : value;
}

/**
 * One field as RFC 4180 writes it: as it is, or in double quotes (with any quote inside doubled)
 * when it holds a comma, a quote or a line break.
 */
function csvField(value) {
  const text = value == null ? '' : String(value);
  return /[",\r\n]/.test(text) ? `"${text.replaceAll('"', '""')}"` : text;
}
