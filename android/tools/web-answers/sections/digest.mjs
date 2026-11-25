// Answers for finance/digest.js: the weekly digest (its numbers, headline and sentences) for the demo on every
// day, for the patterns/budgets/recurring databases and for small made-up weeks (more, less and about the same
// as usual, nothing at all, refunds only, ties, bills coming up, late bills). Checked by DigestAnswersTest.kt.
//
// The "is this item dismissed" test is the website's own (ui/dismissals.js), given a list of dismissed entries.

import { importWebModule, save } from '../lib.mjs';
import { anomalyDatabases } from '../anomaly-scenarios.mjs';

/** The entries that dismiss one item, the way ui/dismissals.js writes them: its id, then its id joined to each purchase. */
function entriesFor(item) {
  return [item.id, ...item.transactionIds.map((transactionId) => `${item.id}|${transactionId}`)];
}

/** A digest as plain data: the transaction becomes its id, the recurring charges keep what the digest shows of them. */
function describeDigest(digest) {
  return {
    ...digest,
    biggestPurchase: digest.biggestPurchase ? digest.biggestPurchase.id : null,
    upcoming: digest.upcoming.map((item) => ({
      key: item.key,
      merchant: item.merchant,
      latestAmount: item.latestAmount,
      nextDate: item.nextDate,
      daysUntil: item.daysUntil,
    })),
  };
}

export default async function exportDigest() {
  const { weeklyDigest } = await importWebModule('finance/digest.js');
  const dismissals = await importWebModule('ui/dismissals.js');
  const settings = await importWebModule('data/settings.js');
  const databases = await anomalyDatabases({ forDigest: true });

  /** The website's own dismissal test, for a list of dismissed entries. */
  const checkerFor = (dismissed) => {
    settings.useSettingsFor({ source: 'demo', appSettings: { dismissed } });
    return dismissals.dismissalChecker();
  };

  const answers = databases.map(({ name, input, database, todays }) => {
    const runs = todays.map((today) => {
      const digest = weeklyDigest(database, { today });

      // When the week has unusual items, also try hiding some of them.
      const dismissedRuns = [];
      if (digest.anomalies.length) {
        const variants = [
          entriesFor(digest.anomalies[0]), // the first one, with the purchases it covers
          digest.anomalies.map((item) => item.id), // all of them, by id only
          digest.anomalies.flatMap(entriesFor), // all of them, fully
          [digest.anomalies[digest.anomalies.length - 1].id], // only the last, by id
        ];
        for (const dismissed of variants) {
          dismissedRuns.push({ dismissed, digest: describeDigest(weeklyDigest(database, { today, isDismissed: checkerFor(dismissed) })) });
        }
      }

      return { today, digest: describeDigest(digest), dismissedRuns };
    });
    return { name, input, runs };
  });

  save('digest.json', { databases: answers });
}
