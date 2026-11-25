// Answers for how money, dates and times are written. Checked by FormatAnswersTest.kt.

import { FROZEN_TODAY, importWebModule, save } from '../lib.mjs';

export default async function exportFormat() {
  const format = await importWebModule('core/format.js');

  const amounts = [0, 0.004, -0.004, 0.12, 5, 9.5, 12, -12, 250, 999.99, 1000, 1166.34, 1234.56, -1234.56, 9999, 10000, 27000, 123456.789];
  const days = ['2026-10-16', '2026-10-15', '2026-01-01', '2025-12-31', '2026-02-28'];
  const months = ['2026-10', '2026-01', '2025-12'];
  const times = ['00:05', '09:30', '12:00', '13:39', '23:59'];
  const merchants = ["Mama Z's", 'Amazon', 'campus burrito express', '7-Eleven', '', '!!!'];

  save('format.json', {
    // The day the website's clock was frozen on, so the test's "Today" and "Yesterday" line up with it.
    frozenToday: FROZEN_TODAY,
    money: amounts.map((amount) => ({
      amount,
      formatMoney: format.formatMoney(amount),
      formatSignedMoney: format.formatSignedMoney(amount),
      formatBalance: format.formatBalance(amount),
      formatCompactMoney: format.formatCompactMoney(amount),
      formatWholeDollars: format.formatWholeDollars(amount),
      splitMoney: format.splitMoney(amount),
    })),
    days: days.map((day) => ({
      day,
      formatDayHeading: format.formatDayHeading(day),
      formatShortDate: format.formatShortDate(day),
      formatDateWithYear: format.formatDateWithYear(day),
      formatLongDate: format.formatLongDate(day),
      formatDateRangeFromOct1: format.formatDateRange('2026-10-01', day > '2026-10-01' ? day : '2026-10-01'),
      formatDateRangeToOct16: format.formatDateRange(day < '2026-10-16' ? day : '2026-10-16', '2026-10-16'),
    })),
    months: months.map((month) => ({
      month,
      formatMonthAndYear: format.formatMonthAndYear(month),
      formatMonthName: format.formatMonthName(month),
      formatShortMonthName: format.formatShortMonthName(month),
    })),
    times: times.map((time) => ({ time, formatClockTime: format.formatClockTime(time) })),
    merchants: merchants.map((merchant) => ({ merchant, merchantInitials: format.merchantInitials(merchant) })),
  });
}
