// The PDF spending report: the period's totals, where the money went by category and by merchant,
// and, only if you ask for it, every transaction in the period. Drawn with export/pdf-document.js
// in the same theme the app is in when you press Download: light, or dark (charcoal pages).

import {
  daysBetween, formatDateWithYear, formatMoney, formatMonthAndYear, formatShortDate, formatSignedMoney, lastDayOfMonth,
  todayIsoDate,
} from '../core/format.js';
import { groupBy } from '../core/math.js';
import { accountName } from '../data/records.js';
import { categoryLabel, groupPaletteSlot, HOUSING_CATEGORY, KIND_DESCRIPTIONS, ONE_TIME_GROUP, ONE_TIME_KIND } from '../finance/kinds.js';
import { MOVE_KINDS } from '../finance/moves.js';
import { firstTransactionDate, oneTimeIn, referenceDate, spendingByMerchant } from '../finance/spending.js';
import { netNote, summarizeTransactions } from '../finance/totals.js';
import { createPdfDocument, PAGE_HEIGHT, PAGE_WIDTH } from './pdf-document.js';
import { oldestFirst, periodLabel, transactionsInPeriod } from './periods.js';

/* -------------------------------------------------------------------------- */
/* Look and layout                                                            */
/* -------------------------------------------------------------------------- */

/**
 * The two themes, with the colors from css/app.css (a PDF can't read the page's CSS variables).
 *   page      the whole page behind everything
 *   paper     the summary boxes and the logo tile (--surface)
 *   shading   every other table row
 *   track     the empty part of a bar
 *   positive  money in
 * palette is --palette-0 … --palette-8: each spending group owns one slot (groupPaletteSlot in finance/kinds.js).
 */
const THEMES = {
  light: {
    colors: {
      page: '#ffffff',
      paper: '#ffffff',
      text: '#1c1c1b',
      muted: '#5c5a55',
      faint: '#6e6c66',
      accent: '#8a6528',
      border: '#dedcd5',
      track: '#efede7',
      shading: '#f7f6f2', // a touch darker than --surface-2, so it survives printing
      positive: '#1f7a3a',
    },
    palette: ['#a8a59d', '#2a78d6', '#eb6834', '#1baf7a', '#eda100', '#e87ba4', '#008300', '#6250d6', '#e34948'],
  },
  dark: {
    colors: {
      page: '#1c1c1b', // --background
      paper: '#242423', // --surface
      text: '#ebe9e4',
      muted: '#aeaca6',
      faint: '#938f89',
      accent: '#c6a15e',
      border: '#343331',
      track: '#2f2f2d',
      shading: '#242423', // --surface: rows lift slightly off the charcoal page, like cards in the app
      positive: '#7cc795',
    },
    palette: ['#6f6c66', '#3987e5', '#d95926', '#199e70', '#c98500', '#d55181', '#008300', '#9085e9', '#e66767'],
  },
};

// The theme of the report being drawn right now. createSpendingReport sets both before drawing
// anything, and draws the whole report in one go (nothing else can run in between), so every
// drawing helper below can simply read them.
let colors = THEMES.light.colors;
let palette = THEMES.light.palette;

// The page, in points (72 to the inch). US Letter is 612 × 792.
const MARGIN = 54; // ¾ inch on the left and right
const CONTENT_LEFT = MARGIN;
const CONTENT_RIGHT = PAGE_WIDTH - MARGIN;
const CONTENT_WIDTH = CONTENT_RIGHT - CONTENT_LEFT;
const CONTENT_TOP = 54;
const CONTENT_BOTTOM = PAGE_HEIGHT - 66; // nothing but the footer goes below this
const FOOTER_RULE_Y = PAGE_HEIGHT - 48;
const FOOTER_BASELINE = PAGE_HEIGHT - 34;
const MADE_WITH_BASELINE = PAGE_HEIGHT - 22; // a second, centred footer line: where the report came from
const WEBSITE_ADDRESS = 'fintrack.parjanya.me';

// Helvetica's capital letters are 0.718 of the font size tall. Used to center a line of text
// vertically in a row: the baseline goes half a capital's height below the row's middle.
const CAP_HEIGHT = 0.718;

const TOP_MERCHANTS_IN_CHART = 12;

const BRAND_TILE_SIZE = 20; // the FinTrack logo at the top of the first page

// Section headings: a 14pt title, plus room for a 9pt grey subtitle when there is one.
const SECTION_HEADING_HEIGHT = 28;
const SECTION_SUBTITLE_HEIGHT = 18;

// Bar charts: one row per category or merchant.
const BAR_ROW_HEIGHT = 19;
const BAR_TEXT_SIZE = 9;
const BAR_THICKNESS = 8;
const BAR_CHART = {
  dotCenter: CONTENT_LEFT + 4,
  nameLeft: CONTENT_LEFT + 14,
  nameWidth: 140,
  barLeft: CONTENT_LEFT + 164,
  barRight: CONTENT_RIGHT - 104,
  amountRight: CONTENT_RIGHT - 40,
  shareRight: CONTENT_RIGHT,
};

// Tables: the merchant list and the transaction history.
const TABLE_HEADER_HEIGHT = 22;
const TABLE_ROW_HEIGHT = 18;
// The merchant table tightens its rows to this when that's all it takes to finish on the page,
// rather than leaving a row or two stranded on a page of their own.
const TABLE_TIGHT_ROW_HEIGHT = 16;
const TABLE_TWO_LINE_ROW_HEIGHT = 28; // a transaction with a note gets a second, smaller line
const TABLE_TEXT_SIZE = 8.5;
const TABLE_NOTE_SIZE = 7.5;
const TABLE_HEADER_SIZE = 7.5;
const TABLE_CELL_PADDING = 8; // space between the shaded row's edge and the first and last columns
const MONTH_HEADING_HEIGHT = 30;

// Each column has a left edge and a width; a right-aligned column's text ends at left + width.
// secondLineWidth lets a cell's small second line run on under the next column, when that column
// only ever holds one line.
const MERCHANT_COLUMNS = [
  { key: 'merchant', title: 'Merchant', left: CONTENT_LEFT + TABLE_CELL_PADDING, width: 164 },
  { key: 'category', title: 'Category', left: CONTENT_LEFT + 182, width: 118 },
  { key: 'purchases', title: 'Purchases', left: CONTENT_LEFT + 300, width: 48, align: 'right' },
  { key: 'average', title: 'Average', left: CONTENT_LEFT + 348, width: 58, align: 'right' },
  { key: 'total', title: 'Total', left: CONTENT_LEFT + 406, width: 58, align: 'right' },
  { key: 'share', title: 'Share', left: CONTENT_LEFT + 464, width: 32, align: 'right' },
];

// The one-time purchases: when, where, the category each came from, and the amount.
const ONE_TIME_COLUMNS = [
  { key: 'date', title: 'Date', left: CONTENT_LEFT + TABLE_CELL_PADDING, width: 52 },
  { key: 'merchant', title: 'Merchant', left: CONTENT_LEFT + 66, width: 220 },
  { key: 'was', title: 'Was', left: CONTENT_LEFT + 296, width: 130 },
  { key: 'amount', title: 'Amount', left: CONTENT_LEFT + 428, width: 68, align: 'right' },
];

const HISTORY_COLUMNS = [
  { key: 'date', title: 'Date', left: CONTENT_LEFT + TABLE_CELL_PADDING, width: 40 },
  { key: 'merchant', title: 'Merchant', left: CONTENT_LEFT + 52, width: 170, secondLineWidth: 280 }, // the note runs on under Category
  { key: 'category', title: 'Category', left: CONTENT_LEFT + 232, width: 104 },
  { key: 'account', title: 'Account', left: CONTENT_LEFT + 344, width: 84 },
  { key: 'amount', title: 'Amount', left: CONTENT_LEFT + 428, width: 68, align: 'right' },
];

/* -------------------------------------------------------------------------- */
/* The report                                                                 */
/* -------------------------------------------------------------------------- */

/**
 * Builds the spending report for one period and returns it as a PDF file (a Blob).
 *
 *   createSpendingReport(database, { period: { mode: 'month', month: '2026-10' } })
 *   createSpendingReport(database, { period: { mode: 'range', from: '2026-09-01', to: '2026-10-15' }, includeTransactions: true })
 *
 * period is { mode: 'month', month }, { mode: 'year', year: '2026' }, { mode: 'all' } or { mode: 'range', from, to }
 * (both days included).
 * theme is 'light' or 'dark'; export-sheet.js passes whichever the app is showing.
 * The totals are worked out exactly as the app's pages do (summarizeTransactions), so they match.
 */
export function createSpendingReport(database, { period, includeTransactions = false, theme = 'light' }) {
  const chosenTheme = THEMES[theme] || THEMES.light;
  colors = chosenTheme.colors;
  palette = chosenTheme.palette;

  const transactions = transactionsInPeriod(database, period);
  const totals = summarizeTransactions(database, transactions);
  const merchants = spendingByMerchant(database, transactions);

  const pdf = createPdfDocument({ title: `Spending report, ${periodLabel(period)}`, author: database.ownerName || '' });
  const layout = { pdf, y: CONTENT_TOP }; // y: how far down the current page the next thing goes
  addPage(pdf);

  drawTitleBlock(layout, database, period);
  drawSummaryBoxes(layout, totals, dayCountOf(database, period));
  drawCategorySection(layout, database, totals);
  drawMerchantSection(layout, merchants, totals);
  drawOneTimeSection(layout, transactions);
  if (includeTransactions) drawTransactionHistory(layout, database, transactions);
  drawFooters(pdf, period);

  return pdf.toBlob();
}

/** The name the downloaded file gets: "FinTrack spending report, October 2026.pdf". */
export function reportFileName(period) {
  return `FinTrack spending report, ${periodLabel(period)}.pdf`;
}

/* -------------------------------------------------------------------------- */
/* Periods and dates                                                          */
/* -------------------------------------------------------------------------- */

// Which transactions a period holds, and its label, are in periods.js: the CSV export uses the same ones.

/**
 * How many days the period covers, for the "a day" averages. Days that haven't happened yet
 * don't count: October is 16 days long on October 16. "All time" starts at the first transaction, and
 * so does a year the data starts partway through (2026 is 106 days long if the data begins on Jul 3).
 */
function dayCountOf(database, period) {
  let firstDay;
  let lastDay;
  if (period.mode === 'month') {
    firstDay = `${period.month}-01`;
    lastDay = lastDayOfMonth(period.month);
  } else if (period.mode === 'range') {
    firstDay = period.from;
    lastDay = period.to;
  } else if (period.mode === 'year') {
    const firstDataDay = firstTransactionDate(database);
    firstDay = firstDataDay && firstDataDay > `${period.year}-01-01` ? firstDataDay : `${period.year}-01-01`;
    lastDay = `${period.year}-12-31`;
  } else {
    firstDay = firstTransactionDate(database);
    if (!firstDay) return 0;
    lastDay = referenceDate(database);
  }

  const today = referenceDate(database);
  if (lastDay > today) lastDay = today;
  if (lastDay < firstDay) return 0;
  return daysBetween(firstDay, lastDay) + 1;
}

/* -------------------------------------------------------------------------- */
/* Small drawing helpers                                                      */
/* -------------------------------------------------------------------------- */

/**
 * Adds a page and paints its background. A PDF page has no color of its own (viewers show it white),
 * so the dark theme's charcoal is a rectangle covering the whole page, drawn before anything else.
 */
function addPage(pdf) {
  pdf.addPage();
  pdf.rect(0, 0, PAGE_WIDTH, PAGE_HEIGHT, { fill: colors.page });
}

/** Starts a new page and moves to its top. */
function startNewPage(layout) {
  addPage(layout.pdf);
  layout.y = CONTENT_TOP;
}

/** Starts a new page unless `height` more points fit above the footer. Returns true when it started one. */
function makeRoomFor(layout, height) {
  if (layout.y + height <= CONTENT_BOTTOM) return false;
  startNewPage(layout);
  return true;
}

/** The baseline that centers one line of text of this size in a row. */
function centeredBaseline(rowTop, rowHeight, fontSize) {
  return rowTop + rowHeight / 2 + (CAP_HEIGHT * fontSize) / 2;
}

/** A filled circle (a rectangle rounded all the way). */
function drawDot(pdf, centerX, centerY, radius, color) {
  pdf.rect(centerX - radius, centerY - radius, radius * 2, radius * 2, { fill: color, radius });
}

/** A spending group's color, e.g. Food → orange. */
function groupHexColor(group) {
  return palette[groupPaletteSlot(group)];
}

/** A transaction's color: its group's, or neutral gray when it doesn't count toward anything (like the app's dots). */
function transactionHexColor(transaction) {
  return transaction.isExcluded ? palette[0] : groupHexColor(transaction.group);
}

/** What share of the total an amount is: "31%", "<1%" for tiny non-zero shares, "" when there's nothing to share. */
function formatShare(amount, total) {
  if (!(total > 0) || !(amount > 0)) return '';
  const percent = (amount / total) * 100;
  if (percent < 0.5) return '<1%';
  return `${Math.round(percent)}%`;
}

/** The biggest font size (up to `largestSize`) at which `text` still fits in `maxWidth`. For big numbers in small boxes. */
function fontSizeToFit(pdf, text, font, largestSize, maxWidth) {
  let size = largestSize;
  while (size > 6 && pdf.measureText(text, font, size) > maxWidth) size -= 0.5;
  return size;
}

/** The space a section heading takes (more with a subtitle), so a section can check it fits before starting. */
function sectionHeadingHeight(subtitle) {
  return subtitle ? SECTION_HEADING_HEIGHT + SECTION_SUBTITLE_HEIGHT : SECTION_HEADING_HEIGHT;
}

/** A section's title, and the grey line under it if there is one. */
function drawSectionHeading(layout, title, subtitle) {
  const { pdf } = layout;
  pdf.text(CONTENT_LEFT, layout.y + 14, title, { font: 'bold', size: 14, color: colors.text });
  if (subtitle) pdf.text(CONTENT_LEFT, layout.y + 30, pdf.fitText(subtitle, 'regular', 9, CONTENT_WIDTH), { size: 9, color: colors.faint });
  layout.y += sectionHeadingHeight(subtitle);
}

/** A quiet line of text where a chart or table would be, when there's nothing to show. */
function drawNothingHere(layout, message) {
  layout.pdf.text(CONTENT_LEFT, layout.y + 12, message, { size: 9, color: colors.faint });
  layout.y += 30;
}

/* -------------------------------------------------------------------------- */
/* Title and summary                                                          */
/* -------------------------------------------------------------------------- */

/** The FinTrack logo (a rising line on a rounded tile, as in icons.js) with the name beside it. */
function drawBrand(pdf, left, top) {
  const tileSize = BRAND_TILE_SIZE;
  const scale = tileSize / 32; // the logo is designed on a 32 × 32 grid
  const onTile = (x, y) => [left + x * scale, top + y * scale];

  pdf.rect(left, top, tileSize, tileSize, { fill: colors.paper, stroke: colors.border, lineWidth: 0.75, radius: 8 * scale });

  const linePoints = [[7, 21.5], [12.5, 16], [16.5, 19.5], [25, 10.5]];
  for (let index = 1; index < linePoints.length; index++) {
    const [fromX, fromY] = onTile(...linePoints[index - 1]);
    const [toX, toY] = onTile(...linePoints[index]);
    pdf.line(fromX, fromY, toX, toY, { color: colors.accent, width: 2.4 * scale, cap: 'round' });
  }
  const [dotX, dotY] = onTile(25, 10.5);
  drawDot(pdf, dotX, dotY, 2.2 * scale, colors.accent);

  // "Fin" in the text color and "Track" in gold, like the app's sidebar.
  const nameLeft = left + tileSize + 8;
  const nameBaseline = centeredBaseline(top, tileSize, 13);
  const finWidth = pdf.text(nameLeft, nameBaseline, 'Fin', { font: 'bold', size: 13, color: colors.text });
  pdf.text(nameLeft + finWidth, nameBaseline, 'Track', { font: 'bold', size: 13, color: colors.accent });
}

/** "Prepared for Sam · generated Oct 31, 2026 · Demo data" */
function preparedLine(database) {
  const generatedOn = formatDateWithYear(todayIsoDate());
  const parts = database.ownerName
    ? [`Prepared for ${database.ownerName}`, `generated ${generatedOn}`]
    : [`Generated ${generatedOn}`];
  if (database.source === 'demo') parts.push('Demo data');
  return parts.join(' · ');
}

function drawTitleBlock(layout, database, period) {
  const { pdf } = layout;

  drawBrand(pdf, CONTENT_LEFT, layout.y);
  layout.y += BRAND_TILE_SIZE + 46; // the logo, then breathing room

  pdf.text(CONTENT_LEFT, layout.y, 'Spending report', { font: 'bold', size: 26, color: colors.text });
  layout.y += 24;
  pdf.text(CONTENT_LEFT, layout.y, periodLabel(period), { size: 14, color: colors.muted });
  layout.y += 20;
  pdf.text(CONTENT_LEFT, layout.y, pdf.fitText(preparedLine(database), 'regular', 9, CONTENT_WIDTH), { size: 9, color: colors.faint });
  layout.y += 20;

  pdf.line(CONTENT_LEFT, layout.y, CONTENT_RIGHT, layout.y, { color: colors.border, width: 0.75 });
  layout.y += 24;
}

/** "+ $389.00 one-time" and "+ $1,200.00 housing": one small line each under Spent, only for the ones there is. */
function setApartNotes(totals) {
  const notes = [];
  if (totals.oneTime > 0.004) notes.push(`+ ${formatMoney(totals.oneTime)} one-time`);
  if (totals.housing > 0.004) notes.push(`+ ${formatMoney(totals.housing)} housing`);
  return notes;
}

/** The small line under Net, short enough for the narrow box. */
function netBoxNote(totals) {
  const hasOneTime = totals.oneTime > 0.004;
  const hasHousing = totals.housing > 0.004;
  if (hasOneTime && hasHousing) return 'One-time, housing incl.';
  if (hasOneTime) return 'One-time included';
  if (hasHousing) return 'Housing included';
  return netNote(0);
}

/** Four figure boxes in a row: Spent, Money in, Net, Purchases. */
function drawSummaryBoxes(layout, totals, dayCount) {
  const { pdf } = layout;

  // The daily averages only make sense once something has been bought.
  const hasPurchases = dayCount > 0 && totals.purchaseCount > 0;
  const spentPerDay = hasPurchases ? `About ${formatMoney(totals.spent / dayCount)} a day` : '';
  const purchasesPerDay = hasPurchases ? `About ${(totals.purchaseCount / dayCount).toFixed(1)} a day` : '';
  const familySupport = totals.familySupport > 0 ? `${formatMoney(totals.familySupport)} Family Support` : 'No Family Support';

  const boxes = [
    // One-time purchases and housing are not in "Spent"; a small line each says how much there was.
    { label: 'Spent', value: formatMoney(totals.spent), note: spentPerDay, extraNotes: setApartNotes(totals) },
    { label: 'Money in', value: formatMoney(totals.moneyIn), note: familySupport },
    // The box is narrow: under "Net", "One-time included" says what the website's longer note says.
    { label: 'Net', value: formatSignedMoney(totals.net), note: netBoxNote(totals), color: totals.net > 0 ? colors.positive : colors.text },
    { label: 'Purchases', value: String(totals.purchaseCount), note: purchasesPerDay },
  ];

  const gap = 12;
  const boxWidth = (CONTENT_WIDTH - gap * (boxes.length - 1)) / boxes.length;
  const mostExtraNotes = Math.max(...boxes.map((box) => box.extraNotes?.length || 0));
  const boxHeight = 70 + mostExtraNotes * 12;
  const padding = 12;
  const innerWidth = boxWidth - padding * 2;

  boxes.forEach((box, index) => {
    const left = CONTENT_LEFT + index * (boxWidth + gap);
    const textLeft = left + padding;
    pdf.rect(left, layout.y, boxWidth, boxHeight, { fill: colors.paper, stroke: colors.border, lineWidth: 0.75, radius: 6 });

    pdf.text(textLeft, layout.y + 21, box.label, { size: 8.5, color: colors.muted });
    const valueSize = fontSizeToFit(pdf, box.value, 'bold', 17, innerWidth);
    pdf.text(textLeft, layout.y + 44, box.value, { font: 'bold', size: valueSize, color: box.color || colors.text });
    pdf.text(textLeft, layout.y + 59, pdf.fitText(box.note, 'regular', 7.5, innerWidth), { size: 7.5, color: colors.faint });
    (box.extraNotes || []).forEach((note, noteIndex) => {
      pdf.text(textLeft, layout.y + 71 + noteIndex * 12, pdf.fitText(note, 'regular', 7.5, innerWidth), { size: 7.5, color: colors.text });
    });
  });

  layout.y += boxHeight + 34;
}

/* -------------------------------------------------------------------------- */
/* Bar charts                                                                 */
/* -------------------------------------------------------------------------- */

/**
 * A horizontal bar chart, one row per item: "● Dining Out  ██████░░░░  $86.20  31%".
 * rows: [{ label, value, color }], biggest first. The biggest bar fills the track, and the
 * percentages are of `total`. A row with `apart: true` (One-time, Housing) gets no bar and no percentage, because it
 * isn't part of the total; it is also left out of what the other bars are scaled to, so a huge one-time
 * purchase or rent payment never shrinks them.
 */
function drawBarChart(layout, rows, total) {
  const { pdf } = layout;
  const largestValue = Math.max(...rows.filter((row) => !row.apart).map((row) => row.value), 0.01);
  const trackWidth = BAR_CHART.barRight - BAR_CHART.barLeft;

  for (const row of rows) {
    makeRoomFor(layout, BAR_ROW_HEIGHT);
    const middle = layout.y + BAR_ROW_HEIGHT / 2;
    const baseline = centeredBaseline(layout.y, BAR_ROW_HEIGHT, BAR_TEXT_SIZE);

    drawDot(pdf, BAR_CHART.dotCenter, middle, 3.5, row.color);
    pdf.text(BAR_CHART.nameLeft, baseline, pdf.fitText(row.label, 'regular', BAR_TEXT_SIZE, BAR_CHART.nameWidth), { size: BAR_TEXT_SIZE, color: colors.text });

    if (!row.apart) {
      const barTop = middle - BAR_THICKNESS / 2;
      const barLength = Math.max(2, (row.value / largestValue) * trackWidth); // even a tiny amount shows a sliver
      pdf.rect(BAR_CHART.barLeft, barTop, trackWidth, BAR_THICKNESS, { fill: colors.track, radius: 2 });
      pdf.rect(BAR_CHART.barLeft, barTop, barLength, BAR_THICKNESS, { fill: row.color, radius: 2 });
    }

    pdf.text(BAR_CHART.amountRight, baseline, formatMoney(row.value), { size: BAR_TEXT_SIZE, color: colors.text, align: 'right' });
    if (!row.apart) pdf.text(BAR_CHART.shareRight, baseline, formatShare(row.value, total), { size: 8, color: colors.faint, align: 'right' });

    layout.y += BAR_ROW_HEIGHT;
  }
}

/**
 * Before a chart: if the whole chart fits on a page but not on what's left of this one, start a
 * new page, so a chart is never split when it doesn't have to be.
 */
function keepChartTogether(layout, headingHeight, rowCount) {
  const chartHeight = headingHeight + rowCount * BAR_ROW_HEIGHT;
  const fullPage = CONTENT_BOTTOM - CONTENT_TOP;
  const minimumToStart = headingHeight + 3 * BAR_ROW_HEIGHT; // a long chart can start here if three rows fit
  makeRoomFor(layout, chartHeight <= fullPage ? chartHeight : minimumToStart);
}

function drawCategorySection(layout, database, totals) {
  const rows = [...totals.spentByCategory.entries()]
    .filter(([, amount]) => amount > 0.004) // only categories with spending; a refund-only category would be negative
    .sort((a, b) => b[1] - a[1])
    .map(([category, amount]) => ({ label: category, value: amount, color: groupHexColor(database.categories.get(category)?.group || 'Other') }));

  const categoryWord = rows.length === 1 ? 'category' : 'categories';
  const subtitle = rows.length ? `${formatMoney(totals.spent)} across ${rows.length} ${categoryWord}, biggest first` : '';

  // One-time purchases and housing get a row of their own after the regular categories, apart from their shares.
  const apartRows = [];
  if (totals.oneTime > 0.004) apartRows.push({ label: ONE_TIME_GROUP, value: totals.oneTime, color: groupHexColor(ONE_TIME_GROUP), apart: true });
  if (totals.housing > 0.004) apartRows.push({ label: HOUSING_CATEGORY, value: totals.housing, color: groupHexColor(HOUSING_CATEGORY), apart: true });
  const chartRowCount = rows.length + apartRows.length;

  keepChartTogether(layout, sectionHeadingHeight(subtitle), Math.max(chartRowCount, 1));
  drawSectionHeading(layout, 'Spending by category', subtitle);
  if (!chartRowCount) {
    drawNothingHere(layout, 'No spending in this period.');
  } else {
    if (rows.length) drawBarChart(layout, rows, totals.spent);
    if (apartRows.length) {
      drawBarChart(layout, apartRows, totals.spent);
      makeRoomFor(layout, 12);
      layout.pdf.text(BAR_CHART.nameLeft, layout.y + 8, 'Not in the totals above', { size: 7.5, color: colors.faint });
      layout.y += 12;
    }
  }

  layout.y += 26;
}

function drawMerchantSection(layout, merchants, totals) {
  const merchantsWithSpending = merchants.filter((merchant) => merchant.total > 0.004);
  const chartRows = merchantsWithSpending.slice(0, TOP_MERCHANTS_IN_CHART)
    .map((merchant) => ({ label: merchant.merchant, value: merchant.total, color: groupHexColor(merchant.group) }));

  let subtitle = '';
  if (merchantsWithSpending.length > TOP_MERCHANTS_IN_CHART) subtitle = `The top ${TOP_MERCHANTS_IN_CHART} of ${merchantsWithSpending.length} merchants`;
  else if (merchantsWithSpending.length) subtitle = 'Every merchant, biggest first';

  keepChartTogether(layout, sectionHeadingHeight(subtitle), Math.max(chartRows.length, 1));
  drawSectionHeading(layout, 'Spending by merchant', subtitle);
  if (!chartRows.length) {
    drawNothingHere(layout, 'No spending in this period.');
    return;
  }
  drawBarChart(layout, chartRows, totals.spent);
  layout.y += 26;

  drawMerchantTable(layout, merchants, totals);
}

/** The one-time purchases (not their refunds) in the period: date, merchant, the category each came from, amount. */
function drawOneTimeSection(layout, transactions) {
  const purchases = transactions
    .filter((transaction) => transaction.parts.some((part) => part.kind === ONE_TIME_KIND && part.amount < 0))
    .sort(oldestFirst);
  if (!purchases.length) return;

  const subtitle = 'Left out of the regular spending above';
  makeRoomFor(layout, sectionHeadingHeight(subtitle) + TABLE_HEADER_HEIGHT + 2 * TABLE_ROW_HEIGHT);
  drawSectionHeading(layout, 'One-time purchases', subtitle);
  drawTableHeader(layout, ONE_TIME_COLUMNS);

  purchases.forEach((transaction, index) => {
    if (makeRoomFor(layout, TABLE_ROW_HEIGHT)) drawTableHeader(layout, ONE_TIME_COLUMNS);
    drawTableRow(layout, ONE_TIME_COLUMNS, {
      date: { text: formatShortDate(transaction.date), color: colors.muted },
      merchant: { text: transaction.merchant },
      was: { text: transaction.wasCategory, color: colors.muted },
      amount: { text: formatMoney(oneTimeIn(transaction)), font: 'bold' }, // just the one-time parts of a split
    }, { height: TABLE_ROW_HEIGHT, shaded: index % 2 === 1 });
  });
  layout.y += 26;
}

/* -------------------------------------------------------------------------- */
/* Tables                                                                     */
/* -------------------------------------------------------------------------- */

/** The column titles, with a rule underneath. */
function drawTableHeader(layout, columns) {
  const { pdf } = layout;
  const baseline = layout.y + 13;
  for (const column of columns) {
    const x = column.align === 'right' ? column.left + column.width : column.left;
    pdf.text(x, baseline, column.title, { font: 'bold', size: TABLE_HEADER_SIZE, color: colors.muted, align: column.align || 'left' });
  }
  pdf.line(CONTENT_LEFT, layout.y + TABLE_HEADER_HEIGHT - 2, CONTENT_RIGHT, layout.y + TABLE_HEADER_HEIGHT - 2, { color: colors.border, width: 0.75 });
  layout.y += TABLE_HEADER_HEIGHT;
}

/**
 * One table row. `cells` maps each column's key to { text, color?, font?, dotColor?, secondLine? }:
 * dotColor puts a small colored dot before the text, secondLine adds a smaller grey line under it.
 * Text too long for its column ends in "…". Shaded rows get a light background.
 */
function drawTableRow(layout, columns, cells, { height, shaded }) {
  const { pdf } = layout;
  if (shaded) pdf.rect(CONTENT_LEFT, layout.y, CONTENT_WIDTH, height, { fill: colors.shading, radius: 3 });

  // A one-line row centers its text; a two-line row puts the first line near the top.
  const isTwoLines = height > TABLE_ROW_HEIGHT;
  const baseline = isTwoLines ? layout.y + 12 : centeredBaseline(layout.y, height, TABLE_TEXT_SIZE);

  for (const column of columns) {
    const cell = cells[column.key];
    if (!cell || cell.text === '') continue;

    const font = cell.font || 'regular';
    const color = cell.color || colors.text;
    let textLeft = column.left;
    let roomForText = column.width;

    if (cell.dotColor) {
      drawDot(pdf, column.left + 3, baseline - (CAP_HEIGHT * TABLE_TEXT_SIZE) / 2, 2.5, cell.dotColor);
      textLeft += 10;
      roomForText -= 10;
    }

    if (column.align === 'right') {
      pdf.text(column.left + column.width, baseline, cell.text, { font, size: TABLE_TEXT_SIZE, color, align: 'right' });
    } else {
      pdf.text(textLeft, baseline, pdf.fitText(cell.text, font, TABLE_TEXT_SIZE, roomForText), { font, size: TABLE_TEXT_SIZE, color });
    }

    if (cell.secondLine) {
      const roomForSecondLine = column.secondLineWidth || roomForText;
      pdf.text(textLeft, baseline + 10, pdf.fitText(cell.secondLine, 'regular', TABLE_NOTE_SIZE, roomForSecondLine), { size: TABLE_NOTE_SIZE, color: colors.faint });
    }
  }

  layout.y += height;
}

/** Every merchant in the period: purchases, the average purchase, the total and its share of spending. */
function drawMerchantTable(layout, merchants, totals) {
  const subtitle = `${merchants.length} ${merchants.length === 1 ? 'merchant' : 'merchants'}, biggest first`;
  makeRoomFor(layout, sectionHeadingHeight(subtitle) + TABLE_HEADER_HEIGHT + 3 * TABLE_ROW_HEIGHT);
  drawSectionHeading(layout, 'All merchants', subtitle);
  drawTableHeader(layout, MERCHANT_COLUMNS);

  // Slightly tighter rows when that lets the whole table finish on this page.
  const roomLeft = CONTENT_BOTTOM - layout.y;
  const fitsAtNormalHeight = merchants.length * TABLE_ROW_HEIGHT <= roomLeft;
  const fitsWhenTight = merchants.length * TABLE_TIGHT_ROW_HEIGHT <= roomLeft;
  const rowHeight = !fitsAtNormalHeight && fitsWhenTight ? TABLE_TIGHT_ROW_HEIGHT : TABLE_ROW_HEIGHT;

  merchants.forEach((merchant, index) => {
    if (makeRoomFor(layout, rowHeight)) drawTableHeader(layout, MERCHANT_COLUMNS); // repeat the titles on each new page

    drawTableRow(layout, MERCHANT_COLUMNS, {
      merchant: { text: merchant.merchant },
      category: { text: merchant.category, color: colors.muted, dotColor: groupHexColor(merchant.group) },
      purchases: { text: String(merchant.count) },
      average: { text: formatMoney(merchant.total / merchant.count), color: colors.muted },
      total: { text: formatMoney(merchant.total), font: 'bold' },
      share: { text: formatShare(merchant.total, totals.spent), color: colors.faint },
    }, { height: rowHeight, shaded: index % 2 === 1 });
  });
}

/* -------------------------------------------------------------------------- */
/* Transaction history                                                        */
/* -------------------------------------------------------------------------- */

/** True for a transfer, card payment or investing move: money moving between your own accounts. */
function isMoveBetweenOwnAccounts(transaction) {
  return transaction.parts.every((part) => MOVE_KINDS.has(part.kind));
}

/** "October 2026" across the table, with the month's count and spending on the right. */
function drawMonthHeading(layout, month, monthSummary, { continued = false } = {}) {
  const { pdf } = layout;
  const baseline = layout.y + 19;
  pdf.text(CONTENT_LEFT + TABLE_CELL_PADDING, baseline, `${formatMonthAndYear(month)}${continued ? ' (continued)' : ''}`, { font: 'bold', size: 10, color: colors.text });
  pdf.text(CONTENT_RIGHT - TABLE_CELL_PADDING, baseline, monthSummary, { size: 8, color: colors.faint, align: 'right' });
  layout.y += MONTH_HEADING_HEIGHT;
}

/** "23 transactions · $412.30 spent" */
function monthSummaryLine(database, transactionsThatMonth) {
  const totals = summarizeTransactions(database, transactionsThatMonth);
  const count = transactionsThatMonth.length;
  const oneTime = totals.oneTime > 0.004 ? ` · ${formatMoney(totals.oneTime)} one-time` : '';
  const housing = totals.housing > 0.004 ? ` · ${formatMoney(totals.housing)} housing` : '';
  return `${count} ${count === 1 ? 'transaction' : 'transactions'} · ${formatMoney(totals.spent)} spent${oneTime}${housing}`;
}

/** The cells for one transaction, in the style of the app's transaction rows (ui/transaction-row.js). */
function historyCells(database, transaction) {
  // Green for money in, grey for things that don't count (tuition pass-through, cancelled), like the app.
  let amountColor = colors.text;
  if (transaction.isExcluded) amountColor = colors.faint;
  else if (transaction.amount > 0) amountColor = colors.positive;

  const categoryText = transaction.isExcluded ? (KIND_DESCRIPTIONS[transaction.kind]?.label || transaction.category) : categoryLabel(transaction);
  const note = transaction.note || transaction.receipt?.summary || '';

  return {
    date: { text: formatShortDate(transaction.date), color: colors.muted },
    merchant: { text: transaction.merchant, secondLine: note },
    category: { text: categoryText, color: colors.muted, dotColor: transactionHexColor(transaction) },
    account: { text: accountName(database, transaction.accountId), color: colors.muted },
    amount: { text: formatSignedMoney(transaction.amount), color: amountColor },
  };
}

/**
 * Every transaction in the period, oldest first, a heading for each month, on its own page(s).
 * Transfers, card payments and investing moves between your own accounts are left out: they're
 * the same money changing places, not spending or money in.
 */
function drawTransactionHistory(layout, database, transactions) {
  const listed = transactions.filter((transaction) => !isMoveBetweenOwnAccounts(transaction)).sort(oldestFirst);

  startNewPage(layout);
  drawSectionHeading(layout, 'Transaction history', 'Oldest first. Transfers, card payments and investing moves between your own accounts are left out.');

  if (!listed.length) {
    drawNothingHere(layout, 'No transactions in this period.');
    return;
  }

  drawTableHeader(layout, HISTORY_COLUMNS);

  // The line on the right of each month's heading, worked out once per month.
  const summaryByMonth = new Map();
  for (const [month, transactionsThatMonth] of groupBy(listed, (transaction) => transaction.month)) {
    summaryByMonth.set(month, monthSummaryLine(database, transactionsThatMonth));
  }

  let currentMonth = null;
  let rowInMonth = 0; // for the alternating shading, which restarts under each month heading

  for (const transaction of listed) {
    const cells = historyCells(database, transaction);
    const rowHeight = cells.merchant.secondLine ? TABLE_TWO_LINE_ROW_HEIGHT : TABLE_ROW_HEIGHT;
    const monthSummary = summaryByMonth.get(transaction.month);

    if (transaction.month !== currentMonth) {
      // A month heading never sits alone at the bottom of a page: it needs its first row with it.
      if (makeRoomFor(layout, MONTH_HEADING_HEIGHT + rowHeight)) drawTableHeader(layout, HISTORY_COLUMNS);
      drawMonthHeading(layout, transaction.month, monthSummary);
      currentMonth = transaction.month;
      rowInMonth = 0;
    } else if (makeRoomFor(layout, rowHeight)) {
      // The month carries on over the page: repeat the column titles and the month.
      drawTableHeader(layout, HISTORY_COLUMNS);
      drawMonthHeading(layout, transaction.month, monthSummary, { continued: true });
    }

    drawTableRow(layout, HISTORY_COLUMNS, cells, { height: rowHeight, shaded: rowInMonth % 2 === 1 });
    rowInMonth++;
  }
}

/* -------------------------------------------------------------------------- */
/* Footer                                                                     */
/* -------------------------------------------------------------------------- */

/** "FinTrack · October 2026" and "Page 2 of 5" on every page, drawn last, once the page count is known. */
function drawFooters(pdf, period) {
  const footerLabel = `FinTrack · ${periodLabel(period)}`;
  for (let pageNumber = 1; pageNumber <= pdf.pageCount; pageNumber++) {
    pdf.goToPage(pageNumber);
    pdf.line(CONTENT_LEFT, FOOTER_RULE_Y, CONTENT_RIGHT, FOOTER_RULE_Y, { color: colors.border, width: 0.5 });
    pdf.text(CONTENT_LEFT, FOOTER_BASELINE, footerLabel, { size: 8, color: colors.faint });
    pdf.text(CONTENT_RIGHT, FOOTER_BASELINE, `Page ${pageNumber} of ${pdf.pageCount}`, { size: 8, color: colors.faint, align: 'right' });
    drawMadeWithFinTrack(pdf);
  }
}

/** "Made with FinTrack · fintrack.parjanya.me", centred under the footer, with the address clickable. */
function drawMadeWithFinTrack(pdf) {
  const lead = 'Made with FinTrack · ';
  const size = 7;
  const leadWidth = pdf.measureText(lead, 'regular', size);
  const addressWidth = pdf.measureText(WEBSITE_ADDRESS, 'regular', size);
  const left = (CONTENT_LEFT + CONTENT_RIGHT) / 2 - (leadWidth + addressWidth) / 2;
  pdf.text(left, MADE_WITH_BASELINE, lead, { size, color: colors.faint });
  pdf.text(left + leadWidth, MADE_WITH_BASELINE, WEBSITE_ADDRESS, { size, color: colors.muted });
  pdf.link(left + leadWidth, MADE_WITH_BASELINE - size, addressWidth, size + 2, `https://${WEBSITE_ADDRESS}`);
}
