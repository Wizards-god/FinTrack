// Checking a download from Drive before it replaces the copy saved on this device.
//
// The nightly sync writes the database in several files, and a run that dies halfway can leave them
// out of step: a month file cut short, a month missing, the same transaction in two files. Showing
// that would quietly make your numbers wrong, so a download that fails these checks is not used. The
// saved copy stays on screen instead (data/database.js, app.js).
//
// The Android app runs the same three checks (core DownloadCheck.kt).

/**
 * What's wrong with a downloaded database, as a list of plain sentences (empty when it's fine).
 *   meta        the downloaded meta.json
 *   monthFiles  [{ name: 'txns-2026-10.json', data: <that file's parsed JSON> }]
 */
export function problemsWithDownload(meta, monthFiles) {
  const problems = [];
  const seenIds = new Set();
  const repeatedIds = new Set();
  const downloadedNames = new Set(monthFiles.map((file) => file.name));

  // 1. Each month file says in its header how many transactions it holds, and which month it is.
  for (const { name, data } of monthFiles) {
    const transactions = data?.txns;
    if (!Array.isArray(transactions)) {
      problems.push(`${name} has no list of transactions`);
      continue;
    }
    if (data.n !== transactions.length) problems.push(`${name} says ${data.n} transactions but holds ${transactions.length}`);

    const monthInName = name.replace(/^txns-/, '').replace(/\.json$/, '');
    if (data.month !== monthInName) problems.push(`${name} is for month ${data.month}`);

    for (const transaction of transactions) {
      if (seenIds.has(transaction?.id)) repeatedIds.add(transaction.id);
      seenIds.add(transaction?.id);
    }
  }

  // 2. Every month that meta.json lists has its file.
  for (const month of meta?.months || []) {
    if (!downloadedNames.has(`txns-${month}.json`)) problems.push(`txns-${month}.json is missing`);
  }

  // 3. No transaction id appears twice.
  if (repeatedIds.size) problems.push(`${repeatedIds.size} transaction id(s) appear twice`);

  return problems;
}
