// The "‹ October 2026 › All" control on Overview, Activity and Flow.
//
// A period is { mode: 'month', month: '2026-10' } or { mode: 'all', month: '2026-10' }.
// In "all" mode the month is remembered, so tapping the month label brings you back to it.

import { escapeHtml } from '../core/dom.js';
import { addMonths, formatMonthAndYear, formatMonthName, todayIsoDate } from '../core/format.js';
import { groupBy } from '../core/math.js';
import { sessionStore, STORAGE_KEYS } from '../core/storage.js';
import { ICONS } from '../icons.js';

const thisMonth = () => todayIsoDate().slice(0, 7);
const newestMonth = (database) => database.months[database.months.length - 1];

/** Opens on this month when it has data, otherwise on the newest month that does. */
export function defaultPeriod(database) {
  const month = database.months.includes(thisMonth()) ? thisMonth() : newestMonth(database) || thisMonth();
  return { mode: 'month', month };
}

/** The period you were looking at in this tab, if any. */
export function savedPeriod() {
  return sessionStore.read(STORAGE_KEYS.selectedPeriod);
}

export function savePeriod(period) {
  sessionStore.write(STORAGE_KEYS.selectedPeriod, period);
}

/**
 * The months with data as choices for a dropdown (ui/select-menu.js), newest first, under a heading for
 * each year: [{ heading: '2026', options: [{ value: '2026-10', label: 'October', buttonLabel: 'October 2026' }, …] }].
 */
export function monthChoiceGroups(database) {
  const monthsNewestFirst = [...database.months].reverse();
  const monthsByYear = groupBy(monthsNewestFirst, (month) => month.slice(0, 4));
  return [...monthsByYear.entries()].map(([year, months]) => ({
    heading: year,
    options: months.map((month) => ({ value: month, label: formatMonthName(month), buttonLabel: formatMonthAndYear(month) })),
  }));
}

export function periodPickerHtml(period, database) {
  const firstMonth = database.months[0] || period.month;
  // You can step forward to this month even before it has data, but not past it.
  const lastMonth = [thisMonth(), newestMonth(database) || ''].sort().pop();
  const shownMonth = period.mode === 'month' ? period.month : lastMonth;
  const isMonthMode = period.mode === 'month';

  return `<div class="period" role="group" aria-label="Period">
    <button type="button" data-period="previous" aria-label="Previous month" ${isMonthMode && shownMonth <= firstMonth ? 'disabled' : ''}>${ICONS.previous}</button>
    <button type="button" class="month-label" data-period="month" aria-pressed="${isMonthMode}">${escapeHtml(formatMonthAndYear(shownMonth))}</button>
    <button type="button" data-period="next" aria-label="Next month" ${isMonthMode && shownMonth >= lastMonth ? 'disabled' : ''}>${ICONS.next}</button>
    <button type="button" data-period="all" aria-pressed="${period.mode === 'all'}">All</button>
  </div>`;
}

/** The period after pressing one of the picker's buttons ('previous', 'month', 'next' or 'all'). */
export function periodAfterPressing(button, period, database) {
  const month = period.mode === 'month' ? period.month : newestMonth(database) || thisMonth();
  if (button === 'all') return { mode: 'all', month };
  if (button === 'month') return { mode: 'month', month };
  return { mode: 'month', month: addMonths(month, button === 'previous' ? -1 : 1) };
}
