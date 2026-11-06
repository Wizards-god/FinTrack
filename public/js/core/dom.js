// Small DOM helpers: finding elements, escaping text, toasts and the clipboard.

export function findElement(selector, root = document) {
  return root.querySelector(selector);
}

export function findElements(selector, root = document) {
  return [...root.querySelectorAll(selector)];
}

const HTML_ESCAPES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

// An amount the way formatMoney writes it inside a sentence: "$1,234.56", "$5" or "−$12.00".
// The commas must come in threes, so a comma that ends a clause ("$750, then…") stays outside.
const AMOUNT_IN_TEXT = /[−+-]?\$\d+(?:,\d{3})*(?:\.\d+)?/g;

/**
 * Makes any value safe to put inside HTML. Merchant names and bank descriptions come from
 * outside this app, so every one of them goes through here before it touches the page.
 */
export function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (character) => HTML_ESCAPES[character]);
}

/**
 * Plain text made safe for the page, with every dollar amount in a .num element so "Hide amounts" can
 * blur it. For sentences with amounts written in: notes, receipt summaries, flag messages, anomaly messages.
 * escapeHtmlMarkingAmounts("Two $18.40 charges") → 'Two <span class="num">$18.40</span> charges'
 */
export function escapeHtmlMarkingAmounts(text) {
  return escapeHtml(text).replace(AMOUNT_IN_TEXT, (amount) => `<span class="num">${amount}</span>`);
}

let hideToastTimer;

/** A short message that slides up from the bottom and fades away on its own. */
export function showToast(message) {
  let toast = findElement('#toast');

  if (!toast) {
    toast = document.createElement('div');
    toast.id = 'toast';
    toast.className = 'toast';
    toast.setAttribute('role', 'status');
    toast.setAttribute('aria-live', 'polite');
    document.body.appendChild(toast);
  }

  toast.textContent = message;
  toast.classList.add('visible');

  clearTimeout(hideToastTimer);
  hideToastTimer = setTimeout(() => toast.classList.remove('visible'), 2400);
}

export async function copyToClipboard(text) {
  try {
    await navigator.clipboard.writeText(text);
    showToast('Copied');
  } catch {
    showToast('Copy failed. Long-press to select instead.');
  }
}
