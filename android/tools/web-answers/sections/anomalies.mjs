// Answers for finance/anomalies.js: the unusual activity found in the demo (on every day of its history),
// in the patterns/budgets/recurring databases and in small made-up histories built to reach each rule.
// Checked by AnomaliesAnswersTest.kt.
//
// It also saves how the website's localeCompare orders a lot of short texts, because the list of items
// is put in order by id with it (see compareIdsLikeTheWebsite in Anomalies.kt).

import { importWebModule, save } from '../lib.mjs';
import { anomalyDatabases } from '../anomaly-scenarios.mjs';

/** The look-back windows tried (null means the default, UNUSUAL_WINDOW_DAYS). 0 and 1 are the smallest windows. */
const LOOKBACKS = [null, 7, 1, 30, 0, 120];

/** The characters the short texts for the ordering check are made of: both cases, digits, and the punctuation ids use. */
const ORDERING_ALPHABET = ['a', 'A', 'b', 'B', 'z', '0', '1', '9', '-', ':', '_', ' ', '|', '&', '.', 'é'];

/** A small seeded random generator, so the same texts are made every run. */
function makeRandom(seed) {
  let state = seed >>> 0;
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
    return state / 4294967296;
  };
}

/** Short random texts over the alphabet above, and the order the website's localeCompare puts them in. */
function orderingAnswers() {
  const random = makeRandom(20261016);
  const texts = new Set(['', 'a', 'A', 'large:t1', 'large:t10', 'duplicate:t1:t2', 'duplicate:t10:t2', 'surge:2026-10:Dining Out', 'surge:2026-10:Dining Out Late']);
  while (texts.size < 600) {
    const length = Math.floor(random() * 7);
    let text = '';
    for (let index = 0; index < length; index++) text += ORDERING_ALPHABET[Math.floor(random() * ORDERING_ALPHABET.length)];
    texts.add(text);
  }

  const shuffled = [...texts];
  const sorted = [...texts].sort((a, b) => a.localeCompare(b));
  // Every pair among the first 80, so a single wrong rule shows up as a wrong sign.
  const signs = [];
  const sample = shuffled.slice(0, 80);
  for (const a of sample) {
    for (const b of sample) signs.push({ a, b, sign: Math.sign(a.localeCompare(b)) });
  }
  return { texts: shuffled, sorted, signs };
}

export default async function exportAnomalies() {
  const anomalies = await importWebModule('finance/anomalies.js');
  const databases = await anomalyDatabases();

  const answers = databases.map(({ name, input, database, todays, everyDay }) => {
    const runs = todays.map((today, index) => {
      // The demo is run on every day with the default window, and with all of them on every third.
      const lookbacks = !everyDay || index % 3 === 0 ? LOOKBACKS : [null];
      return {
        today,
        lookbacks: lookbacks.map((lookbackDays) => ({
          lookbackDays,
          items: lookbackDays === null
            ? anomalies.findAnomalies(database, { today })
            : anomalies.findAnomalies(database, { today, lookbackDays }),
        })),
      };
    });
    return { name, input, runs };
  });

  save('anomalies.json', {
    unusualWindowDays: anomalies.UNUSUAL_WINDOW_DAYS,
    ordering: orderingAnswers(),
    databases: answers,
  });
}
