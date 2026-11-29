// The website smoke test. For every page of the demo (/<page>?demo), and the site's own pages
// (About, Privacy, Terms, 404, 429), it opens the page in a headless browser and fails when:
//   - the page throws an error, or logs one to the console (a blocked script or style counts too);
//   - a file the page asks this site for is missing or fails to load;
//   - the app shows "Something went wrong drawing this page", or never draws the page at all;
//   - axe finds an accessibility problem (WCAG 2.1 A and AA) that isn't listed (rule and element) in a11y-known.json,
//     or a listed problem that axe no longer finds.
//
// The list of app pages comes straight from vercel.json, so a new page is tested without touching this file.
// Requests to other sites (Google sign-in, Google Fonts) are blocked, so the test never depends on the
// network and never signs in to anything.
import { readFileSync } from 'node:fs';
import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import { sortAxeResults, targetText } from './a11y-filter.js';

const repoRoot = new URL('../../', import.meta.url);
const vercel = JSON.parse(readFileSync(new URL('vercel.json', repoRoot), 'utf8'));
const knownA11y = JSON.parse(readFileSync(new URL('./a11y-known.json', import.meta.url), 'utf8'));

/** The app's pages, from vercel.json's "/:page(overview|spendable|...)" rewrite. */
function appPages() {
  const rule = vercel.rewrites.find((rewrite) => rewrite.destination === '/index.html' && rewrite.source.startsWith('/:page('));
  if (!rule) throw new Error('vercel.json has no "/:page(...)" rewrite to index.html');
  return rule.source.slice('/:page('.length, -1).split('|');
}

/** The site's own pages (About, Privacy, ...): every other rewrite in vercel.json. */
function sitePages() {
  return vercel.rewrites.filter((rewrite) => !rewrite.source.startsWith('/:page(')).map((rewrite) => rewrite.source);
}

// Pages that need something in their address to show anything: tested with a real example from the demo
// (the first link to them on another page), see "pages reached from links" below.
const NEEDS_A_LINK = new Set(['merchant']);

const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'];

/**
 * Watches a page for trouble from before it loads. Returns the list of problems found so far,
 * which keeps growing while the page is open.
 */
async function watch(page, { expectedStatus = 200 } = {}) {
  const problems = [];
  const ownOrigin = new URL(test.info().project.use.baseURL).origin;

  // Requests to other sites are blocked here, so nothing leaves this computer and a slow Google never
  // fails the test. (Answering them with an empty reply instead makes Chromium report a CSP problem that
  // a real visit doesn't have.) The browser logs each blocked one as an error; those are left out below.
  await page.route('**/*', (route) => {
    const url = new URL(route.request().url());
    if (url.origin === ownOrigin || url.protocol === 'data:' || url.protocol === 'blob:') return route.continue();
    return route.abort('blockedbyclient');
  });
  const blockedHere = (message) => message.text().includes('ERR_BLOCKED_BY_CLIENT') && !(message.location().url ?? '').startsWith(ownOrigin);

  page.on('pageerror', (error) => problems.push(`Uncaught error: ${error.message}`));
  page.on('console', (message) => {
    if (message.type() !== 'error' || blockedHere(message)) return;
    // The browser logs a page that answers 404 as an error too; for the 404 page that's the point.
    const location = message.location().url ?? '';
    if (expectedStatus !== 200 && location === page.url() && message.text().includes(`status of ${expectedStatus}`)) return;
    problems.push(`Console error: ${message.text()} (from ${location || 'the page'}${message.location().lineNumber ? `:${message.location().lineNumber}` : ''})`);
  });
  page.on('requestfailed', (request) => {
    if (request.url().startsWith(ownOrigin)) problems.push(`Failed to load ${request.url()}: ${request.failure()?.errorText}`);
  });
  page.on('response', (response) => {
    if (!response.url().startsWith(ownOrigin)) return;
    const isThePage = response.request().isNavigationRequest() && response.request().frame() === page.mainFrame();
    const wanted = isThePage ? expectedStatus : 200;
    // 304s are fine for files; anything else that isn't what we expect is a broken page or a missing file.
    if (response.status() !== wanted && response.status() !== 304) {
      problems.push(`${response.status()} for ${response.url()}${isThePage ? ` (expected ${wanted})` : ''}`);
    }
  });
  return problems;
}

/**
 * Runs axe on the page. Fails on any problem (rule + element) not listed in a11y-known.json for this page,
 * and on any listed entry axe no longer finds, so the list only ever shrinks.
 */
async function checkAccessibility(page, pageName) {
  // preload: false stops axe fetching the Google Fonts stylesheet itself, which the site's CSP rightly
  // refuses (connect-src), and which would show up as a console error that isn't the site's.
  // (options() comes first: called after withTags() it would replace the tag list.)
  const results = await new AxeBuilder({ page }).options({ preload: false }).withTags(AXE_TAGS).analyze();
  const { fresh, stale } = sortAxeResults(results.violations, knownA11y[pageName] ?? [], test.info().project.name);
  const summary = fresh.map((violation) => {
    // Every element is listed, so each can be copied into a11y-known.json if it really can't be fixed yet.
    const where = violation.nodes.map((node) => targetText(node)).join(' | ');
    return `${violation.id} (${violation.impact}): ${violation.help}. ${violation.nodes.length} element(s): ${where}`;
  });
  expect(summary, `New accessibility problems on ${pageName}. Fix them, or (only if it can't be fixed yet) add the rule and element under "${pageName}" in tests/smoke/a11y-known.json`).toEqual([]);

  const staleText = stale.map((entry) => `${entry.rule} on ${entry.target}`);
  expect(staleText, `Known accessibility problems on ${pageName} that axe no longer finds (fixed, or the element changed). Remove them from tests/smoke/a11y-known.json`).toEqual([]);
}

/** Opens one app page of the demo and checks it was drawn properly. */
async function openAppPage(page, address) {
  const problems = await watch(page);
  await page.goto(address);
  // The demo data arrives after the page itself: wait for the page's own title, not just the frame.
  await expect(page.locator('#page h1.page-title')).toBeVisible({ timeout: 20_000 });
  await page.waitForLoadState('networkidle');
  await expect(page.locator('#page')).not.toContainText('Something went wrong drawing this page');
  await expect(page.locator('#page h1.page-title')).not.toBeEmpty();
  return problems;
}

for (const name of appPages().filter((pageName) => !NEEDS_A_LINK.has(pageName))) {
  test(`app page /${name} (demo)`, async ({ page }) => {
    const problems = await openAppPage(page, `/${name}?demo`);
    // The page in the address bar is the one drawn: an unknown page would quietly fall back to Overview.
    expect(new URL(page.url()).pathname).toBe(`/${name}`);
    await checkAccessibility(page, name);
    expect(problems).toEqual([]);
  });
}

test('pages reached from links (merchant)', async ({ page }) => {
  // Insights links to merchants; use the first one, so the address is one the app really makes.
  await openAppPage(page, '/insights?demo');
  for (const name of NEEDS_A_LINK) {
    const href = await page.locator(`a[href^="/${name}?"]`).first().getAttribute('href');
    expect(href, `no link to /${name} found on Insights`).toBeTruthy();
    const linked = await page.context().newPage();
    const problems = await openAppPage(linked, `${href}${href.includes('demo') ? '' : '&demo'}`);
    expect(new URL(linked.url()).pathname).toBe(`/${name}`); // an unknown page would quietly show Overview
    await checkAccessibility(linked, name);
    expect(problems).toEqual([]);
    await linked.close();
  }
});

for (const address of sitePages()) {
  const name = address.replace(/^\//, '');
  // /429 is a page in its own right, served with 200 at its own address (Vercel shows it for rate limits).
  test(`site page ${address}`, async ({ page }) => {
    const problems = await watch(page);
    await page.goto(address);
    await expect(page.locator('h1').first()).toBeVisible();
    await page.waitForLoadState('networkidle');
    await checkAccessibility(page, name);
    expect(problems).toEqual([]);
  });
}

test('an unknown address gets the 404 page with a 404 status', async ({ page }) => {
  const problems = await watch(page, { expectedStatus: 404 });
  await page.goto('/no-such-page-here');
  await expect(page.locator('h1.error-code')).toContainText('404');
  await page.waitForLoadState('networkidle');
  await checkAccessibility(page, '404');
  expect(problems).toEqual([]);
});

test('the verse can be listened to: loading, playing with a highlighted line, then stop', async ({ page }) => {
  const problems = await watch(page);
  // Hold the chant back for a moment so the loading state can be seen.
  await page.route('**/audio/verses/*.wav', async (route) => {
    await new Promise((resolve) => setTimeout(resolve, 600));
    await route.continue();
  });
  await openAppPage(page, '/overview?demo');

  const listen = page.getByRole('button', { name: 'Listen to this verse' });
  await listen.scrollIntoViewIfNeeded();
  await expect(listen).toHaveAttribute('aria-busy', 'false');
  await expect(page.locator('.verse-line.is-current')).toHaveCount(0); // nothing plays by itself

  await listen.click();
  await expect(listen).toHaveAttribute('aria-busy', 'true');
  await expect(listen.locator('.verse-spinner')).toBeVisible();

  const stop = page.getByRole('button', { name: 'Stop chanting' });
  await expect(stop).toBeVisible();
  await expect(page.locator('.verse-sanskrit.is-chanting')).toHaveCount(1);
  await expect(page.locator('.verse-line.is-current')).toHaveCount(1);
  await checkAccessibility(page, 'overview'); // dimmed and gold lines must still be readable

  await stop.click();
  await expect(page.getByRole('button', { name: 'Listen to this verse' })).toBeVisible();
  await expect(page.locator('.verse-sanskrit.is-chanting')).toHaveCount(0);
  await expect(page.locator('.verse-line.is-current')).toHaveCount(0);
  expect(problems).toEqual([]);
});

/** Presses a button that is in the page but maybe hidden at this window size (the sidebar's, on a phone). */
async function pressAnyway(page, selector) {
  await page.locator(selector).first().evaluate((element) => element.click());
}

test('a chant keeps going when the same page is redrawn, and stops for another verse or another page', async ({ page }) => {
  const problems = await watch(page);
  await openAppPage(page, '/overview?demo');
  const listen = page.getByRole('button', { name: 'Listen to this verse' });
  const stop = page.getByRole('button', { name: 'Stop chanting' });
  await listen.scrollIntoViewIfNeeded();

  // The theme button redraws the same page: the footer is drawn again, from the chant's state.
  await listen.click();
  await expect(stop).toBeVisible();
  await pressAnyway(page, '[data-action="theme"]');
  await expect(stop).toBeVisible();
  await expect(page.locator('.verse-sanskrit.is-chanting')).toHaveCount(1);
  await expect(page.locator('.verse-line.is-current')).toHaveCount(1);

  // "Another verse" stops it and leaves no note.
  await page.getByRole('button', { name: 'Another verse' }).click();
  await expect(listen).toBeVisible();
  await expect(page.locator('.verse-line.is-current')).toHaveCount(0);
  await expect(page.locator('.verse-chant-note')).toHaveText('');

  // Going to another page stops it too.
  await listen.click();
  await expect(stop).toBeVisible();
  await page.locator('a[href^="/spendable"]').first().evaluate((element) => element.click());
  await expect(page.locator('#page h1.page-title')).toContainText(/spendable/i);
  await expect(page.getByRole('button', { name: 'Listen to this verse' })).toBeVisible();
  await expect(page.locator('.verse-line.is-current')).toHaveCount(0);
  expect(problems).toEqual([]);
});

test.describe('no service worker', () => {
  // The service worker's own requests do not pass through page.route, so keep it out of the way here.
  test.use({ serviceWorkers: 'block' });

  test('without a connection the first time, a quiet note says so and goes on the next tap', async ({ page }) => {
    const problems = await watch(page);
    await openAppPage(page, '/overview?demo');
    await page.route('**/audio/verses/*.wav', (route) => route.abort('internetdisconnected'));

    const listen = page.getByRole('button', { name: 'Listen to this verse' });
    await listen.scrollIntoViewIfNeeded();
    await listen.click();
    await expect(page.locator('.verse-chant-note')).toHaveText('Needs a connection the first time');
    await expect(listen).toHaveAttribute('aria-busy', 'false');

    // Back online: the next tap clears the note and the chant plays.
    await page.unroute('**/audio/verses/*.wav');
    await listen.click();
    await expect(page.getByRole('button', { name: 'Stop chanting' })).toBeVisible();
    await expect(page.locator('.verse-chant-note')).toHaveText('');
    // The failed download shows in the console as an error; that is the point of this test.
    expect(problems.every((problem) => /Failed to load resource|ERR_INTERNET_DISCONNECTED/i.test(problem))).toBe(true);
  });
});

test('the service worker installs without errors', async ({ page }) => {
  const problems = await watch(page);
  await page.goto('/overview?demo');
  await expect(page.locator('#page h1.page-title')).toBeVisible({ timeout: 20_000 });
  const scope = await page.evaluate(async () => (await navigator.serviceWorker.ready).scope);
  expect(scope).toMatch(/\/$/);
  expect(problems).toEqual([]);
});
