// No-spend streaks (/streaks?cat=Dining%20Out): how many days in a row you have gone without a purchase,
// your best run, how this month compares with last month, and a calendar of the past year.
// A row of chips switches between "Any spending" and one category at a time.
//
// Two small pieces live here as well because they show the same numbers:
//   streakStripHtml          the slim card on Overview
//   streaksInsightCardHtml   the card on Insights
//
// The numbers come from finance/streaks.js, which is careful about days the app can't know about yet
// (see the top of that file). This page says so in plain words rather than hiding it.
// The styles are in the "no-spend streaks" section of app.css.

import { escapeHtml } from '../core/dom.js';
import { addMonths, countOf, daysBetween, daysInMonth, formatDateWithYear, formatMonthName, formatShortDate } from '../core/format.js';
import { groupColor } from '../finance/kinds.js';
import { categoryStreaks, lastStreakDayIn, streakHistory } from '../finance/streaks.js';
import { referenceDate } from '../finance/spending.js';
import { ICONS } from '../icons.js';
import { busiestSpendingTotal, streakCalendarHtml, streakDayClasses } from '../ui/charts/streak-calendar.js';

// "2 more days beats your best" is only said when that many days or fewer would do it. Further away
// than this, the page just states the best streak.
const NUDGE_WITHIN_DAYS = 3;

// The strip on Overview shows this many of the latest days as tiny squares.
const STRIP_DAYS = 14;

const ANY_SPENDING = 'Any spending';

/* -------------------------------------------------------------------------- */
/* The page                                                                   */
/* -------------------------------------------------------------------------- */

export function streaksPage({ database, params }) {
  const today = referenceDate(database);
  const chosenCategory = params?.get('cat') || '';
  const baseHistory = streakHistory(database, { today });

  if (!baseHistory.days.length) {
    const html = `
  <a class="back-link" href="/insights">← Insights</a>
  <section class="card"><div class="empty"><b>No history yet</b>Streaks start once there are some transactions to count days from.</div></section>`;
    return { title: 'No-spend streaks', subtitle: 'Nothing to count yet', html };
  }

  const rows = categoryStreaks(database, { today });
  const chipsHtml = categoryChipsHtml(rows, chosenCategory);
  const knownThroughText = `Counted through ${formatShortDate(baseHistory.knownThrough)}`;

  // A category that isn't in the list (an old link, or one with too few purchases) shows an empty state.
  if (chosenCategory && !rows.some((row) => row.category === chosenCategory)) {
    const html = `
  <a class="back-link" href="/insights">← Insights</a>
  ${chipsHtml}
  <section class="card"><div class="empty"><b>No streak for this category</b>There aren’t enough purchases in “${escapeHtml(chosenCategory)}” to count streaks. Pick another one above.</div></section>`;
    return { title: 'No-spend streaks', subtitle: escapeHtml(knownThroughText), html };
  }

  const history = chosenCategory ? streakHistory(database, { today, category: chosenCategory }) : baseHistory;

  const html = `
  <a class="back-link" href="/insights">← Insights</a>
  ${chipsHtml}
  <div class="grid">
    ${heroHtml(history, chosenCategory)}
    <div class="stats span-6">
      ${bestTile(history, today)}
      ${thisMonthTile(history, today)}
      ${lastSpentTile(history, today)}
    </div>

    <section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">The past year</h2><p class="card-sub">${escapeHtml(calendarSubtitle(chosenCategory))}</p></div></div>
      ${streakCalendarHtml(history, { today })}
      <p class="small-print streak-day-counts">${escapeHtml(dayCountsText(history))}</p>
    </section>

    ${categoriesCard(rows, chosenCategory)}

    <p class="small-print span-12 streak-notes">${notesHtml(history)}</p>
  </div>`;

  // A long calendar scrolls sideways on a phone. Start it at the newest weeks, which are the interesting ones.
  const mount = (page) => {
    const calendar = page.querySelector('.calendar-scroll');
    if (calendar) calendar.scrollLeft = calendar.scrollWidth;
  };

  return { title: 'No-spend streaks', subtitle: escapeHtml(knownThroughText), html, mount };
}

/* -------------------------------------------------------------------------- */
/* Chips                                                                      */
/* -------------------------------------------------------------------------- */

/** "Any spending" and one chip per category. They are plain links; the chosen one is marked as the current page. */
function categoryChipsHtml(rows, chosenCategory) {
  const chip = (label, href, isChosen) =>
    `<a class="chip" href="${escapeHtml(href)}"${isChosen ? ' aria-current="page"' : ''}>${escapeHtml(label)}</a>`;

  const chips = [chip(ANY_SPENDING, '/streaks', !chosenCategory)];
  for (const row of rows) chips.push(chip(row.category, categoryHref(row.category), row.category === chosenCategory));
  return `<nav class="chips streak-chips" aria-label="Streak for">${chips.join('')}</nav>`;
}

/** categoryHref('Dining Out') → "/streaks?cat=Dining%20Out" */
function categoryHref(category) {
  return `/streaks?cat=${encodeURIComponent(category)}`;
}

/* -------------------------------------------------------------------------- */
/* The hero and the tiles                                                     */
/* -------------------------------------------------------------------------- */

/** The big number: the streak you are on, with a nudge underneath when you are close to your best. */
function heroHtml(history, category) {
  const label = category ? `Current streak without ${category}` : 'Current no-spend streak';
  return `<section class="card hero span-6" aria-label="Current streak">
      <div>
        <div class="hero-label streak-hero-label">${ICONS.flame}${escapeHtml(label)}</div>
        <div class="hero-value">${escapeHtml(countOf(history.current.length, 'day'))}</div>
      </div>
      <div class="hero-meta"><span>${escapeHtml(nudgeText(history))}</span></div>
    </section>`;
}

/**
 * One sentence under the big number.
 *   no streak:                     "Last spent on Oct 16. Your best is 3 days."
 *   2 days behind your best:       "2 more days beats your best"
 *   the best run you have had:     "This is your best yet"
 */
function nudgeText(history) {
  const current = history.current.length;
  const best = history.best.length;

  if (current === 0) {
    const lastSpent = history.lastSpentDate ? `Last spent on ${formatShortDate(history.lastSpentDate)}.` : '';
    const bestWords = best > 0 ? `Your best is ${countOf(best, 'day')}.` : 'A finished day with no purchases starts a streak.';
    return [lastSpent, bestWords].filter(Boolean).join(' ');
  }

  if (current >= best && current > 1) return 'This is your best yet';

  const daysToBeatBest = best - current + 1;
  if (daysToBeatBest <= NUDGE_WITHIN_DAYS) return `${daysToBeatBest} more ${daysToBeatBest === 1 ? 'day' : 'days'} beats your best`;
  return `Your best is ${countOf(best, 'day')}`;
}

/** A small figure card: label, number, note. `value` and `note` are HTML. */
function statTile(label, value, note, extraClass = '') {
  return `<section class="card stat${extraClass}">
        <div class="stat-label">${label}</div>
        <div class="stat-value">${value}</div>
        <div class="stat-note">${note}</div>
      </section>`;
}

/** "7 days" with "Aug 2 – Aug 8" underneath. */
function bestTile(history, today) {
  if (!history.best.length) return statTile('Best streak', '—', 'No streak yet');
  return statTile('Best streak', escapeHtml(countOf(history.best.length, 'day')), escapeHtml(dateSpanText(history.best.from, history.best.to, today)));
}

/**
 * "4 days" this month, with last month at the same point underneath ("6 days by Sep 12 last month").
 * The same point is the last day the app can count, which may be before today. When none of this month
 * is known yet, the tile says so rather than claiming 0 days.
 */
function thisMonthTile(history, today) {
  const monthName = formatMonthName(today.slice(0, 7));
  const label = `No-spend days in ${escapeHtml(monthName)}`;

  if (!history.monthCountedThrough) return statTile(label, '—', 'No finished days to count yet');
  const value = escapeHtml(countOf(history.noSpendThisMonth, 'day'));

  if (history.noSpendLastMonthSamePoint === null) return statTile(label, value, 'Last month isn’t in your history');
  const samePoint = sameDayLastMonth(history.monthCountedThrough);
  return statTile(label, value, `${escapeHtml(countOf(history.noSpendLastMonthSamePoint, 'day'))} by ${escapeHtml(formatShortDate(samePoint))} last month`);
}

/** The same day number a month earlier, cut at that month's last day: sameDayLastMonth('2026-03-31') → '2026-02-28'. */
function sameDayLastMonth(date) {
  const lastMonth = addMonths(date.slice(0, 7), -1);
  const day = Math.min(Number(date.slice(8, 10)), daysInMonth(lastMonth));
  return `${lastMonth}-${String(day).padStart(2, '0')}`;
}

/** "Oct 12" with "4 days ago" underneath. */
function lastSpentTile(history, today) {
  if (!history.lastSpentDate) return statTile('Last spent', '—', 'No purchases yet', ' streak-stat-wide');
  return statTile('Last spent', escapeHtml(formatShortDate(history.lastSpentDate)), escapeHtml(daysAgoText(history.lastSpentDate, today)), ' streak-stat-wide');
}

/** "Today", "Yesterday", "4 days ago". */
function daysAgoText(date, today) {
  const days = daysBetween(date, today);
  if (days <= 0) return 'Today';
  if (days === 1) return 'Yesterday';
  return `${days} days ago`;
}

/** "Aug 2 – Aug 8", "Aug 2" for a single day. A year is added when a date isn't in this year. */
function dateSpanText(from, to, today) {
  const withYear = (date) => (date.slice(0, 4) === today.slice(0, 4) ? formatShortDate(date) : `${formatShortDate(date)}, ${date.slice(0, 4)}`);
  return from === to ? withYear(from) : `${withYear(from)} – ${withYear(to)}`;
}

/* -------------------------------------------------------------------------- */
/* Calendar card extras                                                       */
/* -------------------------------------------------------------------------- */

function calendarSubtitle(category) {
  return category ? `Days with no ${category} purchases glow green` : 'Days with no purchases glow green';
}

/** The calendar's colors written out as numbers: "31 no-spend days, 4 bills-only days, 68 spent days, 15 not known." */
function dayCountsText(history) {
  const counts = { spent: 0, 'no-spend': 0, 'bills-only': 0, unknown: 0 };
  for (const day of history.days) counts[day.status]++;
  const parts = [countOf(counts['no-spend'], 'no-spend day')];
  if (counts['bills-only']) parts.push(countOf(counts['bills-only'], 'bills-only day'));
  parts.push(`${countOf(counts.spent, 'day')} with a purchase`, `${counts.unknown} not known`);
  // The counts cover all of history, so a first day in an earlier year needs its year to be understood.
  const firstDay = history.days[0].date;
  const lastDay = history.days[history.days.length - 1].date;
  const firstDayText = firstDay.slice(0, 4) < lastDay.slice(0, 4) ? formatDateWithYear(firstDay) : formatShortDate(firstDay);
  return `Since ${firstDayText}: ${parts.join(', ')}.`;
}

/* -------------------------------------------------------------------------- */
/* Categories                                                                 */
/* -------------------------------------------------------------------------- */

/** One row per category: its name, when you last spent there and its best run, and the streak you're on. */
function categoriesCard(rows, chosenCategory) {
  if (!rows.length) return '';
  const rowsHtml = rows.map((row) => {
    const lastOn = row.lastSpentDate ? `Last on ${formatShortDate(row.lastSpentDate)}` : 'No purchases yet';
    const current = row.current.length;
    const isChosen = row.category === chosenCategory;
    return `<a class="streak-category-row" href="${escapeHtml(categoryHref(row.category))}"${isChosen ? ' aria-current="page"' : ''}>
        <span class="streak-category-dot" style="background:${groupColor(row.group)}" aria-hidden="true"></span>
        <span class="streak-category-main">
          <span class="streak-category-name">${escapeHtml(row.category)}</span>
          <span class="streak-category-meta">${escapeHtml(lastOn)} · best ${escapeHtml(countOf(row.best.length, 'day'))}</span>
        </span>
        <span class="streak-category-current">${escapeHtml(countOf(current, 'day'))}</span>
      </a>`;
  }).join('');

  return `<section class="card span-12">
      <div class="card-head"><div><h2 class="card-title">By category</h2><p class="card-sub">Days since you last spent in each one, longest streak first</p></div></div>
      <div class="list">${rowsHtml}</div>
    </section>`;
}

/* -------------------------------------------------------------------------- */
/* Notes                                                                      */
/* -------------------------------------------------------------------------- */

/** What counts, and, when the card is what limits the count, where the screenshots stop. */
function notesHtml(history) {
  const whatCounts = 'A no-spend day is a finished day with no purchases. Refunds, transfers, tuition and bills that charge on their own don’t break a streak.';
  const unknownDays = 'A day the app can’t be sure about, such as today, is shown hatched and isn’t counted either way.';
  const cardNote = history.limitedBy === 'card'
    ? ` Counted through ${formatShortDate(history.knownThrough)}, where your card screenshots stop. Upload newer ones and this catches up.`
    : '';
  return escapeHtml(`${whatCounts} ${unknownDays}${cardNote}`);
}

/* -------------------------------------------------------------------------- */
/* The strip on Overview                                                      */
/* -------------------------------------------------------------------------- */

/**
 * A slim clickable card for Overview: the flame, the streak you're on (or the last no-spend day), your best,
 * and the last 14 days as tiny squares. It holds no dollar amounts. An empty string when there's no history.
 */
export function streakStripHtml(database, today) {
  const history = streakHistory(database, { today });
  if (!history.days.length) return '';

  const current = history.current.length;
  let title = 'No streak right now';
  let underTitle = '';
  if (current > 0) {
    title = `${current}-day no-spend streak`;
  } else {
    const lastDay = lastStreakDayIn(history);
    underTitle = `<div class="small-print">${escapeHtml(lastDay ? `Your last no-spend day was ${formatShortDate(lastDay)}` : 'No no-spend days yet')}</div>`;
  }

  const finePrint = [];
  if (history.best.length > 0) finePrint.push(`Best ${history.best.length}`);
  // Say nothing about this month while none of it is known yet.
  if (history.monthCountedThrough) {
    const monthName = formatMonthName(today.slice(0, 7));
    finePrint.push(`${countOf(history.noSpendThisMonth, 'no-spend day')} in ${monthName}`);
  }

  const scaleMax = busiestSpendingTotal(history.days);
  const dots = history.days.slice(-STRIP_DAYS).map((day) => `<i class="streak-dot ${streakDayClasses(day, scaleMax)}"></i>`).join('');

  return `<a class="card span-5 streak-strip" href="/streaks">
      <div class="streak-strip-head">
        <span class="streak-strip-icon">${ICONS.flame}</span>
        <div><div class="streak-strip-title">${escapeHtml(title)}</div>${underTitle}</div>
      </div>
      <div class="streak-strip-days" aria-hidden="true">${dots}</div>
      <div class="small-print">${escapeHtml(finePrint.join(' · '))}</div>
    </a>`;
}

/* -------------------------------------------------------------------------- */
/* The card on Insights                                                       */
/* -------------------------------------------------------------------------- */

/**
 * "a" or "an" for the number that follows it, by how the number is said: an 8-day, an 11-day, an 18-day,
 * an 80-day to an 89-day (and an 800-day to an 899-day), but a 3-day.
 */
function aOrAn(number) {
  const soundsLikeVowel = number === 8 || number === 11 || number === 18 || (number >= 80 && number <= 89) || (number >= 800 && number <= 899);
  return soundsLikeVowel ? 'an' : 'a';
}

/** A short card for Insights: one sentence about the streak and a link to the full page. An empty string when there's no history. */
export function streaksInsightCardHtml(database, today) {
  const history = streakHistory(database, { today });
  if (!history.days.length) return '';

  const current = history.current.length;
  const best = history.best.length;
  let sentence;
  if (current > 0) {
    sentence = `You’re on ${aOrAn(current)} ${current}-day no-spend streak${best > current ? `, and your best is ${countOf(best, 'day')}` : ', your best yet'}.`;
  } else if (lastStreakDayIn(history)) {
    sentence = `No streak right now: your last no-spend day was ${formatShortDate(lastStreakDayIn(history))}, and your best run is ${countOf(best, 'day')}.`;
  } else {
    sentence = 'No no-spend days yet. Each finished day without a purchase starts a streak.';
  }

  // Say nothing about this month while none of it is known yet.
  const monthName = formatMonthName(today.slice(0, 7));
  const monthNote = history.monthCountedThrough ? `${countOf(history.noSpendThisMonth, 'no-spend day')} so far in ${monthName}.` : '';

  return `<section class="card span-6">
      <div class="card-head">
        <div><h2 class="card-title">No-spend streaks</h2><p class="card-sub">Days in a row without a purchase</p></div>
        <a class="card-link" href="/streaks">Calendar →</a>
      </div>
      <p class="insight-lead">${escapeHtml(sentence)}</p>
      ${monthNote ? `<p class="small-print insight-note">${escapeHtml(monthNote)}</p>` : ''}
    </section>`;
}
