// Sorts what axe found on one page into "new" and "known", using the list in a11y-known.json.
// Kept free of Playwright so it can be tested on its own (a11y-filter.test.js).
//
// A known entry is { "rule": "<axe rule id>", "target": "<the element's selector, as axe writes it>" }.
// A problem is only tolerated when BOTH match, so a new element breaking the same rule still fails.
// An entry may also name a "project" (computer-dark or phone-light, from playwright.config.js) when the
// problem only shows in one layout; it is then ignored in the other.

/** The element's selector as one string, e.g. "footer > a" (axe gives it as a list for elements inside frames). */
export function targetText(node) {
  return node.target.join(' ');
}

/**
 * violations: axe's results.violations for the page.
 * knownEntries: the page's entries from a11y-known.json.
 * projectName: the layout being tested, so entries for the other layout are left out.
 * Returns:
 *   fresh - each violation reduced to only the elements that are not known (violations with none left are dropped);
 *   stale - the known entries that matched nothing on the page, which are safe to remove from the list.
 */
export function sortAxeResults(violations, allKnownEntries, projectName) {
  const knownEntries = allKnownEntries.filter((entry) => !entry.project || entry.project === projectName);
  const matched = new Set();
  const isKnown = (violation, node) =>
    knownEntries.some((entry) => {
      const same = entry.rule === violation.id && entry.target === targetText(node);
      if (same) matched.add(entry);
      return same;
    });

  const fresh = [];
  for (const violation of violations) {
    const newNodes = violation.nodes.filter((node) => !isKnown(violation, node));
    if (newNodes.length > 0) fresh.push({ ...violation, nodes: newNodes });
  }
  const stale = knownEntries.filter((entry) => !matched.has(entry));
  return { fresh, stale };
}
