// The Export sheet: pick a period, then download either the PDF spending report
// (export/spending-report.js), with every transaction added if you like, or every transaction as a
// CSV file for a spreadsheet (export/transactions-csv.js). It opens in the same slide-in sheet as a
// transaction's details. Both files are made right here in the browser; nothing is uploaded.

import { escapeHtml, findElement, showToast } from '../core/dom.js';
import { lastDayOfMonth } from '../core/format.js';
import { createSpendingReport, reportFileName } from '../export/spending-report.js';
import { csvFileName, transactionsCsv } from '../export/transactions-csv.js';
import { firstTransactionDate } from '../finance/spending.js';
import { yearsWithData } from '../finance/year.js';
import { ICONS } from '../icons.js';
import { monthChoiceGroups } from './period-picker.js';
import { attachSelectMenu, selectMenuHtml } from './select-menu.js';
import { openSheet } from './transaction-sheet.js';

// The period dropdown's two special choices. Every other choice is a month, like "2026-10",
// or a whole year, like "year-2026" (the value starts with YEAR_PREFIX).
const ALL_TIME = 'all';
const CUSTOM_DATES = 'range';
const YEAR_PREFIX = 'year-';

// The download link's temporary address is released after this long. Releasing it straight away
// can cancel the download in some browsers before it has started.
const RELEASE_DOWNLOAD_URL_AFTER_MS = 60 * 1000;

const PDF_BUTTON_LABEL = 'Download PDF';
const CSV_BUTTON_LABEL = 'Download CSV';
const BUTTON_LABEL_WHILE_WORKING = 'Preparing…';

// The CSV's type, with its character set, so whatever opens it reads the file as UTF-8.
const CSV_MIME_TYPE = 'text/csv;charset=utf-8';

/**
 * Opens the export options in the sheet. The period you're looking at (from the period picker,
 * or { mode: 'range', from, to }, or { mode: 'year', year: '2026' } from the Year in review page)
 * is chosen to begin with.
 */
export function openExportSheet(database, period) {
  openSheet(exportSheetHtml(database, period));
  attachListeners(database);
}

/* -------------------------------------------------------------------------- */
/* Markup                                                                     */
/* -------------------------------------------------------------------------- */

/** The first and last day with any transactions: the limits for the custom dates. */
function dataDateRange(database) {
  const firstDate = firstTransactionDate(database);
  if (!firstDate) return { firstDate: '', lastDate: '' };
  return { firstDate, lastDate: database.transactions[0].date }; // newest first, so [0] is the latest
}

/** What the dropdown starts on: the period passed in, or the newest month if that one has no data. */
function startingChoice(database, period) {
  if (period?.mode === 'all') return ALL_TIME;
  if (period?.mode === 'range') return CUSTOM_DATES;
  if (period?.mode === 'year' && yearsWithData(database).includes(String(period.year))) return `${YEAR_PREFIX}${period.year}`;
  if (period?.mode === 'month' && database.months.includes(period.month)) return period.month;
  return database.months[database.months.length - 1] || ALL_TIME;
}

/**
 * The custom dates to show at first. A custom period keeps its own dates; otherwise they cover the
 * chosen month (or all the data), kept inside the days that have data.
 */
function startingDates(database, period, choice) {
  const { firstDate, lastDate } = dataDateRange(database);
  if (period?.mode === 'range') return { from: period.from, to: period.to };
  if (choice === ALL_TIME) return { from: firstDate, to: lastDate };

  if (choice.startsWith(YEAR_PREFIX)) {
    const year = choice.slice(YEAR_PREFIX.length);
    const yearStart = `${year}-01-01`;
    const yearEnd = `${year}-12-31`;
    return { from: yearStart < firstDate ? firstDate : yearStart, to: yearEnd > lastDate ? lastDate : yearEnd };
  }

  const monthStart = `${choice}-01`;
  const monthEnd = lastDayOfMonth(choice);
  return {
    from: monthStart < firstDate ? firstDate : monthStart,
    to: monthEnd > lastDate ? lastDate : monthEnd,
  };
}

/**
 * The period dropdown's choices: the months with data, newest first, under a heading for each year
 * ("2026": October, September…), then a whole-year choice for each year with data ("All of 2026"),
 * All time and Custom dates.
 */
function periodChoiceGroups(database) {
  const wholeYears = yearsWithData(database).map((year) => ({ value: `${YEAR_PREFIX}${year}`, label: `All of ${year}` }));
  return [
    ...monthChoiceGroups(database),
    { options: [...wholeYears, { value: ALL_TIME, label: 'All time' }, { value: CUSTOM_DATES, label: 'Custom dates…' }] },
  ];
}

function exportSheetHtml(database, period) {
  const choice = startingChoice(database, period);
  const dates = startingDates(database, period, choice);
  const { firstDate, lastDate } = dataDateRange(database);
  const dateLimits = `min="${escapeHtml(firstDate)}" max="${escapeHtml(lastDate)}"`;

  // No <form> on purpose: the site's security policy blocks form submissions (form-action 'none'
  // in vercel.json), so the button simply runs on click.
  return `
    <div class="sheet-head"><span class="pill">Export</span><button class="btn icon ghost" data-action="close-sheet" aria-label="Close">${ICONS.close}</button></div>
    <div class="sheet-body">
      <h2 class="export-title" id="sheet-title">Export</h2>
      <p class="export-intro">A tidy PDF spending report, or every transaction as a CSV for a spreadsheet.</p>
      <div class="export-form">
        <div class="form-field">
          <span class="form-label" id="export-period-label">Period</span>
          ${selectMenuHtml({ id: 'export-period', labelId: 'export-period-label', groups: periodChoiceGroups(database), selectedValue: choice, icon: ICONS.calendar })}
        </div>
        <div class="export-dates" id="export-dates" ${choice === CUSTOM_DATES ? '' : 'hidden'}>
          <label class="form-field"><span class="form-label">From</span><input class="form-input" type="date" id="export-from" value="${escapeHtml(dates.from)}" ${dateLimits}></label>
          <label class="form-field"><span class="form-label">To</span><input class="form-input" type="date" id="export-to" value="${escapeHtml(dates.to)}" ${dateLimits}></label>
        </div>
        <label class="export-option">
          <input type="checkbox" id="export-history" aria-describedby="export-history-hint">
          <span>
            <span class="export-option-title">Include full transaction history in the PDF</span>
            <span class="export-hint" id="export-history-hint">Every purchase and money in for the period. Transfers, card payments and investing, which only move money between your own accounts, are left out. The CSV always has every transaction in the period, oldest first, including transfers, card payments and investing.</span>
          </span>
        </label>
        <div class="export-buttons">
          <button type="button" class="btn primary export-download" id="export-download">${PDF_BUTTON_LABEL}</button>
          <button type="button" class="btn export-download" id="export-download-csv">${CSV_BUTTON_LABEL}</button>
        </div>
      </div>
    </div>`;
}

/* -------------------------------------------------------------------------- */
/* Behaviour                                                                  */
/* -------------------------------------------------------------------------- */

function attachListeners(database) {
  const sheetContent = findElement('#sheet-content');
  const find = (selector) => findElement(selector, sheetContent);

  // The From and To dates only show while "Custom dates…" is the chosen period.
  const periodMenu = attachSelectMenu(find('#export-period'), {
    onChange: (choice) => { find('#export-dates').hidden = choice !== CUSTOM_DATES; },
  });

  /** The period to export, or null (with a message) when the custom dates aren't both filled in. */
  const periodToExport = () => {
    const period = chosenPeriod(find, periodMenu.value());
    if (!period) showToast('Pick a start and an end date');
    return period;
  };

  // While either file is being made, both buttons wait, as in the app: a second press can't start
  // a second file halfway through the first.
  const pdfButton = find('#export-download');
  const csvButton = find('#export-download-csv');
  const buttons = [
    { button: pdfButton, label: PDF_BUTTON_LABEL },
    { button: csvButton, label: CSV_BUTTON_LABEL },
  ];

  pdfButton.addEventListener('click', () => {
    const period = periodToExport();
    if (period) downloadReport(database, period, find('#export-history').checked, buttons, pdfButton);
  });

  csvButton.addEventListener('click', () => {
    const period = periodToExport();
    if (period) downloadCsv(database, period, buttons, csvButton);
  });
}

/** Disables every download button, and says "Preparing…" on the one that was pressed. */
function startWorking(buttons, pressedButton) {
  for (const { button } of buttons) button.disabled = true;
  pressedButton.textContent = BUTTON_LABEL_WHILE_WORKING;
}

/** Turns every download button back on, each with its own label. */
function stopWorking(buttons) {
  for (const { button, label } of buttons) {
    button.disabled = false;
    button.textContent = label;
  }
}

/**
 * The period the sheet is set to, from the dropdown's choice (a month, a whole year, ALL_TIME or CUSTOM_DATES).
 * Null when custom dates are missing. Dates in the wrong order are swapped.
 */
function chosenPeriod(find, choice) {
  if (choice === ALL_TIME) return { mode: 'all' };
  if (choice.startsWith(YEAR_PREFIX)) return { mode: 'year', year: choice.slice(YEAR_PREFIX.length) };
  if (choice !== CUSTOM_DATES) return { mode: 'month', month: choice };

  const from = find('#export-from').value; // "2026-09-01", or '' when empty
  const to = find('#export-to').value;
  if (!from || !to) return null;
  return from <= to ? { mode: 'range', from, to } : { mode: 'range', from: to, to: from };
}

/** Waits until the browser has painted, so "Preparing…" shows before the PDF work starts. */
function waitForPaint() {
  return new Promise((resolve) => requestAnimationFrame(() => setTimeout(resolve, 0)));
}

async function downloadReport(database, period, includeTransactions, buttons, pressedButton) {
  startWorking(buttons, pressedButton);

  try {
    await waitForPaint();
    // The PDF comes out in whichever theme the app is showing right now (theme.js sets data-theme).
    const theme = document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light';
    const pdfFile = createSpendingReport(database, { period, includeTransactions, theme });
    saveFile(pdfFile, reportFileName(period));
    showToast('PDF saved');
  } catch (error) {
    console.error(error);
    showToast(error.message || 'Couldn’t make the PDF');
  } finally {
    stopWorking(buttons);
  }
}

/** Makes the CSV of every transaction in the period and downloads it. Quick, but it still says "Preparing…" for a big history. */
async function downloadCsv(database, period, buttons, pressedButton) {
  startWorking(buttons, pressedButton);

  try {
    await waitForPaint();
    const csvFile = new Blob([transactionsCsv(database, period)], { type: CSV_MIME_TYPE });
    saveFile(csvFile, csvFileName(period));
    showToast('CSV saved');
  } catch (error) {
    console.error(error);
    showToast(error.message || 'Couldn’t make the CSV');
  } finally {
    stopWorking(buttons);
  }
}

/** Hands a file to the browser as a download, through a temporary link that's clicked and removed. */
function saveFile(file, fileName) {
  const fileUrl = URL.createObjectURL(file);
  const link = document.createElement('a');
  link.href = fileUrl;
  link.download = fileName;
  link.hidden = true;

  document.body.appendChild(link); // Firefox only follows links that are part of the page
  link.click();
  link.remove();

  setTimeout(() => URL.revokeObjectURL(fileUrl), RELEASE_DOWNLOAD_URL_AFTER_MS);
}
