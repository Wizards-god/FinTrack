// The first screen, before any data: connect Google Drive or look around with demo data.

import { escapeHtml } from '../core/dom.js';
import { isGoogleConfigured } from '../google/auth.js';
import { BRAND_MARK_LARGE, ICONS } from '../icons.js';

export function welcomeHtml(problem) {
  const canConnect = isGoogleConfigured();
  return `<div class="welcome"><div class="welcome-box">
    ${BRAND_MARK_LARGE}
    <h1>Every dollar, <span>sorted overnight.</span></h1>
    <p>FinTrack reads the database your nightly Claude sync keeps in Google Drive: bank transactions, credit-card screenshots, receipts and your notes, all categorized.</p>
    <div class="welcome-actions">
      <button class="btn primary" data-action="connect" ${canConnect ? '' : 'disabled'}>${ICONS.googleDrive}Connect Google Drive</button>
      <button class="btn" data-action="demo">Try with demo data</button>
    </div>
    ${canConnect ? '' : `<div class="warn-box">Add your Google OAuth client ID to <code>js/config.js</code> to connect. SETUP.md has the 5-minute steps.</div>`}
    ${problem ? `<div class="warn-box">${escapeHtml(problem)}</div>` : ''}
    <p class="fine">FinTrack only reads your Drive. It asks again before it saves your edits, and even then it can only touch files it made itself. Your data only travels between Google and this device.</p>
    <p class="fine welcome-links"><a href="/about">About</a> · <a href="/privacy">Privacy</a> · <a href="/terms">Terms</a></p>
  </div></div>`;
}
