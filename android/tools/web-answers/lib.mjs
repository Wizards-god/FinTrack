// Helpers shared by every section in ./sections: importing the website's modules, loading the demo
// database the way the website does, freezing the clock, and saving a file of answers.

import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
// Gradle copies the parts of the website the tests need (from public/ and sync/ at the top of the
// repository, or from another commit with -Pfintrack.websiteRef) and names the folder in FINTRACK_WEBSITE
// (see core/build.gradle.kts, fetchWebsite).
const REPO = process.env.FINTRACK_WEBSITE || join(HERE, '..', '..', 'core', 'build', 'website');
const WEB_JS = join(REPO, 'public', 'js');
const DEMO = join(REPO, 'public', 'demo');
// The answers are generated, not kept in git: Gradle runs this before the tests (see core/build.gradle.kts)
// and adds the folder to the tests' resources.
const OUTPUT = join(HERE, '..', '..', 'core', 'build', 'web-answers', 'web-answers');

/** Imports one of the website's modules by its path under public/js, e.g. 'finance/totals.js'. */
export function importWebModule(relativePath) {
  return import(pathToFileURL(join(WEB_JS, relativePath)).href);
}

/** Reads one of the demo's JSON files, e.g. 'meta.json' or 'app-settings.json'. */
export function readDemoJson(fileName) {
  return JSON.parse(readFileSync(join(DEMO, fileName), 'utf8'));
}

/* -------------------------------------------------------------------------- */
/* A fixed "now"                                                              */
/* -------------------------------------------------------------------------- */

// Some of the website's sums look at the clock. The answers must not depend on the day the script
// happens to run, so the clock is frozen at noon on the day the demo's history ends.
const demoMeta = readDemoJson('meta.json');

/** The day the clock is frozen on: the demo's last update, "2026-11-24". */
export const FROZEN_TODAY = demoMeta.updated.slice(0, 10);

const RealDate = Date;
const FROZEN_NOW_MS = new RealDate(`${FROZEN_TODAY}T12:00:00`).getTime();

class FrozenDate extends RealDate {
  constructor(...parts) {
    if (parts.length === 0) super(FROZEN_NOW_MS);
    else super(...parts);
  }

  static now() {
    return FROZEN_NOW_MS;
  }
}
globalThis.Date = FrozenDate;

/* -------------------------------------------------------------------------- */
/* The demo database, and saving answers                                      */
/* -------------------------------------------------------------------------- */

/** Loads the demo the way the website does: meta.json plus the month files it lists. */
export async function loadDemoDatabase() {
  const { buildDatabase } = await importWebModule('data/records.js');
  const transactions = [];
  for (const month of demoMeta.months) {
    transactions.push(...readDemoJson(`txns-${month}.json`).txns);
  }
  return buildDatabase({ meta: demoMeta, txns: transactions, source: 'demo', fetchedAt: '2026-10-16T08:00:00Z' });
}

/** A Map can't be written as JSON; a list of [key, value] pairs can, and it keeps the order. */
export function pairs(map) {
  return [...map.entries()];
}

/** Saves one file of answers into the tests' resources. */
export function save(fileName, answers) {
  mkdirSync(OUTPUT, { recursive: true });
  writeFileSync(join(OUTPUT, fileName), `${JSON.stringify(answers, null, 1)}\n`);
  console.log(`wrote web-answers/${fileName}`);
}
