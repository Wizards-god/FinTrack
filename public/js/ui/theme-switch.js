// Light and dark mode. theme.js picks one before the first paint; this flips it when you ask.

import { findElement } from '../core/dom.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { ICONS } from '../icons.js';

const root = document.documentElement;

function currentTheme() {
  return root.dataset.theme;
}

export function applyTheme(theme) {
  root.dataset.theme = theme;
  root.style.colorScheme = theme; // native controls (scrollbars, date pickers) follow along
  matchBrowserBarToTheme();
}

/** Switches theme and remembers your choice, so the device setting no longer decides. */
export function toggleTheme() {
  const nextTheme = currentTheme() === 'dark' ? 'light' : 'dark';
  applyTheme(nextTheme);
  localStore.write(STORAGE_KEYS.theme, nextTheme);
}

/** True until you pick a theme yourself; until then FinTrack follows the device. */
export function themeFollowsDevice() {
  return !localStore.read(STORAGE_KEYS.theme);
}

/** Phones tint the browser's address bar with <meta name="theme-color">; keep it on the page background. */
export function matchBrowserBarToTheme() {
  const background = getComputedStyle(root).getPropertyValue('--background').trim();
  findElement('meta[name="theme-color"]')?.setAttribute('content', background || '#1c1c1b');
}

/** The button shows where it takes you: a sun in dark mode, a moon in light mode. */
export function themeButtonIcon() {
  return currentTheme() === 'dark' ? ICONS.sun : ICONS.moon;
}
