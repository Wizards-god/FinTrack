// Answers for the checks a download from Drive must pass before it replaces the saved copy: what the
// website's problemsWithDownload (data/download-check.js) says about a spread of good and bad downloads.
// Checked by DownloadCheckAnswersTest.kt. The function needs no browser, so it is imported as it is.

import { importWebModule, save } from '../lib.mjs';

/** A month file as the nightly sync writes it, with [count] made-up transactions ids starting at [firstId]. */
function monthFile(month, count, firstId, header = {}) {
  const txns = [];
  for (let index = 0; index < count; index += 1) txns.push({ id: `t-${firstId + index}`, date: `${month}-01`, amt: -1 });
  return { month, n: count, txns, ...header };
}

export default async function exportDownloadCheck() {
  const { problemsWithDownload } = await importWebModule('data/download-check.js');

  const scenarios = [
    { name: 'a good download', meta: { months: ['2026-10', '2026-11'] },
      files: { 'txns-2026-10.json': monthFile('2026-10', 3, 0), 'txns-2026-11.json': monthFile('2026-11', 2, 10) } },
    { name: 'no months at all', meta: { months: [] }, files: {} },
    { name: 'a month file cut short', meta: { months: ['2026-10'] },
      files: { 'txns-2026-10.json': { ...monthFile('2026-10', 3, 0), n: 5 } } },
    { name: 'a header with no count', meta: { months: ['2026-10'] },
      files: { 'txns-2026-10.json': { month: '2026-10', txns: [{ id: 'a' }, { id: 'b' }] } } },
    { name: 'a month missing', meta: { months: ['2026-10', '2026-11', '2026-12'] },
      files: { 'txns-2026-10.json': monthFile('2026-10', 1, 0) } },
    { name: 'a file for the wrong month', meta: { months: ['2026-10'] },
      files: { 'txns-2026-10.json': monthFile('2026-09', 1, 0) } },
    { name: 'a header with no month', meta: { months: ['2026-10'] },
      files: { 'txns-2026-10.json': { n: 1, txns: [{ id: 'a' }] } } },
    { name: 'the same id in two files', meta: { months: ['2026-10', '2026-11'] },
      files: { 'txns-2026-10.json': monthFile('2026-10', 3, 0), 'txns-2026-11.json': monthFile('2026-11', 3, 2) } },
    { name: 'ids repeated across three files', meta: { months: ['2026-10', '2026-11', '2026-12'] },
      files: { 'txns-2026-10.json': monthFile('2026-10', 4, 0), 'txns-2026-11.json': monthFile('2026-11', 4, 2), 'txns-2026-12.json': monthFile('2026-12', 3, 3) } },
    { name: 'no list of transactions', meta: { months: ['2026-10'] },
      files: { 'txns-2026-10.json': { month: '2026-10', n: 0 } } },
    { name: 'several things wrong at once', meta: { months: ['2026-10', '2026-11', '2026-12'] },
      files: { 'txns-2026-10.json': { ...monthFile('2026-10', 2, 0), n: 4 }, 'txns-2026-11.json': monthFile('2026-10', 2, 1) } },
    { name: 'an extra month file meta does not list', meta: { months: ['2026-10'] },
      files: { 'txns-2026-10.json': monthFile('2026-10', 1, 0), 'txns-2026-09.json': monthFile('2026-09', 1, 5) } },
    { name: 'no months key in meta', meta: {}, files: { 'txns-2026-10.json': monthFile('2026-10', 1, 0) } },
  ];

  save('download-check.json', {
    scenarios: scenarios.map((scenario) => ({
      name: scenario.name,
      meta: scenario.meta,
      files: scenario.files,
      problems: problemsWithDownload(
        scenario.meta,
        Object.entries(scenario.files).map(([name, data]) => ({ name, data })),
      ),
    })),
  });
}