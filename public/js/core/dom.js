// Small DOM helpers: finding elements, escaping text, toasts and the clipboard.

export function findElement(selector, root = document) {
  return root.querySelector(selector);
}

export function findElements(selector, root = document) {
  return [...root.querySelectorAll(selector)];
}

const HTML_ESCAPES = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

/**
 * Makes any value safe to put inside HTML. Merchant names and bank descriptions come from
 * outside this app, so every one of them goes through here before it touches the page.
 */
export function escapeHtml(value) {
  return String(value ?? '').replace(/[&<>"']/g, (character) => HTML_ESCAPES[character]);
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
