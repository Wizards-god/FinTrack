// Formatting: how money, dates and times turn into the text you see on screen.
//
// A note on dates. The database stores plain calendar days like "2026-10-16" (Central time).
// We always build those as *local* dates. new Date("2026-10-16") would read the string as
// midnight UTC, and anyone west of London would see the previous day. Small thing, big confusion.

const DOLLARS = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' });
const WHOLE_DOLLARS = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', maximumFractionDigits: 0 });

// A real minus sign. It lines up with the digits; a hyphen looks a little lost next to them.
export const MINUS_SIGN = '−';

const ONE_DAY_MS = 24 * 60 * 60 * 1000;

/* -------------------------------------------------------------------------- */
/* Money                                                                      */
/* -------------------------------------------------------------------------- */

/** "$1,234.56". Floating-point dust like -0.004 shows as "$0.00" rather than "-$0.00". */
export function formatMoney(amount) {
  const isEffectivelyZero = Math.abs(amount) < 0.005;
  return DOLLARS.format(isEffectivelyZero ? 0 : amount);
}

/** "+$12.00" or "−$12.00", for amounts where the direction matters. Zero gets no sign. */
export function formatSignedMoney(amount) {
  let sign = '';
  if (amount > 0) sign = '+';
  if (amount < 0) sign = MINUS_SIGN;
  return sign + DOLLARS.format(Math.abs(amount));
}

/** A balance: like formatSignedMoney, but positive numbers don't need a "+". */
export function formatBalance(amount) {
  return formatSignedMoney(amount).replace('+', '');
}

/** Short labels for charts: "$0", "$250", "$1.2K", "$27K". Small odd amounts keep their cents ("$0.12"). */
export function formatCompactMoney(amount) {
  const sign = amount < 0 ? MINUS_SIGN : '';
  const size = Math.abs(amount);

  if (size >= 1000) {
    const needsOneDecimal = size < 10000 && size % 1000 !== 0;
    return `${sign}$${(size / 1000).toFixed(needsOneDecimal ? 1 : 0)}K`;
  }

  const hasCents = size > 0 && size < 10 && Math.round(size) !== size;
  if (hasCents) return sign + DOLLARS.format(size);

  return sign + WHOLE_DOLLARS.format(size);
}

/** 1166.34 → "$1,166". For forecasts and other estimates, where cents would claim a precision the number doesn't have. */
export function formatWholeDollars(amount) {
  return WHOLE_DOLLARS.format(amount);
}

/** Splits "$1,234.56" into { whole: "$1,234", cents: ".56" }, so the big hero number can show its cents smaller. */
export function splitMoney(amount) {
  const text = DOLLARS.format(Math.abs(amount));
  const decimalPointIndex = text.lastIndexOf('.');
  return {
    whole: (amount < 0 ? MINUS_SIGN : '') + text.slice(0, decimalPointIndex),
    cents: text.slice(decimalPointIndex),
  };
}

/* -------------------------------------------------------------------------- */
/* Calendar days ("2026-10-16")                                               */
/* -------------------------------------------------------------------------- */

/** "2026-10-16" → a local Date at midnight on that day. */
export function parseCalendarDate(isoDate) {
  const [year, month, day] = isoDate.split('-').map(Number);
  return new Date(year, month - 1, day);
}

/** A Date → "2026-10-16" (local calendar day). */
export function toIsoDate(date) {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

export function todayIsoDate() {
  return toIsoDate(new Date());
}

/**
 * addDays("2026-10-30", 3) → "2026-11-02". Negative counts go back in time.
 * It moves by calendar days, so a daylight-saving change can't skip or repeat a day.
 */
export function addDays(isoDate, count) {
  const date = parseCalendarDate(isoDate);
  date.setDate(date.getDate() + count);
  return toIsoDate(date);
}

/** Whole days from one calendar day to another: daysBetween("2026-10-01", "2026-10-16") → 15. Negative if `toDate` comes first. */
export function daysBetween(fromDate, toDate) {
  // Rounded, because a daylight-saving change makes one day 23 or 25 hours long.
  return Math.round((parseCalendarDate(toDate) - parseCalendarDate(fromDate)) / ONE_DAY_MS);
}

/* -------------------------------------------------------------------------- */
/* Months ("2026-10")                                                         */
/* -------------------------------------------------------------------------- */

function firstDayOfMonth(month) {
  const [year, monthNumber] = month.split('-').map(Number);
  return new Date(year, monthNumber - 1, 1);
}

/** "2026-10" → "October 2026" */
export function formatMonthAndYear(month) {
  return firstDayOfMonth(month).toLocaleDateString('en-US', { month: 'long', year: 'numeric' });
}

/** "2026-10" → "October" */
export function formatMonthName(month) {
  return firstDayOfMonth(month).toLocaleDateString('en-US', { month: 'long' });
}

/** "2026-10" → "Oct" */
export function formatShortMonthName(month) {
  return firstDayOfMonth(month).toLocaleDateString('en-US', { month: 'short' });
}

/** addMonths("2026-10", -1) → "2026-09". Handles year boundaries. */
export function addMonths(month, count) {
  const [year, monthNumber] = month.split('-').map(Number);
  const shifted = new Date(year, monthNumber - 1 + count, 1);
  return `${shifted.getFullYear()}-${String(shifted.getMonth() + 1).padStart(2, '0')}`;
}

/** "2026-02" → "2026-02-28": the month's last calendar day. */
export function lastDayOfMonth(month) {
  return `${month}-${String(daysInMonth(month)).padStart(2, '0')}`;
}

export function daysInMonth(month) {
  const [year, monthNumber] = month.split('-').map(Number);
  return new Date(year, monthNumber, 0).getDate(); // day 0 of next month = last day of this one
}

/* -------------------------------------------------------------------------- */
/* Dates and times for display                                                */
/* -------------------------------------------------------------------------- */

/** Heading for a day in a list: "Today", "Yesterday", or "Fri, Oct 16". */
export function formatDayHeading(isoDate) {
  if (isoDate === todayIsoDate()) return 'Today';

  const yesterday = toIsoDate(new Date(Date.now() - 24 * 60 * 60 * 1000));
  if (isoDate === yesterday) return 'Yesterday';

  return parseCalendarDate(isoDate).toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric' });
}

/** "Oct 16" */
export function formatShortDate(isoDate) {
  return parseCalendarDate(isoDate).toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
}

/** "Oct 31, 2026" */
export function formatDateWithYear(isoDate) {
  return parseCalendarDate(isoDate).toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' });
}

/** "Sep 1 – Oct 15, 2026"; the year shows on both ends only when they differ ("Dec 1, 2025 – Jan 15, 2026"). */
export function formatDateRange(from, to) {
  if (from === to) return formatDateWithYear(from);
  const sameYear = from.slice(0, 4) === to.slice(0, 4);
  const start = sameYear ? formatShortDate(from) : formatDateWithYear(from);
  return `${start} – ${formatDateWithYear(to)}`;
}

/** "Friday, October 16, 2026" */
export function formatLongDate(isoDate) {
  return parseCalendarDate(isoDate).toLocaleDateString('en-US', { weekday: 'long', month: 'long', day: 'numeric', year: 'numeric' });
}

/** "13:39" → "1:39 pm" */
export function formatClockTime(time) {
  if (!time) return '';
  const [hours, minutes] = time.split(':').map(Number);
  const hourOnTwelveHourClock = ((hours + 11) % 12) + 1;
  return `${hourOnTwelveHourClock}:${String(minutes).padStart(2, '0')} ${hours < 12 ? 'am' : 'pm'}`;
}

/**
 * A moment for "as of" labels. A bare day ("2026-10-16") becomes "Oct 16";
 * a full timestamp becomes "Oct 15, 10:08 PM" in this device's timezone.
 */
export function formatTimestamp(value) {
  if (!value) return '';
  const isBareDay = value.length <= 10;
  if (isBareDay) {
    return new Date(`${value}T12:00:00`).toLocaleString('en-US', { month: 'short', day: 'numeric' });
  }
  return new Date(value).toLocaleString('en-US', { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' });
}

/** "just now", "12 min ago", "3 h ago", "yesterday", "5 days ago". */
export function formatTimeAgo(timestamp) {
  if (!timestamp) return 'never';

  const secondsAgo = (Date.now() - new Date(timestamp).getTime()) / 1000;
  if (secondsAgo < 90) return 'just now';
  if (secondsAgo < 3600) return `${Math.round(secondsAgo / 60)} min ago`;
  if (secondsAgo < 86400) return `${Math.round(secondsAgo / 3600)} h ago`;

  const daysAgo = Math.round(secondsAgo / 86400);
  return daysAgo === 1 ? 'yesterday' : `${daysAgo} days ago`;
}

/* -------------------------------------------------------------------------- */
/* Words                                                                      */
/* -------------------------------------------------------------------------- */

/** "Mama Z's" → "MZ". The little round badge at the start of every transaction row. */
export function merchantInitials(merchantName) {
  const words = String(merchantName).replace(/[^A-Za-z0-9 ]/g, ' ').trim().split(/\s+/);
  const letters = words.slice(0, 2).map((word) => word[0]).join('');
  return (letters || '•').toUpperCase();
}

/** pluralWord(1, "day") → "day", pluralWord(3, "day") → "days" */
export function pluralWord(count, singular) {
  return count === 1 ? singular : `${singular}s`;
}

/** formatOrdinal(1) → "1st", formatOrdinal(22) → "22nd", formatOrdinal(11) → "11th" */
export function formatOrdinal(number) {
  const lastTwoDigits = number % 100;
  if (lastTwoDigits >= 11 && lastTwoDigits <= 13) return `${number}th`; // eleventh, twelfth, thirteenth
  const suffix = { 1: 'st', 2: 'nd', 3: 'rd' }[number % 10] || 'th';
  return `${number}${suffix}`;
}

/** countOf(3, "purchase") → "3 purchases" */
export function countOf(count, singular) {
  return `${count} ${pluralWord(count, singular)}`;
}
