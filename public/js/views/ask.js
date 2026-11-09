// Ask your money (/ask?q=how%20much%20on%20coffee%20this%20month): a box where you type a question in plain
// words and get an answer worked out on this device from your own numbers. No AI service is involved and
// nothing you type leaves the device. The reading and the sums are in finance/ask.js.
//
// This file draws three things:
//   askBoxHtml     the question box. Overview shows it too, so it works without any setup of its own:
//                  one listener on the whole document (below) handles every .ask-form.
//   askPage        the page: the box, then the answer, or the examples when nothing has been asked yet.
//   the answer     a headline, a list of exactly what was understood (so a wrong reading is easy to spot),
//                  a few rows, and the transactions behind it.
// The styles are in the "ask your money" section of app.css.

import { escapeHtml, escapeHtmlMarkingAmounts } from '../core/dom.js';
import { goTo } from '../core/navigation.js';
import { currentSettings } from '../data/settings.js';
import { answerQuestion, exampleQuestions } from '../finance/ask.js';
import { referenceDate } from '../finance/spending.js';
import { ICONS } from '../icons.js';
import { transactionRow } from '../ui/transaction-row.js';

const MAX_QUESTION_LENGTH = 200; // the longest question the box takes
const TRANSACTIONS_SHOWN = 8; // under an answer; the rest are one tap away in Activity
const PLACEHOLDER = 'Ask anything, like: how much on coffee this month?';

/** Phones have no mouse, and focusing the box there would pop the keyboard up before you wanted it. */
const HAS_MOUSE = '(hover: hover) and (pointer: fine)';

/** What can be asked, for the "What you can ask" list: [what it does, an example]. */
const WHAT_YOU_CAN_ASK = [
  ['Add up spending', 'How much did I spend on Uber in March?'],
  ['Compare two things', 'March vs April, or coffee vs dining out this year'],
  ['Count and average', 'How many times did I go to Campus Burrito? Average spend per week on groceries'],
  ['Find the biggest and the latest', 'Biggest purchase this year. When did I last go to Uber?'],
  ['See where it went', 'Top merchants last month. Where did my money go?'],
  ['Money in, saved and invested', 'Family support this year. Did I spend more than I made?'],
  ['Balance, budgets and subscriptions', 'How much can I spend? How much is left on dining out? What subscriptions do I have?'],
];

/* -------------------------------------------------------------------------- */
/* The question box                                                           */
/* -------------------------------------------------------------------------- */

/**
 * The question box. With no arguments it is the card on Overview; the Ask page passes the question being
 * answered, to fill the box, and wide: true to span the whole page.
 *
 * It has no <form action> to send anywhere: the site's security policy blocks real form submissions, and
 * the listener below calls preventDefault and moves to /ask?q=… itself.
 */
export function askBoxHtml(question = '', { wide = false } = {}) {
  const heading = wide
    ? ''
    : '<div class="card-head"><div><h2 class="card-title">Ask your money</h2><p class="card-sub">Plain questions, answered on this device</p></div></div>';
  return `<section class="card ${wide ? 'span-12' : 'span-7'} ask-box">
      ${heading}
      <form class="ask-form" role="search">
        <label class="ask-field">
          <span class="visually-hidden">Ask a question about your money</span>
          <input type="search" name="q" value="${escapeHtml(question)}" placeholder="${escapeHtml(PLACEHOLDER)}" maxlength="${MAX_QUESTION_LENGTH}" enterkeyhint="go" autocomplete="off" autocapitalize="off" spellcheck="false">
        </label>
        <button type="submit" class="btn icon primary" aria-label="Ask">${ICONS.arrowRight}</button>
      </form>
    </section>`;
}

/**
 * One listener for every .ask-form on the page (Overview's box and the Ask page's), added once when this
 * file loads. It stops the browser's own form submission, ignores an empty question, and goes to the Ask page.
 */
function handleAskSubmit(event) {
  const form = event.target.closest?.('.ask-form');
  if (!form) return;
  event.preventDefault();

  const question = String(form.elements.namedItem('q')?.value || '').trim();
  if (!question) return;
  goTo(`/ask?q=${encodeURIComponent(question)}`);
}
document.addEventListener('submit', handleAskSubmit);

/* -------------------------------------------------------------------------- */
/* The page                                                                   */
/* -------------------------------------------------------------------------- */

/** /ask?q=… : the box, then the answer; with no question, the examples. */
export function askPage({ database, params }) {
  const question = String(params.get('q') || '').trim().slice(0, MAX_QUESTION_LENGTH);
  const today = referenceDate(database);

  let body;
  if (question) {
    const answer = answerQuestion(question, database, { today, budgets: currentSettings()?.budgets ?? null });
    body = answerHtml(database, answer);
  } else {
    body = examplesHtml(exampleQuestions(database, { today }));
  }

  const html = `<div class="grid">
      ${askBoxHtml(question, { wide: true })}
      ${body}
      <p class="small-print ask-privacy span-12">Answered on this device. Your question isn’t sent anywhere.</p>
    </div>`;

  const mount = (page) => {
    if (question) {
      // After asking, the old focus is gone with the old page. Move it to the answer so a screen reader reads it
      // and a phone keyboard stays closed. Only when nothing has focus: mount also runs when a sync redraws the
      // page, and that must not pull focus away from wherever the person is.
      if (document.activeElement === document.body) {
        page.querySelector('.ask-answer .insight-lead')?.focus({ preventScroll: true });
      }
      return;
    }
    // Put the cursor in the box when you arrive with nothing asked, but only with a mouse.
    if (!matchMedia(HAS_MOUSE).matches) return;
    page.querySelector('.ask-form input')?.focus({ preventScroll: true });
  };

  return { title: 'Ask', subtitle: 'Questions in plain English, answered from your own numbers', html, mount };
}

/** A link to the Ask page for a question. */
const askHref = (question) => `/ask?q=${encodeURIComponent(question)}`;

/* ---------- when there is no question yet ---------- */

function examplesHtml(examples) {
  const chips = examples.map((example) => `<a class="chip" href="${escapeHtml(askHref(example))}">${escapeHtml(example)}</a>`).join('');
  const helpRows = WHAT_YOU_CAN_ASK.map(([what, example]) => `<dt>${escapeHtml(what)}</dt><dd>${escapeHtml(example)}</dd>`).join('');
  return `<section class="card span-12 ask-examples">
      <div class="card-head"><div><h2 class="card-title">Try asking</h2><p class="card-sub">Built from your own spending</p></div></div>
      <div class="chips ask-suggestions">${chips}</div>
      <details class="ask-help"><summary>What you can ask</summary><dl class="ask-help-list">${helpRows}</dl></details>
    </section>`;
}

/* ---------- the answer ---------- */

/** Draws whatever answerQuestion gave back: an answer, or a message about why there isn't one. */
function answerHtml(database, answer) {
  if (answer.status === 'answered') return answeredHtml(database, answer);
  return messageHtml(answer);
}

/**
 * "Nothing matches ‘ubr’. Did you mean Uber?", "I’m not sure what you’re asking", "Your history starts…".
 * Suggestions are links to other questions; none of them is applied for you.
 */
function messageHtml(answer) {
  const suggestions = (answer.suggestions || [])
    .map((suggestion) => `<a class="chip" href="${escapeHtml(askHref(suggestion.question))}">${escapeHtml(suggestion.label)}</a>`)
    .join('');
  const suggestionLabel = answer.status === 'no-match' ? 'Questions you could ask instead' : 'Try one of these';

  return `<section class="card span-12 ask-answer ask-message">
      <p class="insight-lead" tabindex="-1" style="outline:none">${escapeHtml(answer.message)}</p>
      ${suggestions ? `<p class="small-print ask-suggestions-label">${suggestionLabel}</p><div class="chips ask-suggestions">${suggestions}</div>` : ''}
    </section>`;
}

function answeredHtml(database, answer) {
  const understood = answer.understood
    .map((phrase) => `<span class="pill ask-understood-item">${escapeHtml(phrase)}</span>`)
    .join('');

  const rows = answer.rows.map(rowHtml).join('');

  // The transactions behind the answer, newest first, as in Activity.
  const shown = answer.transactionIds
    .slice(0, TRANSACTIONS_SHOWN)
    .map((id) => database.transactionsById.get(id))
    .filter(Boolean);
  const list = shown.length
    ? `<div class="list ask-transactions">${shown.map((transaction) => transactionRow(database, transaction, { showDate: true })).join('')}</div>`
    : '';
  const seeAll = answer.activityHref && answer.matchCount > 0
    ? `<a class="card-link ask-see-all" href="${escapeHtml(answer.activityHref)}">See all ${answer.matchCount} in Activity →</a>`
    : '';

  return `<section class="card span-12 ask-answer">
      <p class="insight-lead ask-headline" tabindex="-1" style="outline:none">${escapeHtmlMarkingAmounts(answer.headline)}</p>
      <div class="ask-understood" aria-label="What was understood">
        <span class="ask-understood-label">I understood</span>${understood}
      </div>
      ${rows ? `<div class="ask-rows">${rows}</div>` : ''}
      ${answer.note ? `<p class="small-print insight-note ask-note">${escapeHtmlMarkingAmounts(answer.note)}</p>` : ''}
      ${list}
      ${seeAll}
    </section>`;
}

/** One line of the answer: a label and a value, linking somewhere when it has a link. */
function rowHtml(row) {
  const content = `<span class="ask-row-label">${escapeHtmlMarkingAmounts(row.label)}</span><span class="ask-row-value">${escapeHtmlMarkingAmounts(row.value)}</span>`;
  if (row.href) return `<a class="split-row ask-row ask-row-link" href="${escapeHtml(row.href)}">${content}</a>`;
  return `<div class="split-row ask-row">${content}</div>`;
}
