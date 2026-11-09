// The no-spend calendar: about a year of small squares, one column per week, Monday on top, like
// GitHub's contributions chart. This one makes the quiet days glow instead of the busy ones.
//
//   no-spend day   solid green (--positive)
//   bills-only day a paler green: only bills that charge by themselves
//   spent day      shaded by how much was spent, in four steps of the accent color
//   not known      a faint diagonal hatch: the app can't tell (it isn't over yet, or the card screenshots miss it)
//
// The markup and class names are the ones calendarHeatmapHtml uses (see heatmap.js), so the grid
// shares its layout styles. The colors live in the "no-spend streaks" section of app.css.
// Also exported: streakDayClasses, which the slim strip on Overview uses so it matches this calendar.

import { escapeHtml } from '../../core/dom.js';
import { countOf, formatLongDate, formatMoney, formatShortDate } from '../../core/format.js';
import { WEEKDAY_NAMES, weekdayIndex } from '../../finance/patterns.js';
import { weeksCovering, monthLabelForWeek } from './heatmap.js';

// The calendar shows at most this many weeks (a year and a bit). Older history is still counted
// in the streaks; it just doesn't fit on the squares.
const MOST_WEEKS_SHOWN = 53;

// The darkest spent shade is set by the 95th-percentile spending day, not the biggest one, so a
// single rent payment doesn't leave every other day looking pale (heatmap.js does the same).
const SCALE_PERCENTILE = 0.95;

// Spent days come in four shades. Level 4 is the busiest.
const SPENT_LEVELS = 4;

// Only every other row gets a weekday name: the squares are too small for seven labels.
const LABELLED_WEEKDAYS = new Set(['Mon', 'Wed', 'Fri']);

/* -------------------------------------------------------------------------- */
/* Shading                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * The spending that counts as the darkest shade: the day that 95% of spent days sit at or below.
 * 0 when nothing was spent (then every spent day gets the lightest shade).
 */
export function busiestSpendingTotal(days) {
  const totals = days.filter((day) => day.status === 'spent' && day.total > 0).map((day) => day.total).sort((a, b) => a - b);
  if (!totals.length) return 0;
  return totals[Math.floor((totals.length - 1) * SCALE_PERCENTILE)];
}

/**
 * Which of the four spent shades (1–4) a day gets. The level follows the square root of the day's
 * share of `scaleMax`, so a few big days don't wash all the others out. Never below 1: a spent day
 * is never drawn like an empty one, even when a refund outweighed it.
 */
function spentLevel(total, scaleMax) {
  if (!(total > 0) || !(scaleMax > 0)) return 1;
  const share = Math.min(total / scaleMax, 1);
  return Math.max(1, Math.ceil(Math.sqrt(share) * SPENT_LEVELS));
}

/**
 * The CSS classes that give a day its color: "status-no-spend", "status-bills-only", "status-unknown",
 * or "status-spent level-3". Pass `scaleMax` from busiestSpendingTotal(days).
 */
export function streakDayClasses(day, scaleMax) {
  if (day.status === 'spent') return `status-spent level-${spentLevel(day.total, scaleMax)}`;
  return `status-${day.status}`;
}

/* -------------------------------------------------------------------------- */
/* Words for tooltips                                                         */
/* -------------------------------------------------------------------------- */

/** What a square that isn't a link says when you hover it: "Fri, Oct 16 · no-spend day". */
function plainTitle(day) {
  const what = {
    'no-spend': 'no-spend day',
    'bills-only': 'only bills that charge on their own',
    unknown: 'not known yet, so it isn’t counted',
  }[day.status];
  return `${WEEKDAY_NAMES[weekdayIndex(day.date)]}, ${formatShortDate(day.date)} · ${what}`;
}

/* -------------------------------------------------------------------------- */
/* The calendar                                                               */
/* -------------------------------------------------------------------------- */

/**
 * The calendar for a streakHistory(...) result. Days after `today`, and the days of the first week
 * before the range begins, are left blank. A spent day links to that day in Activity.
 */
export function streakCalendarHtml(history, { today }) {
  if (!history.days.length) return '<div class="empty"><b>No days to show</b>There’s no spending history yet.</div>';

  const lastDate = history.days[history.days.length - 1].date < today ? history.days[history.days.length - 1].date : today;
  const dayByDate = new Map(history.days.map((day) => [day.date, day]));

  // Show the newest MOST_WEEKS_SHOWN weeks at most.
  const allWeeks = weeksCovering(history.days[0].date, lastDate);
  const weeks = allWeeks.slice(-MOST_WEEKS_SHOWN);
  const firstDate = weeks[0][0] > history.days[0].date ? weeks[0][0] : history.days[0].date;
  const scaleMax = busiestSpendingTotal(history.days.filter((day) => day.date >= firstDate));

  // The first column holds the weekday names; every column starts with a slot for the month name.
  const weekdayColumn = `<div class="calendar-weekdays" aria-hidden="true">
      <span class="calendar-month"></span>
      ${WEEKDAY_NAMES.map((weekday) => `<span class="calendar-weekday">${LABELLED_WEEKDAYS.has(weekday) ? weekday : ''}</span>`).join('')}
    </div>`;

  const weekColumns = weeks.map((weekDates, weekIndex) => {
    const monthLabel = monthLabelForWeek(weeks, weekIndex, firstDate, lastDate);
    const squares = weekDates.map((date) => {
      const day = dayByDate.get(date);
      if (!day || date < firstDate || date > lastDate) return '<span class="calendar-day blank" aria-hidden="true"></span>';
      return dayHtml(day, { today, scaleMax });
    }).join('');
    return `<div class="calendar-week"><span class="calendar-month" aria-hidden="true">${escapeHtml(monthLabel)}</span>${squares}</div>`;
  }).join('');

  const rangeName = `No-spend days, ${formatShortDate(firstDate)} to ${formatShortDate(lastDate)}`;
  return `<div class="calendar-heatmap streak-calendar" role="group" aria-label="${escapeHtml(rangeName)}">
      <div class="calendar-scroll"><div class="calendar-grid">${weekdayColumn}${weekColumns}</div></div>
      ${legendHtml()}
    </div>`;
}

/** One day's square: a link to that day's activity when something was spent, a plain square otherwise. */
function dayHtml(day, { today, scaleMax }) {
  const todayClass = day.date === today ? ' today' : '';
  const classes = `calendar-day streak-day ${streakDayClasses(day, scaleMax)}${todayClass}`;

  if (day.status !== 'spent') {
    return `<span class="${classes}" title="${escapeHtml(plainTitle(day))}" aria-hidden="true"></span>`;
  }

  const shortName = `${WEEKDAY_NAMES[weekdayIndex(day.date)]}, ${formatShortDate(day.date)}`;
  const tooltip = `${shortName} · ${formatMoney(day.total)} · ${countOf(day.count, 'purchase')}`; // "Fri, Oct 16 · $42.10 · 3 purchases"
  const spokenLabel = `${formatLongDate(day.date)}: ${formatMoney(day.total)}, ${countOf(day.count, 'purchase')}`;
  return `<a class="${classes}" href="/activity?q=on:${escapeHtml(day.date)}" title="${escapeHtml(tooltip)}" aria-label="${escapeHtml(spokenLabel)}"></a>`;
}

/** The key under the calendar: a square and a few words for each of the four kinds of day. */
function legendHtml() {
  const items = [
    ['status-no-spend', 'No-spend day'],
    ['status-bills-only', 'Bills only'],
    ['status-spent level-2', 'Spent (darker is more)'],
    ['status-unknown', 'Not known'],
  ];
  const entries = items.map(([classes, label]) => `<span class="streak-legend-item"><i class="streak-swatch ${classes}"></i>${label}</span>`);
  return `<div class="streak-legend">${entries.join('')}</div>`;
}
