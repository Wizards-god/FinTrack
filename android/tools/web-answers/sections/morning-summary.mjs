// Answers for the morning summary: what sync/morning_notification.py writes for the demo database on
// a spread of mornings, with and without amounts. Checked by MorningSummaryAnswersTest.kt.
//
// This one runs the Python script (the original of the message) rather than a website module.

import { execFileSync } from 'node:child_process';
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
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

// Mornings when the data is old, or only just old enough: the message is judged as of 6 am on that morning
// (when the script delivers it), and its first line says so once meta.updated is more than 27 hours back.
const STALE_CASES = [
  { name: 'fresh', updated: '2026-11-24T08:55:00-06:00', today: '2026-11-25' },
  { name: 'just under 27 hours', updated: '2026-11-24T03:00:01-06:00', today: '2026-11-25' },
  { name: 'just over 27 hours', updated: '2026-11-24T02:59:59-06:00', today: '2026-11-25' },
  { name: 'a night missed', updated: '2026-11-22T02:55:00-06:00', today: '2026-11-25' },
  { name: 'a night missed, on a Monday', updated: '2026-11-26T02:55:00-06:00', today: '2026-11-30' },
  { name: 'written in UTC', updated: '2026-11-24T03:00:00Z', today: '2026-11-26' },
  { name: 'no offset (Chicago time)', updated: '2026-11-22T02:55:00', today: '2026-11-25' },
];

/** A copy of the demo whose meta.json says it was last written at [updated]. Answers the folder. */
function demoUpdatedAt(updated) {
  const folder = mkdtempSync(join(tmpdir(), 'fintrack-stale-'));
  cpSync(DEMO, folder, { recursive: true });
  const metaPath = join(folder, 'meta.json');
  const meta = JSON.parse(readFileSync(metaPath, 'utf8'));
  meta.updated = updated;
  writeFileSync(metaPath, JSON.stringify(meta));
  return folder;
}

/**
 * Runs the script with --dry-run, which prints "Would send …:", then the title, then the body.
 * Answers { title, body }.
 */
function messageFor(today, showAmounts, folder = DEMO) {
  const flags = ['--dry-run', `--today=${today}`];
  if (showAmounts) flags.push('--details');
  const printed = execFileSync('python', [SCRIPT, folder, 'unused-topic', ...flags], {
    encoding: 'utf8',
    env: { ...process.env, PYTHONUTF8: '1' }, // so "·" comes through as UTF-8 on Windows too
  });
  const lines = printed.replace(/\r/g, '').trimEnd().split('\n');
  return { title: lines[1].trim(), body: lines[2].trim() };
}

/** Each stale case, with the message the script writes for it. */
function staleMornings() {
  return STALE_CASES.map((staleCase) => {
    const folder = demoUpdatedAt(staleCase.updated);
    try {
      return {
        ...staleCase,
        discreet: messageFor(staleCase.today, false, folder),
        detailed: messageFor(staleCase.today, true, folder),
      };
    } finally {
      rmSync(folder, { recursive: true, force: true });
    }
  });
}

export default async function exportMorningSummary() {
  save('morning-summary.json', {
    mornings: MORNINGS.map((today) => ({
      today,
      discreet: messageFor(today, false),
      detailed: messageFor(today, true),
    })),
    staleMornings: staleMornings(),
  });
}
