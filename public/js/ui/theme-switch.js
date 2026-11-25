// Light and dark mode. theme.js picks one before the first paint; this changes it when you ask.
//
// There are three choices, like the Android app's: "Same as device" (the default: follow the device's
// light or dark setting), Light and Dark. Only Light and Dark are stored (ft.theme); "Same as device"
// is the absence of a stored choice, so a choice saved by an earlier version keeps working as it was.
// The theme button goes round them: Same as device → Light → Dark → Same as device.

import { findElement } from '../core/dom.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { ICONS } from '../icons.js';

const root = document.documentElement;

/** The choices in the order the button goes through them. */
const CHOICES = ['device', 'light', 'dark'];

const CHOICE_NAMES = { device: 'Same as device', light: 'Light', dark: 'Dark' };

/** Which theme the device itself is set to. */
function deviceTheme() {
  return window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
}

/** What you chose: 'light' or 'dark', or 'device' when you haven't (or chose to follow the device). */
export function themeChoice() {
  const stored = localStore.read(STORAGE_KEYS.theme);
  return stored === 'light' || stored === 'dark' ? stored : 'device';
}

export function applyTheme(theme) {
  root.dataset.theme = theme;
  root.style.colorScheme = theme; // native controls (scrollbars, date pickers) follow along
  matchBrowserBarToTheme();
}

/** Goes to the next choice, remembers it, and shows it. Returns the name of the choice now in force. */
export function goToNextTheme() {
  const next = CHOICES[(CHOICES.indexOf(themeChoice()) + 1) % CHOICES.length];

  if (next === 'device') {
    localStore.remove(STORAGE_KEYS.theme); // nothing stored means "follow the device"
    applyTheme(deviceTheme());
  } else {
    localStore.write(STORAGE_KEYS.theme, next);
    applyTheme(next);
  }
  return CHOICE_NAMES[next];
}

/** True until you pick Light or Dark yourself; until then FinTrack follows the device. */
export function themeFollowsDevice() {
  return themeChoice() === 'device';
}

/** Phones tint the browser's address bar with <meta name="theme-color">; keep it on the page background. */
export function matchBrowserBarToTheme() {
  const background = getComputedStyle(root).getPropertyValue('--background').trim();
  findElement('meta[name="theme-color"]')?.setAttribute('content', background || '#1c1c1b');
}

/** The button shows where it takes you: a sun to go to Light, a moon to go to Dark, a screen to follow the device. */
export function themeButtonIcon() {
  const nextChoice = CHOICES[(CHOICES.indexOf(themeChoice()) + 1) % CHOICES.length];
  if (nextChoice === 'light') return ICONS.sun;
  if (nextChoice === 'dark') return ICONS.moon;
  return ICONS.device;
}

/** What a screen reader hears and a mouse hover shows: the current choice and where the button goes. */
export function themeButtonLabel() {
  const choice = themeChoice();
  const nextChoice = CHOICES[(CHOICES.indexOf(choice) + 1) % CHOICES.length];
  return `Theme: ${CHOICE_NAMES[choice]}. Switch to ${CHOICE_NAMES[nextChoice]}`;
}
