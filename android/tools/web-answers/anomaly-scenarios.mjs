// The databases the anomalies, digest and dismissals sections run the website's code on: the demo, the
// patterns/budgets datasets, the recurring scenarios, and small made-up histories built here to reach each
// branch of the unusual-activity rules (a purchase far above the merchant's usual, doubled charges with
// and without times, a category running high, a bill hidden from the check, ids that sort tricky...).
//
// This is a helper, not a section (it lives next to lib.mjs, not in sections/). Each section saves the
// input of every database ({ meta, txns }) with its answers, so the Kotlin tests can build the same one.
// Everything here is deterministic.

import { importWebModule, loadDemoDatabase } from './lib.mjs';
import { loadDatasets } from './finance-scenarios.mjs';
import { DEFAULT_TODAY, madeUpDatabase, madeUpInput, oneTimePurchase, purchase, refund, otherTransaction } from './made-up-databases.mjs';
import { SCENARIOS, shiftDays } from './recurring-scenarios.mjs';

export { shiftDays };

/* -------------------------------------------------------------------------- */
/* Small helpers for writing histories                                        */
/* -------------------------------------------------------------------------- */

/** Hands out ids "<prefix>-001", "<prefix>-002"... */
function idMaker(prefix) {
  let next = 1;
  return () => `${prefix}-${String(next++).padStart(3, '0')}`;
}

/** Purchases of one merchant, one every `gapDays` days from `firstDate`, with the amounts given. */
function history(txns, nextId, merchant, firstDate, gapDays, amounts, category = 'Dining Out', extra = {}) {
  amounts.forEach((amount, index) => txns.push(purchase(nextId(), shiftDays(firstDate, index * gapDays), merchant, amount, category, extra)));
}

/** "2026-07" + day 5 → "2026-07-05" */
const dayOf = (month, day) => `${month}-${String(day).padStart(2, '0')}`;

/** One month's purchases in a category: [[day, amount, merchant], ...]. */
function monthSpending(txns, nextId, month, category, entries) {
  for (const [day, amount, merchant] of entries) txns.push(purchase(nextId(), dayOf(month, day), merchant, amount, category));
}

/* -------------------------------------------------------------------------- */
/* The made-up histories                                                      */
/* -------------------------------------------------------------------------- */

/** Each is { name, txns, todays }: `todays` are the days the answers are worked out for. */
function madeUpHistories() {
  const histories = [];
  const add = (name, txns, todays) => histories.push({ name, txns, todays });

  /* ---- Unusually large, against the merchant's own history ---- */
  {
    const txns = [];
    const nextId = idMaker('lg');
    history(txns, nextId, 'Burger Barn', '2026-09-01', 3, [10, 12, 11, 9]);
    txns.push(purchase(nextId(), '2026-10-10', 'Burger Barn', 36)); // median of the others is 10.50: 3.4x
    txns.push(purchase(nextId(), '2026-09-14', 'Burger Barn', 500, 'Dining Out', { status: 'reversed' })); // cancelled: not history
    txns.push(refund(nextId(), '2026-09-15', 'Burger Barn', 100)); // a refund is not history either
    history(txns, nextId, 'Edge Eatery', '2026-09-01', 3, [10, 10, 10]);
    txns.push(purchase(nextId(), '2026-10-11', 'Edge Eatery', 30)); // exactly 3 times the usual: flagged
    history(txns, nextId, 'Almost Eatery', '2026-09-01', 3, [10, 10, 10]);
    txns.push(purchase(nextId(), '2026-10-11', 'Almost Eatery', 29.99)); // a cent short: not flagged
    history(txns, nextId, 'Tiny Treats', '2026-09-01', 3, [2, 2, 2]);
    txns.push(purchase(nextId(), '2026-10-12', 'Tiny Treats', 24.99)); // under $25: never flagged
    txns.push(purchase(nextId(), '2026-10-13', 'Tiny Treats', 25)); // exactly $25: 12.5 times, "13x"
    history(txns, nextId, 'Half Times', '2026-09-01', 3, [20, 20, 20]);
    txns.push(purchase(nextId(), '2026-10-12', 'Half Times', 70)); // 3.5 times rounds up to "4x"
    history(txns, nextId, 'Even Eats', '2026-08-01', 5, [10, 20, 30, 40]); // median of four is 25
    txns.push(purchase(nextId(), '2026-10-09', 'Even Eats', 76));
    history(txns, nextId, 'Rare Place', '2026-09-01', 3, [15, 15], 'Travel'); // only two others: no usual yet
    txns.push(purchase(nextId(), '2026-10-09', 'Rare Place', 200, 'Travel'));
    history(txns, nextId, 'Old Splurge', '2026-06-01', 10, [10, 10, 10]);
    txns.push(purchase(nextId(), '2026-07-01', 'Old Splurge', 100)); // flagged, but older than the 60 day window
    history(txns, nextId, 'Splurger', '2026-09-01', 5, [10, 10, 10, 200]); // an earlier splurge doesn't hide the next
    txns.push(purchase(nextId(), '2026-10-14', 'Splurger', 40));
    txns.push(purchase(nextId(), '2026-10-15', '  splurger ', 31)); // the same merchant spelled differently: 3.1 times the usual 10
    add('large for the merchant', txns, ['2026-10-16', '2026-10-12', '2026-10-09', '2026-08-30', '2026-12-20']);
  }

  /* ---- Unusually large, against the category ---- */
  {
    const txns = [];
    const nextId = idMaker('cg');
    // Five other gift purchases at five places, so a new place is judged against the category.
    ['Card Corner', 'Ribbon Row', 'Toy Tree', 'Flower Fair', 'Gift Gallery'].forEach((merchant, index) => {
      txns.push(purchase(nextId(), shiftDays('2026-08-10', index * 6), merchant, 20, 'Gifts'));
    });
    txns.push(purchase(nextId(), '2026-10-08', 'New Gift Shop', 90, 'Gifts')); // 4.5 times the category's 20
    // Only four others in Education: not enough to judge a new merchant.
    ['Book Nook', 'Pen Palace', 'Quiz Quarter', 'Study Stop'].forEach((merchant, index) => {
      txns.push(purchase(nextId(), shiftDays('2026-08-10', index * 6), merchant, 20, 'Education'));
    });
    txns.push(purchase(nextId(), '2026-10-08', 'New Class Co', 100, 'Education'));
    // A regular bill that looks large against its category is covered by the recurring list instead.
    ['Mug Mart', 'Pin Place', 'Cord Cart', 'Lamp Lot', 'Fan Fort'].forEach((merchant, index) => {
      txns.push(purchase(nextId(), shiftDays('2026-08-12', index * 7), merchant, 5, 'Bills & Subscriptions'));
    });
    ['2026-08-05', '2026-09-05', '2026-10-05'].forEach((date) => txns.push(purchase(nextId(), date, 'Cloud Vault', 30, 'Bills & Subscriptions')));
    add('large for the category', txns, ['2026-10-16', '2026-10-08', '2026-10-05', '2026-11-20', '2026-09-06']);
  }

  /* ---- Possible duplicates ---- */
  {
    const txns = [];
    const nextId = idMaker('dp');
    const pair = (merchant, firstDate, firstTime, secondDate, secondTime, dollars, category = 'Dining Out') => {
      txns.push(purchase(nextId(), firstDate, merchant, dollars, category, firstTime ? { time: firstTime } : {}));
      txns.push(purchase(nextId(), secondDate, merchant, dollars, category, secondTime ? { time: secondTime } : {}));
    };
    pair('Pizza Palace', '2026-10-10', '19:02', '2026-10-10', '19:04', 18.4); // 2 minutes apart
    pair('Same Minute Cafe', '2026-10-11', '12:00', '2026-10-11', '12:00', 12); // at the same minute
    pair('One Minute Cafe', '2026-10-11', '08:30', '2026-10-11', '08:31', 9.5); // "1 minute apart"
    pair('Fifty Nine Cafe', '2026-10-11', '08:00', '2026-10-11', '08:59', 9.5); // 59 minutes
    pair('Hour Hut', '2026-10-12', '10:00', '2026-10-12', '11:30', 22); // 90 minutes: "2 hours"
    pair('Hour One', '2026-10-12', '10:00', '2026-10-12', '11:29', 23); // 89 minutes: "1 hour"
    pair('Hour Three', '2026-10-12', '10:00', '2026-10-12', '12:30', 24); // 150 minutes: "3 hours"
    pair('Day Spa', '2026-10-12', '13:40', '2026-10-12', '09:10', 60, 'Personal Care'); // listed out of order, 4.5 hours: "5 hours"
    pair('Midnight Diner', '2026-10-13', '00:00', '2026-10-13', '23:59', 14); // 1439 minutes: "24 hours"
    pair('Only One Time Cafe', '2026-10-13', '10:00', '2026-10-13', '', 7); // one has no time: no time text
    pair('No Time Cafe', '2026-10-13', '', '2026-10-13', '', 7.25); // neither has one
    pair('Two Day Deli', '2026-10-01', '', '2026-10-03', '', 11); // two days apart
    pair('Three Day Deli', '2026-10-01', '', '2026-10-04', '', 11); // exactly 3 days: still reported
    pair('Four Day Deli', '2026-10-01', '', '2026-10-05', '', 11); // 4 days: not reported
    pair('Bus Fare', '2026-10-06', '', '2026-10-06', '', 4.99); // under $5: not reported
    pair('Five Dollar Shop', '2026-10-06', '', '2026-10-06', '', 5); // exactly $5: reported
    pair('Year Edge Shop', '2026-09-29', '', '2026-09-30', '', 33); // before the shorter windows
    // Three identical charges in a row: each neighbouring pair is reported.
    ['2026-10-14', '2026-10-15', '2026-10-16'].forEach((date) => txns.push(purchase(nextId(), date, 'Triple Taco', 8.75)));
    // A price paid every few days is just the price: more than 3 other times and a median gap of a week or less.
    ['2026-09-10', '2026-09-14', '2026-09-18', '2026-09-22', '2026-09-26', '2026-10-01', '2026-10-02'].forEach((date) => txns.push(purchase(nextId(), date, 'Laundry Card', 6, 'Personal Care')));
    // Exactly three other times (four in all) at a 7 day median gap: routine. Same thing but 8 days: reported.
    ['2026-09-01', '2026-09-08', '2026-09-15', '2026-09-16'].forEach((date) => txns.push(purchase(nextId(), date, 'Seven Day Salon', 15, 'Personal Care')));
    ['2026-09-01', '2026-09-09', '2026-09-17', '2026-09-18'].forEach((date) => txns.push(purchase(nextId(), date, 'Eight Day Salon', 15, 'Personal Care')));
    // Only two other times: not routine even though close together.
    ['2026-09-20', '2026-09-21', '2026-09-22'].forEach((date) => txns.push(purchase(nextId(), date, 'Three Times Tea', 6.5)));
    // A monthly price charged again two days later is still a double charge.
    ['2026-07-02', '2026-08-02', '2026-09-02', '2026-10-02', '2026-10-04'].forEach((date) => txns.push(purchase(nextId(), date, 'Monthly Stream', 14.99, 'Entertainment')));
    // Returned and bought again at the same price: the refund is linked to the first purchase.
    txns.push(purchase('dp-return-1', '2026-10-05', 'Return Shop', 40, 'Shopping'));
    txns.push(refund('dp-return-refund', '2026-10-05', 'Return Shop', 40, 'Shopping', { pair: 'dp-return-1' }));
    txns.push(purchase('dp-return-2', '2026-10-06', 'Return Shop', 40, 'Shopping'));
    // Two transactions the sync linked to each other (one points at the other) are not doubles of each other.
    txns.push(purchase('dp-link-a', '2026-10-07', 'Linked Shop', 21, 'Shopping', { pair: 'dp-link-b' }));
    txns.push(purchase('dp-link-b', '2026-10-07', 'Linked Shop', 21, 'Shopping'));
    txns.push(purchase('dp-link-c', '2026-10-08', 'Linked Shop Too', 21, 'Shopping'));
    txns.push(purchase('dp-link-d', '2026-10-08', 'Linked Shop Too', 21, 'Shopping', { pair: 'dp-link-c' }));
    // A cancelled charge is not a purchase, so it cannot double one.
    txns.push(purchase(nextId(), '2026-10-09', 'Cancelled Cafe', 19));
    txns.push(purchase(nextId(), '2026-10-09', 'Cancelled Cafe', 19, 'Dining Out', { status: 'reversed' }));
    // The same place written two ways is one merchant; the second charge's spelling is the one shown.
    txns.push(purchase(nextId(), '2026-10-13', 'Cafe Zed', 13.3));
    txns.push(purchase(nextId(), '2026-10-14', ' CAFE ZED ', 13.3));
    // Ids that are not in order: the id in the item puts the lower one first.
    txns.push(purchase('b2', '2026-10-15', 'Backwards Bar', 27));
    txns.push(purchase('a9', '2026-10-15', 'Backwards Bar', 27));
    // A split purchase counts only its spending parts, and two splits can match each other.
    const split = [{ kind: 'spend', cat: 'Groceries', amt: 30 }, { kind: 'spend', cat: 'Shopping', amt: 20 }];
    txns.push(purchase(nextId(), '2026-10-10', 'Big Store', 50, 'Groceries', { split }));
    txns.push(purchase(nextId(), '2026-10-11', 'Big Store', 50, 'Groceries', { split }));
    add('possible duplicates', txns, ['2026-10-16', '2026-10-15', '2026-10-13', '2026-10-10', '2026-10-06', '2026-11-30', '2026-10-31']);
  }

  /* ---- Same-day items that sort with localeCompare ---- */
  {
    const txns = [];
    const nextId = idMaker('hs');
    const bigIds = ['Zeta', 'alpha', 'Beta', 'beta', 't1', 't10', 't-2', 't_3', 'T4', 'A b', 'a-b', 't2', 'AB', 'ab'];
    bigIds.forEach((bigId, index) => {
      const merchant = `Place ${index}`;
      history(txns, nextId, merchant, '2026-09-01', 3, [10, 10, 10]);
      txns.push(purchase(bigId, '2026-10-10', merchant, 100));
    });
    // Two doubled charges the same day whose ids differ only where ':' meets a digit.
    txns.push(purchase('d1', '2026-10-10', 'Colon Cafe', 20));
    txns.push(purchase('d2', '2026-10-10', 'Colon Cafe', 20));
    txns.push(purchase('d10', '2026-10-10', 'Colon Cafe Ten', 20));
    txns.push(purchase('d11', '2026-10-10', 'Colon Cafe Ten', 20));
    add('ids that sort with localeCompare', txns, ['2026-10-16', '2026-10-10']);
  }

  /* ---- Categories running high ---- */
  {
    // Three complete months of ordinary spending, then a busy October.
    const txns = [];
    const nextId = idMaker('sg');
    for (const month of ['2026-07', '2026-08', '2026-09']) {
      txns.push(purchase(nextId(), dayOf(month, 1), 'Corner Shop', 5, 'Groceries'));
      monthSpending(txns, nextId, month, 'Entertainment', [[5, 20, 'Cinema One'], [12, 22, 'Game Hub'], [20, 18, 'Cinema One']]);
      monthSpending(txns, nextId, month, 'Dining Out', [[4, 30, 'Pasta Place'], [14, 31, 'Noodle Nook'], [24, 29, 'Soup Stop']]);
      monthSpending(txns, nextId, month, 'Groceries', [[8, 60, 'Fresh Mart'], [18, 58, 'Fresh Mart'], [26, 62, 'Fresh Mart']]);
      monthSpending(txns, nextId, month, 'Shopping', [[9, 40, 'Mall Mart']]);
    }
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[3, 20, 'Cinema One'], [9, 50, 'Game Hub'], [12, 85, 'Ticket Hub']]); // mostly Ticket Hub
    monthSpending(txns, nextId, '2026-10', 'Dining Out', [[2, 40, 'Pasta Place'], [6, 42, 'Noodle Nook'], [10, 41, 'Soup Stop'], [13, 39, 'Pasta Place']]); // no one big one
    monthSpending(txns, nextId, '2026-10', 'Groceries', [[14, 200, 'Bulk Barn']]); // all at Bulk Barn
    monthSpending(txns, nextId, '2026-10', 'Shopping', [[10, 45, 'Mall Mart']]); // within its usual
    add('a category running high', txns, [
      '2026-10-07', '2026-10-08', '2026-10-09', '2026-10-12', '2026-10-13', '2026-10-14', '2026-10-16', '2026-10-20', '2026-10-31', '2026-11-01', '2026-11-03', '2026-12-05',
    ]);
  }
  {
    // A regular bill in the category is left out of the check, and the message says so.
    const txns = [];
    const nextId = idMaker('sb');
    for (const month of ['2026-07', '2026-08', '2026-09', '2026-10']) {
      txns.push(purchase(nextId(), dayOf(month, 2), 'StreamBox', 15.99, 'Entertainment'));
    }
    for (const month of ['2026-07', '2026-08', '2026-09']) {
      monthSpending(txns, nextId, month, 'Entertainment', [[10, 15, 'Cinema One'], [22, 15, 'Cinema One']]);
    }
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[9, 60, 'Concert Co'], [12, 45, 'Arcade Alley']]);
    txns.push(purchase(nextId(), '2026-10-01', 'Corner Shop', 5, 'Groceries'));
    add('a regular bill in the category', txns, ['2026-10-16', '2026-10-10', '2026-10-09', '2026-10-31']);
  }
  {
    // One large purchase at a merchant with history is explained on its own; the rest of the category alone may not be high.
    const txns = [];
    const nextId = idMaker('se');
    for (const month of ['2026-07', '2026-08', '2026-09']) {
      txns.push(purchase(nextId(), dayOf(month, 1), 'Corner Shop', 5, 'Groceries'));
      monthSpending(txns, nextId, month, 'Entertainment', [[5, 15, 'Game Shop'], [12, 15, 'Game Shop'], [20, 15, 'Game Shop'], [25, 15, 'Game Shop']]);
    }
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[5, 15, 'Game Shop'], [10, 200, 'Game Shop']]);
    add('one big purchase explained once', txns, ['2026-10-16', '2026-10-10', '2026-10-31']);
  }
  {
    // Data that starts on the 15th of July: July is not a complete month and does not count.
    const txns = [];
    const nextId = idMaker('sp');
    for (const month of ['2026-07', '2026-08', '2026-09']) {
      monthSpending(txns, nextId, month, 'Entertainment', [[16, 20, 'Cinema One'], [20, 22, 'Game Hub'], [27, 18, 'Cinema One']]);
    }
    txns.push(purchase(nextId(), '2026-07-15', 'Corner Shop', 5, 'Groceries'));
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[9, 40, 'Game Hub'], [12, 70, 'Ticket Hub']]);
    add('data starts mid-month', txns, ['2026-10-16', '2026-10-12', '2026-10-31']);
  }
  {
    // Only September is complete (data starts in mid-August): one earlier month is not enough.
    const txns = [];
    const nextId = idMaker('so');
    txns.push(purchase(nextId(), '2026-08-15', 'Corner Shop', 5, 'Groceries'));
    monthSpending(txns, nextId, '2026-08', 'Entertainment', [[20, 20, 'Cinema One']]);
    monthSpending(txns, nextId, '2026-09', 'Entertainment', [[5, 20, 'Cinema One'], [12, 22, 'Game Hub']]);
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[9, 400, 'Game Hub']]);
    add('only one complete month', txns, ['2026-10-16', '2026-10-31']);
  }
  {
    // Refunds bigger than the purchases make a month count as $0, and a category needs two months with spending.
    const txns = [];
    const nextId = idMaker('sr');
    txns.push(purchase(nextId(), '2026-07-01', 'Corner Shop', 5, 'Groceries'));
    monthSpending(txns, nextId, '2026-07', 'Entertainment', [[5, 40, 'Cinema One']]);
    monthSpending(txns, nextId, '2026-08', 'Entertainment', [[5, 10, 'Cinema One']]);
    txns.push(refund(nextId(), '2026-08-10', 'Cinema One', 50, 'Entertainment'));
    monthSpending(txns, nextId, '2026-09', 'Entertainment', [[5, 45, 'Cinema One']]);
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[9, 75, 'Arcade A'], [11, 75, 'Arcade B']]);
    // A second category with spending in one earlier month only: never judged.
    monthSpending(txns, nextId, '2026-08', 'Clothing', [[5, 20, 'Fashion Fox']]);
    monthSpending(txns, nextId, '2026-10', 'Clothing', [[9, 300, 'Fashion Fox']]);
    // And one refunded in October more than bought: its total is below zero.
    monthSpending(txns, nextId, '2026-07', 'Gifts', [[6, 30, 'Gift Gallery']]);
    monthSpending(txns, nextId, '2026-08', 'Gifts', [[6, 30, 'Gift Gallery']]);
    txns.push(refund(nextId(), '2026-10-09', 'Gift Gallery', 80, 'Gifts'));
    add('refunds outweigh purchases', txns, ['2026-10-16', '2026-10-09', '2026-10-31']);
  }
  {
    // A year boundary: January judged against October to December.
    const txns = [];
    const nextId = idMaker('sy');
    for (const month of ['2026-10', '2026-11', '2026-12']) {
      txns.push(purchase(nextId(), dayOf(month, 1), 'Corner Shop', 5, 'Groceries'));
      monthSpending(txns, nextId, month, 'Entertainment', [[5, 20, 'Cinema One'], [12, 22, 'Game Hub'], [20, 18, 'Cinema One']]);
    }
    monthSpending(txns, nextId, '2027-01', 'Entertainment', [[9, 60, 'Game Hub'], [13, 80, 'Ticket Hub']]);
    add('across a year boundary', txns, ['2027-01-08', '2027-01-15', '2027-01-31', '2027-02-03', '2027-01-07', '2026-12-31']);
  }
  {
    // A long history: only the last six complete months make "usual".
    const txns = [];
    const nextId = idMaker('sl');
    const monthly = { '2026-01': 500, '2026-02': 10, '2026-03': 10, '2026-04': 10, '2026-05': 30, '2026-06': 30, '2026-07': 30, '2026-08': 30, '2026-09': 30 };
    txns.push(purchase(nextId(), '2026-01-01', 'Corner Shop', 5, 'Groceries'));
    for (const [month, total] of Object.entries(monthly)) {
      monthSpending(txns, nextId, month, 'Entertainment', [[7, total / 2, 'Cinema One'], [21, total / 2, 'Game Hub']]);
    }
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[9, 65, 'Arcade A'], [12, 65, 'Arcade B']]);
    add('a long history', txns, ['2026-10-16', '2026-10-12', '2026-10-31']);
  }
  {
    // A leap year: the 29th is the last day of February.
    const txns = [];
    const nextId = idMaker('sa');
    for (const month of ['2027-12', '2028-01']) {
      txns.push(purchase(nextId(), dayOf(month, 1), 'Corner Shop', 5, 'Groceries'));
      monthSpending(txns, nextId, month, 'Entertainment', [[5, 20, 'Cinema One'], [12, 22, 'Game Hub'], [20, 18, 'Cinema One']]);
    }
    monthSpending(txns, nextId, '2028-02', 'Entertainment', [[9, 60, 'Game Hub'], [20, 80, 'Ticket Hub']]);
    add('a leap year', txns, ['2028-02-29', '2028-02-28', '2028-02-08', '2028-02-07', '2028-03-01']);
  }

  /* ---- One-time purchases ---- */
  {
    // A big one-time purchase at a place you usually spend little is not "unusually large", and a regular
    // purchase is still judged against the regular history only (the $600 one-time one is no baseline).
    const txns = [];
    const nextId = idMaker('ot');
    history(txns, nextId, 'Burger Barn', '2026-09-01', 3, [10, 12, 11, 9]);
    txns.push(oneTimePurchase(nextId(), '2026-10-10', 'Burger Barn', 400, 'Dining Out'));
    txns.push(oneTimePurchase(nextId(), '2026-09-20', 'Burger Barn', 600, 'Dining Out'));
    txns.push(purchase(nextId(), '2026-10-12', 'Burger Barn', 36)); // 3.4x the regular median of 10.50: still flagged
    add('one-time: large purchases are not judged and not a baseline', txns, ['2026-10-12', '2026-10-16']);
  }
  {
    // A flight charged twice is still a possible duplicate, one-time or not.
    const txns = [];
    const nextId = idMaker('od');
    txns.push(oneTimePurchase(nextId(), '2026-10-10', 'SkyLine Airlines', 389, 'Travel', { time: '21:40' }));
    txns.push(oneTimePurchase(nextId(), '2026-10-11', 'SkyLine Airlines', 389, 'Travel', { time: '08:05' }));
    txns.push(oneTimePurchase(nextId(), '2026-10-02', 'Hotel Harbor', 220, 'Travel'));
    txns.push(oneTimePurchase(nextId(), '2026-10-02', 'Hotel Harbor', 220, 'Travel'));
    txns.push(refund(nextId(), '2026-10-04', 'Hotel Harbor', 220, 'One-time', { kind: 'one_off', was: 'Travel', pair: 'od-003' }));
    add('one-time: doubled charges are duplicates', txns, ['2026-10-11', '2026-10-16']);
  }
  {
    // A surge check ignores one-time purchases: a $900 one-time purchase in Entertainment does not make it run high.
    const txns = [];
    const nextId = idMaker('os');
    for (const month of ['2026-07', '2026-08', '2026-09']) {
      monthSpending(txns, nextId, month, 'Entertainment', [[5, 20, 'Cinema One'], [12, 22, 'Game Hub'], [20, 18, 'Cinema One']]);
    }
    monthSpending(txns, nextId, '2026-10', 'Entertainment', [[9, 20, 'Cinema One']]);
    txns.push(oneTimePurchase(nextId(), '2026-10-10', 'Concert Hall', 900, 'Entertainment'));
    add('one-time: does not make a category run high', txns, ['2026-10-12', '2026-10-16', '2026-10-20']);
  }

  /* ---- Nothing, and very little ---- */
  add('no transactions', [], ['2026-10-16']);
  add('one purchase', [purchase('one-1', '2026-10-16', 'Lunch Place', 12.5)], ['2026-10-16', '2026-10-20']);
  add('only money in and transfers', [
    otherTransaction('mi-1', '2026-10-01', 'Employer', 500, 'income', 'Paybacks'),
    otherTransaction('mi-2', '2026-10-05', 'Moved', -200, 'transfer', 'Transfer'),
  ], ['2026-10-16', '2026-10-05']);

  return histories;
}

/* -------------------------------------------------------------------------- */
/* Histories for the weekly digest                                            */
/* -------------------------------------------------------------------------- */

/**
 * Weekly spending: one purchase of (total − 5) and a $5 coffee in each 7 day block, the first block ending
 * on `today`. `totals` lists the blocks newest first. Each block's purchases fall on its 4th day.
 */
function weeklyHistory(prefix, today, totals) {
  const txns = [];
  const nextId = idMaker(prefix);
  totals.forEach((total, weeksBack) => {
    const blockStart = shiftDays(today, -6 - 7 * weeksBack);
    const date = shiftDays(blockStart, 3);
    txns.push(purchase(nextId(), date, `Shop ${weeksBack}`, total - 5, 'Shopping'));
    txns.push(purchase(nextId(), date, `Cafe ${weeksBack}`, 5, 'Coffee & Snacks'));
  });
  return txns;
}

function digestHistories() {
  const histories = [];
  const add = (name, txns, todays) => histories.push({ name, txns, todays });
  const today = '2026-10-16';
  const steady = [100, 100, 100, 100, 100, 100];

  const weekly = (name, newest, rest = steady.slice(1)) => {
    add(`weekly: ${name}`, weeklyHistory(`wk${histories.length}`, today, [newest, ...rest]), [today, shiftDays(today, -2), shiftDays(today, 3), shiftDays(today, 7)]);
  };
  weekly('about the same (102 against 100)', 102);
  weekly('exactly 5% more', 105);
  weekly('exactly 5% less', 95);
  weekly('just under 5% more', 104.5);
  weekly('12.5% more rounds to 13', 112.5);
  weekly('12.5% less rounds to 12', 87.5);
  weekly('40% less', 60);
  weekly('30% more', 130);
  weekly('99% more', 199);
  weekly('exactly twice', 200);
  weekly('two and a half times rounds to 3', 250);
  weekly('three times', 300);
  weekly('a very small week', 10);
  weekly('a usual week that varies', 140, [80, 120, 60, 200]);
  weekly('only two full earlier weeks', 150, [100, 100]);
  weekly('only one earlier week', 150, [100]);
  weekly('no earlier week', 150, []);

  // A history that holds only transfers before this week: the usual week is $0, so there is nothing to compare.
  add('weekly: usual week is zero', [
    otherTransaction('zw-1', '2026-08-01', 'Moved', -100, 'transfer', 'Transfer'),
    purchase('zw-2', '2026-10-14', 'Lunch Place', 30),
  ], [today, '2026-10-18']);

  // A week of refunds only, a week with nothing, and a quiet week after a busy one.
  add('weekly: refunds only', [
    purchase('rf-1', '2026-09-20', 'Shoe Shop', 80, 'Shopping'),
    refund('rf-2', '2026-10-14', 'Shoe Shop', 80, 'Shopping'),
  ], [today, '2026-10-20', '2026-10-27']);
  add('weekly: nothing this week', [purchase('nt-1', '2026-09-20', 'Shoe Shop', 80, 'Shopping')], [today, '2026-10-20']);

  // Top categories: ties, a category the refunds cancelled, and more than three.
  add('weekly: top categories', [
    purchase('tc-1', '2026-10-12', 'A', 30, 'Groceries'),
    purchase('tc-2', '2026-10-12', 'B', 30, 'Dining Out'),
    purchase('tc-3', '2026-10-13', 'C', 30, 'Shopping'),
    purchase('tc-4', '2026-10-13', 'D', 30, 'Entertainment'),
    purchase('tc-5', '2026-10-14', 'E', 20, 'Transport'),
    purchase('tc-6', '2026-10-14', 'F', 20, 'Gifts'),
    refund('tc-7', '2026-10-15', 'F', 20, 'Gifts'),
    purchase('tc-8', '2026-10-15', 'G', 10, 'Travel'),
    purchase('tc-9', '2026-10-15', 'H', 0.004, 'Education'),
  ], [today, '2026-10-18']);

  // The biggest purchase of two equal ones: the first the list gives (the newest) wins.
  add('weekly: equal biggest purchases', [
    purchase('bp-1', '2026-10-12', 'First Place', 50, 'Shopping'),
    purchase('bp-2', '2026-10-14', 'Second Place', 50, 'Shopping'),
    purchase('bp-3', '2026-10-14', 'Third Place', 10, 'Shopping'),
  ], [today]);

  // One-time purchases: a week whose only purchase was one-time ("No regular purchases"), one beside regular spending,
  // and one with a refund of it, which comes off the one-time money.
  add('weekly: only a one-time purchase', [
    purchase('ot-0', '2026-09-20', 'Shoe Shop', 80, 'Shopping'),
    oneTimePurchase('ot-1', '2026-10-14', 'SkyLine Airlines', 389, 'Travel'),
  ], [today, '2026-10-20']);
  add('weekly: one-time beside regular spending', [
    purchase('ob-1', '2026-10-12', 'Corner Shop', 30, 'Groceries'),
    purchase('ob-2', '2026-10-14', 'Lunch Place', 20, 'Dining Out'),
    oneTimePurchase('ob-3', '2026-10-13', 'Hotel Harbor', 640, 'Travel'),
  ], [today, '2026-10-18']);
  add('weekly: one-time with part of it refunded', [
    purchase('or-1', '2026-10-12', 'Corner Shop', 30, 'Groceries'),
    oneTimePurchase('or-2', '2026-10-13', 'Hotel Harbor', 640, 'Travel'),
    otherTransaction('or-3', '2026-10-15', 'Hotel Harbor', 140, 'one_off', 'One-time', { was: 'Travel' }),
  ], [today]);

  // Bills coming up: one, two, three, four and five due in the week (and some late).
  const bills = [];
  const nextId = idMaker('bl');
  const billDays = { 'Bill One': 17, 'Bill Two': 18, 'Bill Three': 19, 'Bill Four': 20, 'Bill Five': 21 };
  Object.entries(billDays).forEach(([merchant, day], index) => {
    for (const month of ['2026-07', '2026-08', '2026-09']) bills.push(purchase(nextId(), dayOf(month, day), merchant, 9.99 + index * 5, 'Bills & Subscriptions'));
  });
  bills.push(purchase(nextId(), '2026-07-01', 'Corner Shop', 5, 'Groceries'));
  bills.push(purchase(nextId(), '2026-10-14', 'Corner Shop', 5, 'Groceries'));
  add('weekly: bills coming up', bills, [
    '2026-10-16', '2026-10-17', '2026-10-18', '2026-10-19', '2026-10-20', '2026-10-21', '2026-10-22', '2026-10-24', '2026-10-26', '2026-11-05', '2026-11-14',
  ]);

  return histories;
}

/* -------------------------------------------------------------------------- */
/* Every database a section runs on                                           */
/* -------------------------------------------------------------------------- */

/** From the day the history starts to a few days after it ends, every `step` days. */
function sampledDays(database, step) {
  if (!database.transactions.length) return [];
  const first = database.transactions[database.transactions.length - 1].date;
  const last = database.transactions[0].date;
  const days = [];
  for (let day = shiftDays(first, -1); day <= shiftDays(last, 9); day = shiftDays(day, step)) days.push(day);
  return days;
}

/** Joins lists of days, without repeats, in date order. */
function sortedUnique(days) {
  return [...new Set(days)].sort();
}

/**
 * Every database the sections run on:
 *   { name, input,   // null for the demo, otherwise { meta, txns } (plus whatever else the source saved)
 *     database,      // the website's built database
 *     today,         // referenceDate(database): where a missing `today` ends
 *     todays,        // the days the answers are worked out for
 *     everyDay }     // true for the demo: every day of its history is used for the lighter checks
 */
export async function anomalyDatabases({ forDigest = false } = {}) {
  const { buildDatabase } = await importWebModule('data/records.js');
  const { referenceDate } = await importWebModule('finance/spending.js');
  const result = [];

  // The demo, on every day from before its history to after it.
  const demo = await loadDemoDatabase();
  const demoDays = [];
  for (let day = '2026-07-10'; day <= '2026-10-22'; day = shiftDays(day, 1)) demoDays.push(day);
  result.push({ name: 'demo', input: null, database: demo, today: referenceDate(demo), todays: demoDays, everyDay: true });

  // The datasets of the patterns, projection and budgets sections (the demo is already there).
  for (const dataset of (await loadDatasets()).slice(1)) {
    const days = sortedUnique([...dataset.todays, ...sampledDays(dataset.database, forDigest ? 5 : 4)]);
    result.push({ name: dataset.name, input: dataset.input, database: dataset.database, today: dataset.today, todays: days, everyDay: false });
  }

  // The recurring scenarios (bills, trials, paychecks...), on the days they were written for.
  for (const scenario of SCENARIOS) {
    const database = buildDatabase(JSON.parse(JSON.stringify(scenario.input)));
    result.push({ name: `recurring: ${scenario.name}`, input: scenario.input, database, today: referenceDate(database), todays: scenario.todays, everyDay: false });
  }

  // The histories made for this: the unusual-activity ones and the weekly digest ones.
  const made = forDigest ? [...madeUpHistories(), ...digestHistories()] : madeUpHistories();
  for (const history of made) {
    const built = await madeUpDatabase(history.name, history.txns, { today: DEFAULT_TODAY });
    const days = sortedUnique(history.todays);
    result.push({ name: history.name, input: madeUpInput(built), database: built.database, today: built.today, todays: days, everyDay: false });
  }

  return result;
}
