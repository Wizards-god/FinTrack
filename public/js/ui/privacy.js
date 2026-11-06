// Privacy mode ("Hide amounts"): blurs every amount on screen, for checking FinTrack on the bus or
// while sharing your screen. It only changes how the page looks; nothing in the data changes.
//
// It all hangs on one attribute, <html data-privacy="on">. css/app.css blurs every element with
// class "num" while it's set (see the "privacy mode" section there). theme.js sets it before the
// first paint, so reloading the page never flashes your real numbers.

import { findElements } from '../core/dom.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';

const root = document.documentElement;

/**
 * True while amounts are hidden. Reads the page itself rather than storage, so the button still
 * works in a private window where storage is blocked (it just isn't remembered there).
 */
export function isPrivacyOn() {
  return root.dataset.privacy === 'on';
}

/** Hides (true) or shows (false) amounts, and remembers the choice for next time. */
function setPrivacy(on) {
  if (on) root.dataset.privacy = 'on';
  else delete root.dataset.privacy;
  localStore.write(STORAGE_KEYS.privacyMode, on); // theme.js reads this before the first paint
}

/** Flips privacy mode. Returns true when amounts are now hidden. */
export function togglePrivacy() {
  setPrivacy(!isPrivacyOn());
  return isPrivacyOn();
}

/**
 * The browser's own hover tooltips (the title attribute, used by the heatmaps) can't be blurred
 * with CSS. While amounts are hidden, this removes every tooltip on the page that names a dollar
 * amount. Nothing needs putting back: turning privacy off redraws the page with them.
 */
export function removeAmountTooltips(pageElement) {
  if (!isPrivacyOn()) return;
  for (const element of findElements('[title*="$"]', pageElement)) element.removeAttribute('title');
}
