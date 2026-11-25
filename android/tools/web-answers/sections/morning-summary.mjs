// Answers for the morning summary: what sync/morning_notification.py writes for the demo database on
// a spread of mornings, with and without amounts. Checked by MorningSummaryAnswersTest.kt.
//
// This one runs the Python script (the original of the message) rather than a website module.

import { execFileSync } from 'node:child_process';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

import { save } from '../lib.mjs';

// The website's copy unpacked by Gradle (see lib.mjs): it holds sync/ and public/demo.
const REPO = process.env.FINTRACK_WEBSITE || join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', 'core', 'build', 'website');
const SCRIPT = join(REPO, 'sync', 'morning_notification.py');
const DEMO = join(REPO, 'public', 'demo');

// Mornings that reach every branch of the message: mid-month, a Monday (adds last week), the 1st of
// a month (sums up the month that just ended), the first week (too early to predict budgets), and a
// month with no month before it to compare with.
const MORNINGS = [
  '2026-10-16', '2026-10-17', '2026-10-12', '2026-10-05', '2026-10-01', '2026-09-01', '2026-09-15',
  '2026-09-28', '2026-08-03', '2026-08-01', '2026-07-20', '2026-10-31', '2026-11-01',
];

/**
 * Runs the script with --dry-run, which prints "Would send …:", then the title, then the body.
 * Answers { title, body }.
 */
function messageFor(today, showAmounts) {
  const flags = ['--dry-run', `--today=${today}`];
  if (showAmounts) flags.push('--details');
  const printed = execFileSync('python', [SCRIPT, DEMO, 'unused-topic', ...flags], {
    encoding: 'utf8',
    env: { ...process.env, PYTHONUTF8: '1' }, // so "·" comes through as UTF-8 on Windows too
  });
  const lines = printed.replace(/\r/g, '').trimEnd().split('\n');
  return { title: lines[1].trim(), body: lines[2].trim() };
}

export default async function exportMorningSummary() {
  save('morning-summary.json', {
    mornings: MORNINGS.map((today) => ({
      today,
      discreet: messageFor(today, false),
      detailed: messageFor(today, true),
    })),
  });
}
