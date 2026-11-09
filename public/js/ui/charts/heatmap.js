// Heatmaps: grids of shaded squares that show *when* you spend. The darker the square, the more spent.
//   weekdayTimeHeatmapHtml  days of the week down the side, times of day across the top
//   calendarHeatmapHtml     one small square per day and a column per week, like GitHub's contributions chart
// Plain HTML rather than SVG, so a day can be a real link and the grid can shrink to fit a phone.
// The styles are in the "heatmaps" section of app.css.

import { escapeHtml } from '../../core/dom.js';
import {
  addDays, countOf, formatCompactMoney, formatLongDate, formatMoney, formatShortDate, formatShortMonthName, todayIsoDate,
} from '../../core/format.js';
import { TIME_BANDS, WEEKDAY_NAMES, weekdayIndex } from '../../finance/patterns.js';

/**
 * How much of the accent color each shade mixes into the empty-square gray (--track), from level 0
 * (nothing spent) to level 4 (the busiest squares). The steps aren't even on purpose: levels 1–3 stay
 * light enough for ordinary text on top, and level 4 is the full accent, which takes its text in the
 * surface color instead (see .heat-4 in app.css). Every level keeps its amount at 4.4:1 contrast or
 * better, in both themes.
 */
const ACCENT_PERCENT_BY_LEVEL = [0, 20, 35, 50, 100];
const DARKEST_LEVEL = ACCENT_PERCENT_BY_LEVEL.length - 1;

// The calendar's darkest shade is set by its 95th-percentile spending day rather than its biggest
// one, so a single rent payment doesn't leave every other day looking pale.
const CALENDAR_SCALE_PERCENTILE = 0.95;

// Narrow phones show shorter column headings. The full name stays in the tooltip and for screen readers.
const SHORT_BAND_LABELS = { Morning: 'Morn', Afternoon: 'Aftn', Evening: 'Eve' };

// The calendar labels only every other row, like GitHub does: the squares are too small for seven labels.
const LABELLED_WEEKDAYS = new Set(['Mon', 'Wed', 'Fri']);

/* -------------------------------------------------------------------------- */
/* Shading                                                                    */
/* -------------------------------------------------------------------------- */

/**
 * Which shade (0–4) a value gets on a scale where `scaleMax` is the darkest. Nothing spent is 0.
 * Above that, the level follows the square root of the value's share of `scaleMax`, so a few big
 * squares don't wash all the others out: a quarter of the biggest value already reaches level 2.
 */
function shadeLevel(value, scaleMax) {
  if (!(value > 0) || !(scaleMax > 0)) return 0;
  const share = Math.min(value / scaleMax, 1);
  return Math.max(1, Math.ceil(Math.sqrt(share) * DARKEST_LEVEL));
}

/** The CSS background for a shade level. */
function shadeColor(level) {
  if (level === 0) return 'var(--track)';
  return `color-mix(in srgb, var(--accent) ${ACCENT_PERCENT_BY_LEVEL[level]}%, var(--track))`;
}

/* -------------------------------------------------------------------------- */
/* Words for tooltips and screen readers                                      */
/* -------------------------------------------------------------------------- */

/** 0 → "midnight", 12 → "noon", 17 → "5 pm". */
function hourName(hour) {
  if (hour === 0 || hour === 24) return 'midnight';
  if (hour === 12) return 'noon';
  return hour < 12 ? `${hour} am` : `${hour - 12} pm`;
}

/** "Evening, 5 pm–9 pm" */
function bandDescription(band) {
  return `${band.label}, ${hourName(band.from)}–${hourName(band.to)}`;
}

/**
 * The same facts twice: "Fri evening · $42.10 · 3 purchases" for the hover tooltip, and
 * "Fri evening, $42.10, 3 purchases" for screen readers (which read "·" aloud as "dot").
 */
function describe(what, total, count) {
  const facts = count > 0 ? [what, formatMoney(total), countOf(count, 'purchase')] : [what, 'no purchases'];
  return { title: facts.join(' · '), label: facts.join(', ') };
}

/* -------------------------------------------------------------------------- */
/* Weekday × time of day                                                      */
/* -------------------------------------------------------------------------- */

/**
 * A grid with the days of the week down the side and the times of day across the top. Each square
 * shows what was spent then, shaded by how much. `data` is spendingByWeekdayAndTime(...).
 * Only card purchases have a time, so a note under the grid says how many purchases it covers.
 */
export function weekdayTimeHeatmapHtml(data) {
  if (!data.timedCount) {
    return '<div class="empty"><b>No times yet</b>Only card purchases come with a time of day.</div>';
  }

  const columnHeadings = TIME_BANDS.map(bandHeadingHtml).join('');

  const rows = data.rows.map((row) => {
    const cells = row.cells.map((cell) => {
      const level = shadeLevel(cell.total, data.maxTotal);
      const { title, label } = describe(`${row.weekday} ${cell.band.toLowerCase()}`, cell.total, cell.count);
      const amount = cell.count > 0 ? `<span class="num">${formatCompactMoney(cell.total)}</span>` : '';
      return `<span class="heatmap-cell heat-${level}" role="cell" style="background:${shadeColor(level)}"
        title="${escapeHtml(title)}" aria-label="${escapeHtml(label)}">${amount}</span>`;
    }).join('');

    return `<div class="heatmap-row" role="row">
        <span class="heatmap-weekday" role="rowheader">${escapeHtml(row.weekday)}</span>${cells}
      </div>`;
  }).join('');

  const allPurchases = data.timedCount + data.untimedCount;
  const coverage = `Only card purchases come with a time of day, so this covers ${data.timedCount} of ${countOf(allPurchases, 'purchase')}.`;
  const note = data.untimedCount ? `<p class="small-print heatmap-note">${coverage}</p>` : '';

  return `<div class="heatmap" role="table" aria-label="Purchases by day of the week and time of day">
      <div class="heatmap-row heatmap-head" role="row">
        <span class="heatmap-weekday" role="columnheader"><span class="visually-hidden">Day</span></span>${columnHeadings}
      </div>
      ${rows}
    </div>${note}`;
}

/**
 * A column heading such as "Afternoon". It holds a long and a short name ("Aftn") and CSS shows one
 * of them, depending on the screen width. The aria-label gives screen readers the full name either way,
 * and hovering shows the hours ("Afternoon, 2 pm–5 pm").
 */
function bandHeadingHtml(band) {
  const shortName = SHORT_BAND_LABELS[band.label] || band.label;
  return `<span class="heatmap-heading" role="columnheader" aria-label="${escapeHtml(band.label)}" title="${escapeHtml(bandDescription(band))}">
        <span class="heatmap-heading-long" aria-hidden="true">${escapeHtml(band.label)}</span>
        <span class="heatmap-heading-short" aria-hidden="true">${escapeHtml(shortName)}</span>
      </span>`;
}

/* -------------------------------------------------------------------------- */
/* Calendar                                                                   */
/* -------------------------------------------------------------------------- */

/**
 * One square per day, a column per week (Monday at the top), with the month's name above the
 * week it starts in. A day with spending links to that day in Activity. Days after `today`, and
 * the days of the first week before the range begins, are left blank.
 *
 * `days` is dailySpending(...): [{ date, total, count }], one entry per day, oldest first.
 * Pass `today` as referenceDate(database) so the demo blanks the right days.
 */
export function calendarHeatmapHtml(days, { today = todayIsoDate() } = {}) {
  if (!days.length) return '<div class="empty"><b>No days to show</b>There’s no spending history yet.</div>';

  const dayByDate = new Map(days.map((day) => [day.date, day]));
  const firstDate = days[0].date;
  const lastDate = days[days.length - 1].date < today ? days[days.length - 1].date : today;
  const scaleMax = busyDayTotal(days);
  const weeks = weeksCovering(firstDate, lastDate);

  // The first column holds the weekday names; after it, one column per week. Both kinds start with a
  // slot for the month name, so the rows of squares and the weekday names line up.
  const weekdayColumn = `<div class="calendar-weekdays" aria-hidden="true">
      <span class="calendar-month"></span>
      ${WEEKDAY_NAMES.map((weekday) => `<span class="calendar-weekday">${LABELLED_WEEKDAYS.has(weekday) ? weekday : ''}</span>`).join('')}
    </div>`;

  const weekColumns = weeks.map((weekDates, weekIndex) => {
    const monthLabel = monthLabelForWeek(weeks, weekIndex, firstDate, lastDate);
    const squares = weekDates.map((date) => {
      const isInRange = date >= firstDate && date <= lastDate;
      if (!isInRange) return '<span class="calendar-day blank" aria-hidden="true"></span>';
      return calendarDayHtml(date, dayByDate.get(date), { today, scaleMax });
    }).join('');
    return `<div class="calendar-week"><span class="calendar-month" aria-hidden="true">${escapeHtml(monthLabel)}</span>${squares}</div>`;
  }).join('');

  const legendSquares = ACCENT_PERCENT_BY_LEVEL.map((_, level) => `<i style="background:${shadeColor(level)}"></i>`).join('');
  const rangeName = `Daily spending, ${formatShortDate(firstDate)} to ${formatShortDate(lastDate)}`;

  return `<div class="calendar-heatmap" role="group" aria-label="${escapeHtml(rangeName)}">
      <div class="calendar-scroll"><div class="calendar-grid">${weekdayColumn}${weekColumns}</div></div>
      <div class="heatmap-legend" aria-hidden="true"><span>Less</span>${legendSquares}<span>More</span></div>
    </div>`;
}

/** One day's square: a link to that day's activity when something was spent, a plain square otherwise. */
function calendarDayHtml(date, day, { today, scaleMax }) {
  const total = day?.total ?? 0;
  const count = day?.count ?? 0;
  const level = shadeLevel(total, scaleMax);
  const todayClass = date === today ? ' today' : '';
  const style = `background:${shadeColor(level)}`;
  const shortName = `${WEEKDAY_NAMES[weekdayIndex(date)]}, ${formatShortDate(date)}`;

  // A quiet day (or one where a refund outweighed purchases) has nothing to link to.
  if (!(total > 0)) {
    return `<span class="calendar-day${todayClass}" style="${style}" title="${escapeHtml(`${shortName} · no spending`)}" aria-hidden="true"></span>`;
  }

  const tooltip = `${shortName} · ${formatMoney(total)} · ${countOf(count, 'purchase')}`; // "Fri, Oct 16 · $42.10 · 3 purchases"
  const spokenLabel = `${formatLongDate(date)}: ${formatMoney(total)}, ${countOf(count, 'purchase')}`;
  return `<a class="calendar-day${todayClass}" href="/activity?q=on:${escapeHtml(date)}" style="${style}"
    title="${escapeHtml(tooltip)}" aria-label="${escapeHtml(spokenLabel)}"></a>`;
}

/**
 * Every Monday-to-Sunday week that touches the range, as lists of seven dates:
 * [["2026-09-28", …, "2026-10-04"], …]. The first week starts on the Monday on or before `firstDate`.
 */
export function weeksCovering(firstDate, lastDate) {
  const weeks = [];
  let monday = addDays(firstDate, -weekdayIndex(firstDate));
  while (monday <= lastDate) {
    const week = [];
    for (let offset = 0; offset < 7; offset++) week.push(addDays(monday, offset));
    weeks.push(week);
    monday = addDays(monday, 7);
  }
  return weeks;
}

/**
 * The month name shown above a week column ("Oct"), or '' for no label. A week gets its month's name
 * when that month starts during it. The very first week is named too (it's where the calendar
 * starts), unless another month starts within the next two weeks, where the two labels would collide.
 */
export function monthLabelForWeek(weeks, weekIndex, firstDate, lastDate) {
  const isFirstOfMonthInRange = (date) => date.endsWith('-01') && date >= firstDate && date <= lastDate;

  const monthStart = weeks[weekIndex].find(isFirstOfMonthInRange);
  if (monthStart) return formatShortMonthName(monthStart.slice(0, 7));

  if (weekIndex === 0) {
    const nextLabelIsClose = weeks.slice(1, 3).some((week) => week.some(isFirstOfMonthInRange));
    return nextLabelIsClose ? '' : formatShortMonthName(firstDate.slice(0, 7));
  }
  return '';
}

/**
 * The spending that counts as "darkest" on the calendar: the day that 95% of spending days sit at
 * or below. Quiet days are left out, so a month with many of them doesn't make every purchase look big.
 */
function busyDayTotal(days) {
  const spendingDays = days.map((day) => day.total).filter((total) => total > 0).sort((a, b) => a - b);
  if (!spendingDays.length) return 0;
  const index = Math.floor((spendingDays.length - 1) * CALENDAR_SCALE_PERCENTILE);
  return spendingDays[index];
}
