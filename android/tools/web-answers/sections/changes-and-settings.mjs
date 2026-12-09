// Answers for edits made in the app: pending changes laid over the data, the change files' names and
// text (public/js/data/changes.js), and settings changes replayed in turn (public/js/data/settings.js).
// Checked by ChangesAndSettingsAnswersTest.kt.

import { importWebModule, readDemoJson, save } from '../lib.mjs';

/** The demo's raw database, as the website keeps it before building records: { meta, txns, source }. */
function demoRaw() {
  const meta = readDemoJson('meta.json');
  const txns = [];
  for (const month of meta.months) txns.push(...readDemoJson(`txns-${month}.json`).txns);
  return { meta, txns, source: 'demo' };
}

export default async function exportChangesAndSettings() {
  const changes = await importWebModule('data/changes.js');
  const records = await importWebModule('data/records.js');
  const settings = await importWebModule('data/settings.js');
  const raw = demoRaw();

  // Find transactions of each sort to edit, so the answers don't depend on hand-picked ids.
  const spend = raw.txns.filter((t) => t.kind === 'spend' && t.amt < 0 && !t.split);
  const flagged = raw.txns.filter((t) => t.flag);
  const unflagged = raw.txns.find((t) => !t.flag && t.kind === 'spend');
  const moneyIn = raw.txns.find((t) => t.amt > 0 && ['income', 'family'].includes(t.kind) && !t.split);
  const transfer = raw.txns.find((t) => t.kind === 'transfer');
  const withNote = raw.txns.find((t) => t.note);
  const merchantWithSeveral = spend.find((t) => spend.filter((other) => other.merchant.toLowerCase() === t.merchant.toLowerCase()).length > 1);
  const spendCategory = raw.meta.categories.find((c) => c.kind === 'spend' && c.name !== spend[0].cat).name;
  const familyCategory = raw.meta.categories.find((c) => c.kind === 'family')?.name || 'Family Support';

  // One-time purchases: money out into One-time and back, the demo's own one-time purchase moved out, money in moved
  // into One-time, and moves that must be refused (a split, a transfer, a one-time purchase to Family Support).
  const oneTimeCategory = 'One-time';
  const oneTimePurchase = raw.txns.find((t) => t.kind === 'one_off' && t.amt < 0);
  const split = raw.txns.find((t) => t.split && t.split.length);

  const pendingChanges = [
    {
      localId: 'local-1', unsent: true, createdTime: '2026-11-06T14:03:00.000Z',
      change: { v: 1, madeAt: '2026-11-06T14:03:00.000Z', edits: [
        { type: 'category', transactionId: spend[0].id, category: spendCategory },
        { type: 'note', transactionId: spend[0].id, note: '  Lunch with Sam  ' },
      ] },
    },
    {
      fileId: 'file-2', unsent: false, createdTime: '2026-11-07T09:15:00.000Z',
      change: { v: 1, madeAt: '2026-11-07T09:15:00.000Z', edits: [
        { type: 'looks-right', transactionId: flagged[0].id },
        { type: 'looks-right', transactionId: unflagged.id }, // not flagged: does nothing
        { type: 'category', transactionId: moneyIn.id, category: spendCategory }, // money in to a spending category: a refund
      ] },
    },
    {
      fileId: 'file-3', unsent: false, createdTime: '2026-11-08T21:40:00.000Z',
      change: { v: 1, madeAt: '2026-11-08T21:40:00.000Z', edits: [
        { type: 'merchant-category', merchant: merchantWithSeveral.merchant.toUpperCase(), category: spendCategory },
      ] },
    },
    {
      localId: 'local-4', unsent: true, createdTime: '2026-11-09T07:05:00.000Z',
      change: { v: 1, madeAt: '2026-11-09T07:05:00.000Z', edits: [
        { type: 'category', transactionId: transfer.id, category: spendCategory }, // a transfer can't change category
        { type: 'category', transactionId: 'no-such-id', category: spendCategory },
        { type: 'category', transactionId: spend[1].id, category: 'No Such Category' },
        { type: 'note', transactionId: withNote.id, note: '' }, // clears the note
        { type: 'note', transactionId: spend[2].id, note: spend[2].note || '' }, // the same note: does nothing
        { type: 'mystery', transactionId: spend[3].id },
        { type: 'category', transactionId: spend[4].id, category: familyCategory }, // money out can't become Family Support
        { type: 'note', transactionId: spend[5].id, note: 'A very long note that goes on and on past the sixty characters the sheet quotes, and further' },
      ] },
    },
    {
      fileId: 'file-5', unsent: false, createdTime: '2026-11-10T12:00:00.000Z',
      change: { v: 1, madeAt: '2026-11-10T12:00:00.000Z', edits: [
        { type: 'category', transactionId: spend[0].id, category: spend[0].cat }, // back again: applies over local-1
        ...(flagged[1] ? [{ type: 'looks-right', transactionId: flagged[1].id }] : []),
      ] },
    },
    {
      localId: 'local-6', unsent: true, createdTime: '2026-11-11T08:00:00.000Z',
      change: { v: 1, madeAt: '2026-11-11T08:00:00.000Z', edits: [
        { type: 'category', transactionId: spend[6].id, category: oneTimeCategory }, // becomes one-time, remembering where it was
        { type: 'category', transactionId: spend[7].id, category: oneTimeCategory },
        { type: 'category', transactionId: oneTimePurchase.id, category: oneTimePurchase.was }, // back to Travel: spending again, no "was"
        { type: 'category', transactionId: moneyIn.id, category: oneTimeCategory }, // money in can be one-time too (a refund of one)
        ...(split ? [{ type: 'category', transactionId: split.id, category: oneTimeCategory }] : []), // a split can't move
        { type: 'category', transactionId: transfer.id, category: oneTimeCategory }, // nor a transfer
        { type: 'category', transactionId: spend[8].id, category: oneTimeCategory },
        { type: 'category', transactionId: spend[8].id, category: familyCategory }, // one-time money out can't become Family Support
      ] },
    },
    {
      fileId: 'file-7', unsent: false, createdTime: '2026-11-12T08:00:00.000Z',
      change: { v: 1, madeAt: '2026-11-12T08:00:00.000Z', edits: [
        { type: 'category', transactionId: spend[7].id, category: spendCategory }, // out of One-time again: spending, "was" dropped
      ] },
    },
  ];

  const result = changes.withPendingChanges(raw, pendingChanges);
  const before = new Map(raw.txns.map((t) => [t.id, JSON.stringify(t)]));
  const changedTransactions = result.txns
    .filter((t) => before.get(t.id) !== JSON.stringify(t))
    .map((t) => ({ id: t.id, cat: t.cat, kind: t.kind, note: t.note ?? '', was: t.was ?? '', hasFlag: Boolean(t.flag), by: t.by ?? '', pending: t._pending ?? [] }));

  // Change files: a merchant rule first, an unknown transaction, an awkward merchant name, and a bad date.
  const fileChanges = [
    ...pendingChanges.map((pending) => pending.change),
    { v: 1, madeAt: '2026-11-11T23:59:00.000Z', edits: [{ type: 'category', transactionId: 'gone-id', category: spendCategory }] },
    { v: 1, madeAt: '2026-11-12T00:30:00.000Z', edits: [{ type: 'merchant-category', merchant: 'Shop: "A/B" <C>|D*?', category: spendCategory }] },
    { v: 1, madeAt: '2026-11-13T15:45:00.000Z', edits: [{ type: 'merchant-category', merchant: 'A merchant with a name long enough to be cut short in the file name, really', category: spendCategory }] },
    { v: 1, madeAt: '2026-11-14T08:00:00.000Z', edits: [{ type: 'mystery' }] },
  ];

  // Settings: one long run of changes from the demo's settings, every state recorded.
  const settingsChanges = [
    { type: 'set-budgets', budgets: { total: 1200.555, categories: { 'Dining Out': 150, Groceries: '300', Shopping: -5, Fun: 0, Coffee: 'lots' } } },
    { type: 'dismiss', entries: ['surge:2026-10:Entertainment', 'surge:2026-10:Entertainment|demo-0082', 'large:demo-0131'] },
    { type: 'dismiss', entries: ['large:demo-0131', 'dup:demo-0001'] },
    { type: 'restore', id: 'surge:2026-10:Entertainment' },
    { type: 'save-search', name: 'Rides', query: 'q=uber' },
    { type: 'save-search', name: 'RIDES', query: 'q=lyft' }, // the same name (any case) replaces it
    { type: 'save-search', name: 'Coffee again', query: 'q=brew' }, // the same query replaces it
    { type: 'save-search', name: '', query: 'q=x' }, // no name: ignored
    { type: 'delete-search', name: 'Coffee again' },
    { type: 'save-search', name: 'One', query: 'q=1' },
    { type: 'save-search', name: 'Two', query: 'q=2' },
    { type: 'delete-search', index: 0 },
    { type: 'mark-subscription', key: 'streambox', mark: { status: 'keep', at: '2026-10-16', merchant: 'StreamBox', yearlyCost: 179.88, price: 14.99 } },
    { type: 'mark-subscription', key: 'gymco', mark: { status: 'cancelling', at: '2026-10-17', merchant: 'GymCo', yearlyCost: 240 } },
    { type: 'mark-subscription', key: 'bad', mark: { status: 'maybe', at: '2026-10-17' } },
    { type: 'mark-subscription', key: 'streambox', mark: null },
    { type: 'set-comparisons', comparisons: [{ name: ' Movie ticket ', price: 14.5 }, { name: '', price: 3 }, { name: 'Free', price: 0 }] },
    { type: 'set-comparisons', comparisons: null },
    { type: 'from-a-newer-app', anything: true },
    { type: 'set-budgets', budgets: null },
    // The Accounts switch: only a plain true counts housing as regular spending.
    { type: 'set-housing-regular', value: true },
    { type: 'set-budgets', budgets: { total: 500, categories: {} } }, // another change leaves the switch alone
    { type: 'set-housing-regular', value: 'true' },
    { type: 'set-housing-regular', value: true },
    { type: 'set-housing-regular', value: 1 },
    { type: 'set-housing-regular', value: true },
    { type: 'set-housing-regular', value: false },
    { type: 'set-housing-regular' },
  ];
  let current = settings.settingsFor({ appSettings: readDemoJson('app-settings.json'), source: 'answers' });
  const settingsStates = [{ change: null, settings: current }];
  for (const change of settingsChanges) {
    current = settings.applySettingsChange(current, change);
    settingsStates.push({ change, settings: current });
  }

  // Which kinds of category each sort of transaction may be moved to.
  const kinds = ['spend', 'refund', 'family', 'income', 'tuition', 'transfer', 'card_payment', 'invest', 'void', 'one_off', 'mystery'];
  const allowedKinds = [];
  for (const kind of kinds) {
    for (const amt of [-10, 10, 0]) {
      for (const hasSplit of [false, true]) {
        const transaction = { kind, amt, split: hasSplit ? [{ kind: 'spend', cat: 'Groceries', amt: 5 }] : undefined };
        allowedKinds.push({ kind, amt, hasSplit, allowed: records.allowedCategoryKinds(transaction) });
      }
    }
  }

  // Settings files as found in Drive (cleaned), and two copies merged (a failed upload once left two): the newer copy
  // wins for the housing switch, a copy written before the switch existed doesn't have it, and a value that isn't a
  // plain true or false is not a value.
  const foundFiles = [null, {}, { housingIsRegular: true }, { housingIsRegular: false }, { housingIsRegular: 'true' }, { housingIsRegular: 1 }, { housingIsRegular: null }];
  const cleanedFiles = foundFiles.map((found) => ({ found, cleaned: settings.cleanSettings(found) }));
  const merges = [];
  for (const older of foundFiles) {
    for (const newer of foundFiles) {
      merges.push({ older, newer, merged: settings.mergeSettings(settings.cleanSettings(older), settings.cleanSettings(newer)) });
    }
  }
  merges.push({
    older: { housingIsRegular: true, budgets: { total: 100, categories: {} } },
    newer: { budgets: { total: 200, categories: {} } },
    merged: settings.mergeSettings(settings.cleanSettings({ housingIsRegular: true, budgets: { total: 100, categories: {} } }), settings.cleanSettings({ budgets: { total: 200, categories: {} } })),
  });

  save('changes-and-settings.json', {
    cleanedFiles,
    merges,
    allowedKinds,
    pendingChanges,
    changedTransactions,
    pendingChangeList: result._pendingChangeList,
    files: fileChanges.map((change) => ({ change, name: changes.changeFileName(change, raw), text: changes.changeFileText(change, raw) })),
    settingsStates,
  });
}
