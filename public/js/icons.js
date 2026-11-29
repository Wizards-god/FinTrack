// The app's icons: simple line drawings on a 24×24 grid. They take the color of the text around them.

/** Wraps an icon's path data in the shared <svg> frame. */
function lineIcon(paths) {
  return `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths}</svg>`;
}

export const ICONS = {
  // Navigation
  overview: lineIcon('<rect x="3" y="3" width="7" height="9" rx="1.5"/><rect x="14" y="3" width="7" height="5" rx="1.5"/><rect x="14" y="12" width="7" height="9" rx="1.5"/><rect x="3" y="16" width="7" height="5" rx="1.5"/>'),
  spendable: lineIcon('<circle cx="12" cy="12" r="9"/><path d="M15 9.2c-.6-.9-1.7-1.4-3-1.4-1.7 0-3 .8-3 2.1s1.3 1.8 3 2.1 3 .8 3 2.1-1.3 2.1-3 2.1c-1.4 0-2.5-.6-3-1.5M12 6.2v11.6"/>'),
  activity: lineIcon('<path d="M8 6h13M8 12h13M8 18h13"/><circle cx="3.5" cy="6" r="1"/><circle cx="3.5" cy="12" r="1"/><circle cx="3.5" cy="18" r="1"/>'),
  // A light bulb: the round glass, its collar, and two lines for the base.
  insights: lineIcon('<path d="M8.5 14.2a6 6 0 1 1 7 0c-.6.5-1 1.2-1 2v.3h-5v-.3c0-.8-.4-1.5-1-2z"/><path d="M9.5 19.5h5M10.5 22h3"/>'),
  flow: lineIcon('<path d="M3 6h4c6 0 6 12 12 12h2"/><path d="M3 18h4c2.5 0 3.7-2 4.6-4"/><path d="M14.4 10C15.3 8 16.5 6 19 6h2"/>'),
  accounts: lineIcon('<rect x="2.5" y="5" width="19" height="14" rx="2"/><path d="M2.5 10h19"/><path d="M6.5 15h4"/>'),
  review: lineIcon('<path d="M5 21V4"/><path d="M5 4h11l-2 4 2 4H5"/>'),
  // A speech bubble with a question mark: asking about your money.
  ask: lineIcon('<path d="M21 12a8.5 8.5 0 0 1-12.6 7.4L3 21l1.6-5.4A8.5 8.5 0 1 1 21 12z"/><path d="M9.8 9.6a2.3 2.3 0 1 1 3.4 2c-.8.5-1.2 1-1.2 1.8"/><path d="M12 16.2v.1"/>'),

  // Actions
  // A pencil.
  edit: lineIcon('<path d="M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16z"/><path d="M13.5 6.5l4 4"/>'),
  // A curved arrow back.
  undo: lineIcon('<path d="M9 14L4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H11"/>'),
  // A target: budgets.
  target: lineIcon('<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="5"/><circle cx="12" cy="12" r="1"/>'),
  // A line heading on past today: the balance forecast.
  forecast: lineIcon('<path d="M3 17l5-5 4 3 4-6"/><path d="M16 9l5-3" stroke-dasharray="2 2.5"/><path d="M3 21h18"/>'),
  // A flame: a no-spend streak.
  flame: lineIcon('<path d="M12 3c.5 3.2 5.5 5.6 5.5 11a5.5 5.5 0 0 1-11 0c0-2.2 1-3.8 2.2-5 .2 1.6 1 2.6 2 3-.2-2.7.4-6 1.3-9z"/>'),
  // Two arrows chasing each other: something that keeps renewing.
  renew: lineIcon('<path d="M20 11a8 8 0 0 0-14-4.5L4 8.5"/><path d="M4 4v4.5h4.5"/><path d="M4 13a8 8 0 0 0 14 4.5l2-2"/><path d="M20 20v-4.5h-4.5"/>'),
  // Crossing arrows: "show me another one".
  shuffle: lineIcon('<path d="M3 7h3.5c5 0 6 10 11 10H21"/><path d="M3 17h3.5c1.5 0 2.7-.9 3.7-2.1"/><path d="M13.8 9.1C14.8 7.9 16 7 17.5 7H21"/><path d="M18.5 4.5L21 7l-2.5 2.5"/><path d="M18.5 14.5L21 17l-2.5 2.5"/>'),
  // A triangle pointing right: play (listen to the verse).
  play: lineIcon('<path d="M7 4.5v15l12-7.5z"/>'),
  // A square: stop.
  stop: lineIcon('<rect x="6" y="6" width="12" height="12" rx="2"/>'),
  // A calendar with a star: the year in review.
  year: lineIcon('<rect x="3" y="4.5" width="18" height="16.5" rx="2"/><path d="M3 9.5h18M8 2.5v4M16 2.5v4"/><path d="M12 12.2l1.1 2.2 2.4.3-1.8 1.6.5 2.4-2.2-1.2-2.2 1.2.5-2.4-1.8-1.6 2.4-.3z"/>'),
  sync: lineIcon('<path d="M20 12a8 8 0 0 1-14.3 4.9"/><path d="M4 12A8 8 0 0 1 18.3 7.1"/><path d="M18.5 3v4.2h-4.2"/><path d="M5.5 21v-4.2h4.2"/>'),
  sun: lineIcon('<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>'),
  moon: lineIcon('<path d="M20.5 14.5A8.5 8.5 0 0 1 9.5 3.5a8.5 8.5 0 1 0 11 11z"/>'),
  // A screen with a stand: the theme follows the device.
  device: lineIcon('<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8M12 16v4"/>'),
  close: lineIcon('<path d="M6 6l12 12M18 6L6 18"/>'),
  copy: lineIcon('<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/>'),
  logout: lineIcon('<path d="M15 4h3a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-3"/><path d="M10 17l-5-5 5-5M5 12h11"/>'),
  externalLink: lineIcon('<path d="M14 4h6v6M20 4l-9 9"/><path d="M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/>'),
  download: lineIcon('<path d="M12 4v11M7 10l5 5 5-5"/><path d="M4 17v2a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-2"/>'),
  // Privacy mode's button: an open eye (amounts showing) and the same eye struck through (amounts hidden).
  eye: lineIcon('<path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>'),
  eyeOff: lineIcon('<path d="M6.6 6.6C3.7 8.4 2 12 2 12s3.6 7 10 7c2 0 3.8-.7 5.3-1.6"/><path d="M9.9 5.2A9.6 9.6 0 0 1 12 5c6.4 0 10 7 10 7a17 17 0 0 1-2.4 3.4"/><path d="M14.1 14.1a3 3 0 0 1-4.2-4.2"/><path d="M3 3l18 18"/>'),
  bell: lineIcon('<path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15z"/><path d="M10.3 20.5a2 2 0 0 0 3.4 0"/>'),

  // Arrows
  previous: lineIcon('<path d="M15 6l-6 6 6 6"/>'),
  next: lineIcon('<path d="M9 6l6 6-6 6"/>'),
  chevronDown: lineIcon('<path d="M6 9l6 6 6-6"/>'),
  check: lineIcon('<path d="M5 12.5l4.5 4.5L19 7.5"/>'),
  calendar: lineIcon('<rect x="3.5" y="5" width="17" height="15.5" rx="2"/><path d="M3.5 10h17M8 3v4M16 3v4"/>'),
  arrowRight: lineIcon('<path d="M5 12h14M13 6l6 6-6 6"/>'),
  arrowUp: lineIcon('<path d="M12 19V5M6 11l6-6 6 6"/>'),
  arrowDown: lineIcon('<path d="M12 5v14M6 13l6 6 6-6"/>'),

  // Things
  search: lineIcon('<circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/>'),
  receipt: lineIcon('<path d="M6 3h12v18l-3-2-3 2-3-2-3 2z"/><path d="M9 8h6M9 12h6"/>'),
  googleDrive: lineIcon('<path d="M8.5 3h7l6 10.5-3.5 6h-12L2.5 13.5z"/><path d="M8.5 3l6 10.5h7M15.5 3l-9.5 16.5M2.5 13.5h12"/>'),
};

/** The same icon with extra attributes on its <svg>, e.g. a class or a fixed size. */
export function iconWith(iconSvg, attributes) {
  return iconSvg.replace('<svg', `<svg ${attributes}`);
}

/** The FinTrack logo: a rising line on a rounded tile. */
export const BRAND_MARK = `<svg class="brand-mark" viewBox="0 0 32 32" aria-hidden="true"><rect width="32" height="32" rx="8" fill="var(--surface)" stroke="var(--border)"/><path d="M7 21.5l5.5-5.5 4 3.5L25 10.5" fill="none" stroke="var(--accent)" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/><circle cx="25" cy="10.5" r="2.2" fill="var(--accent)"/></svg>`;

/** The logo at welcome-screen size. */
export const BRAND_MARK_LARGE = BRAND_MARK.replace('class="brand-mark"', 'class="brand-mark" style="width:44px;height:44px"');
