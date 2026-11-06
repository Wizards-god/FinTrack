// Tiny number and list helpers used all over the app.

/** Money math in floating point leaves crumbs (0.1 + 0.2 = 0.30000000000000004). Round them off. */
export function roundToCents(amount) {
  return Math.round(amount * 100) / 100;
}

/** sumBy(transactions, (transaction) => transaction.amount) adds up one number from each item. */
export function sumBy(items, getValue = (item) => item) {
  return items.reduce((total, item) => total + getValue(item), 0);
}

/** The middle value: median([4, 9, 3]) → 4. With an even count it's the average of the middle two; with none, 0. */
export function median(values) {
  if (!values.length) return 0;
  const sorted = values.slice().sort((a, b) => a - b);
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2 === 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
}

/** Groups a list into a Map, keeping the order things first appear in. */
export function groupBy(items, getKey) {
  const groups = new Map();
  for (const item of items) {
    const key = getKey(item);
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(item);
  }
  return groups;
}
