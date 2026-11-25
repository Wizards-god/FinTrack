// Answers for ui/dismissals.js: which unusual items count as dismissed for a list of dismissed entries, the
// items still active, and the entries that "mark as fine" adds. Checked by DismissalsAnswersTest.kt.
//
// The website keeps the list in its settings; here the real functions are run on a list set up for the purpose
// (data/settings.js's useSettingsFor), so the answers come from the website's own code.

import { importWebModule, save } from '../lib.mjs';
import { anomalyDatabases } from '../anomaly-scenarios.mjs';

/** The most lists of dismissed entries tried on one database. */
const MOST_LISTS = 8;

/** Lists that are not what the app writes, but must still be read the same way (an older app, a hand-edited file). */
const ODD_LISTS = [
  ['', '|', 'a|b|c', 'x|', '|y', 'x||y', 'large:demo-0131|demo-0131', 'surge:2026-10:Entertainment', 'surge:2026-10:Entertainment|demo-0132', 'surge:2026-10:Entertainment', 'large:ab|'],
  ['A|B', 'a|b', 'dup', 'dup', 'dup|1', 'dup|1'],
];

/** The entries that dismiss one item, the way dismissInsight writes them: its id, then its id joined to each purchase. */
function entriesFor(item) {
  return [item.id, ...item.transactionIds.map((transactionId) => `${item.id}|${transactionId}`)];
}

export default async function exportDismissals() {
  const { findAnomalies } = await importWebModule('finance/anomalies.js');
  const dismissals = await importWebModule('ui/dismissals.js');
  const settings = await importWebModule('data/settings.js');
  const databases = await anomalyDatabases();

  /** Makes `dismissed` the settings' dismissed list, as if it had been loaded from Drive. */
  const useDismissed = (dismissed) => settings.useSettingsFor({ source: 'demo', appSettings: { dismissed } });

  const answers = databases.map(({ name, input, database, today: referenceDay, todays, everyDay }) => {
    // Use fewer days for the demo, where every day is available.
    const days = everyDay ? todays.filter((day, index) => index % 3 === 0 || day === referenceDay) : todays;
    const itemsByDay = days.map((day) => ({ day, items: findAnomalies(database, { today: day }) }));

    // The lists tried: none, the odd ones, and what dismissing everything on some day would write.
    const lists = [[], ...ODD_LISTS];
    const everyIdEver = [];
    for (const { items } of itemsByDay) {
      if (items.length && lists.length < MOST_LISTS) lists.push(items.flatMap(entriesFor));
      everyIdEver.push(...items.map((item) => item.id)); // ids only
    }
    if (everyIdEver.length) lists.push([...new Set(everyIdEver)]);
    const firstItem = itemsByDay.flatMap(({ items }) => items)[0];
    if (firstItem) lists.push(entriesFor(firstItem)); // one item: later items about the same purchases are hidden too

    const listAnswers = lists.map((dismissed) => {
      useDismissed(dismissed);
      const ids = [...dismissals.dismissedIds()];
      const runs = days.map((day) => {
        const items = findAnomalies(database, { today: day });
        const isDismissed = dismissals.dismissalChecker();
        return {
          today: day,
          flags: items.map((item) => isDismissed(item)),
          active: dismissals.activeAnomalies(database, { today: day }).map((item) => item.id),
          activeLast7: dismissals.activeAnomalies(database, { today: day, lookbackDays: 7 }).map((item) => item.id),
        };
      });
      return { dismissed, ids, runs };
    });

    // What "mark as fine" adds, for every item on the day the website treats as today (and for ids nobody has).
    useDismissed([]);
    const itemsToday = findAnomalies(database, { today: referenceDay });
    const idsToTry = [...itemsToday.map((item) => item.id), 'large:nothing-like-this', ''];
    const marks = idsToTry.map((id) => {
      useDismissed([]);
      dismissals.dismissInsight(id, database);
      const entries = settings.currentSettings().dismissed;
      // The rule written out in entriesFor above must agree with the website's real one.
      const item = itemsToday.find((candidate) => candidate.id === id);
      const expected = item ? entriesFor(item) : [id];
      if (JSON.stringify(entries) !== JSON.stringify(expected)) throw new Error(`dismissInsight wrote something else for ${id}`);
      return { id, entries };
    });

    return { name, input, today: referenceDay, lists: listAnswers, marks };
  });

  save('dismissals.json', { databases: answers });
}
