// Signing in to Google, with read-only access to Drive.
//
// There are two ways in, because phones are fussy:
//   1. A popup from Google's sign-in library. Works in normal browser tabs on a laptop or a phone.
//   2. A full-page trip to Google and back. Used when FinTrack runs as a home-screen app (popups
//      there are unreliable, especially on iPhones), and as the fallback when a popup is blocked.
// Either way we end up with a short-lived access token (about an hour) saved in this browser.

import { CONFIG } from '../config.js';
import { localStore, sessionStore, STORAGE_KEYS } from '../core/storage.js';

const GOOGLE_SIGN_IN_SCRIPT = 'https://accounts.google.com/gsi/client';
const GOOGLE_AUTHORIZE_PAGE = 'https://accounts.google.com/o/oauth2/v2/auth';
const ONE_MINUTE_MS = 60_000;

/** Thrown when Drive needs a fresh sign-in. Its message is what the toast says. */
export class SignInNeeded extends Error {
  constructor(message = 'Sign in again to refresh') {
    super(message);
    this.name = 'SignInNeeded';
  }
}

export function isGoogleConfigured() {
  return Boolean(CONFIG.GOOGLE_CLIENT_ID);
}

/** The saved access token, or null when there isn't one or it runs out within a minute. */
export function currentAccessToken() {
  const saved = localStore.read(STORAGE_KEYS.accessToken);
  const isStillValid = saved && saved.expiresAt > Date.now() + ONE_MINUTE_MS;
  return isStillValid ? saved.token : null;
}

/** After the first successful sign-in Google can skip the consent screen. */
function hasConnectedBefore() {
  return Boolean(localStore.read(STORAGE_KEYS.hasConnectedBefore));
}

export function rememberedEmail() {
  return localStore.read(STORAGE_KEYS.googleEmail);
}

export function rememberEmail(email) {
  localStore.write(STORAGE_KEYS.googleEmail, email);
}

/** Drive rejected the token (expired or revoked), so stop offering it. */
export function forgetAccessToken() {
  localStore.remove(STORAGE_KEYS.accessToken);
}

function saveAccessToken(token, expiresInSeconds) {
  const lifetimeMs = (Number(expiresInSeconds) || 3600) * 1000;
  localStore.write(STORAGE_KEYS.accessToken, { token, expiresAt: Date.now() + lifetimeMs });
  localStore.write(STORAGE_KEYS.hasConnectedBefore, true);
}

/** True when FinTrack was opened from a home-screen icon rather than a browser tab. */
function isRunningAsHomeScreenApp() {
  return window.matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
}

/**
 * Where Google sends you back after a full-page sign-in: always the top of the site
 * ("https://fintrack.parjanya.me/"), whichever page you signed in from. Google only accepts the
 * return addresses listed in the Google Cloud console (SETUP.md), so it can't be /insights or
 * /activity. The page you were on is saved separately and restored afterwards (savedPageToReturnTo).
 */
function returnAddress() {
  return `${location.origin}/`;
}

/**
 * The page to go back to after a full-page sign-in, like "/activity?q=uber". A value saved by an
 * older FinTrack, from before pages had their own addresses ("#/insights"), is turned into the new form.
 */
function savedPageToReturnTo() {
  const saved = sessionStore.read(STORAGE_KEYS.pageToReturnTo);
  if (typeof saved !== 'string') return '/overview';
  if (saved.startsWith('#/')) return saved.slice(1);
  return saved.startsWith('/') ? saved : '/overview';
}

const googleLibraryIsReady = () => Boolean(window.google?.accounts?.oauth2);

let googleScriptLoading = null;

/** Loads Google's sign-in script once; every later call shares the same promise. */
function loadGoogleSignInScript() {
  if (googleLibraryIsReady()) return Promise.resolve();

  if (!googleScriptLoading) {
    googleScriptLoading = new Promise((resolve, reject) => {
      const script = document.createElement('script');
      script.src = GOOGLE_SIGN_IN_SCRIPT;
      script.async = true;
      script.defer = true;
      script.onload = () => resolve();
      script.onerror = () => {
        googleScriptLoading = null; // let the next attempt try again from scratch
        reject(new Error('Could not load Google sign-in'));
      };
      document.head.appendChild(script);
    });
  }
  return googleScriptLoading;
}

/**
 * Starts loading Google's script early. Browsers only allow a popup that opens straight from a
 * click, so the script has to be ready before you tap "Connect", not fetched after.
 */
export function preloadGoogleSignIn() {
  if (isGoogleConfigured() && !isRunningAsHomeScreenApp()) {
    loadGoogleSignInScript().catch(() => {});
  }
}

/**
 * Runs once at start-up. Coming back from a full-page sign-in, Google leaves the token in the
 * address bar (#access_token=…). Take it, check that this tab really started that sign-in,
 * and tidy the address bar.
 * Returns null when there was nothing to pick up, otherwise { ok: true } or { error }.
 */
export function finishRedirectSignIn() {
  const fragment = location.hash;
  if (!/[#&](access_token|error)=/.test(fragment)) return null;

  const answer = new URLSearchParams(fragment.replace(/^#/, ''));
  const expectedState = sessionStore.read(STORAGE_KEYS.signInState);
  history.replaceState(null, '', savedPageToReturnTo()); // this also clears the token out of the address bar

  if (answer.get('error')) return { error: answer.get('error') };

  // The random "state" we sent proves this answer belongs to a sign-in this tab started.
  if (!expectedState || answer.get('state') !== expectedState) return { error: 'state_mismatch' };

  saveAccessToken(answer.get('access_token'), answer.get('expires_in'));
  return { ok: true };
}

/** Sends the whole page to Google's sign-in. It comes back through finishRedirectSignIn(). */
function signInWithRedirect(prompt) {
  const state = crypto.randomUUID?.() || String(Math.random()).slice(2);
  sessionStore.write(STORAGE_KEYS.signInState, state);

  const currentPage = location.pathname + location.search; // like "/activity?q=uber"
  sessionStore.write(STORAGE_KEYS.pageToReturnTo, currentPage);

  const request = new URLSearchParams({
    client_id: CONFIG.GOOGLE_CLIENT_ID,
    redirect_uri: returnAddress(),
    response_type: 'token',
    scope: CONFIG.SCOPE,
    include_granted_scopes: 'true',
    state,
  });
  if (prompt) request.set('prompt', prompt);
  const email = rememberedEmail();
  if (email) request.set('login_hint', email);

  location.assign(`${GOOGLE_AUTHORIZE_PAGE}?${request}`);
  return new Promise(() => {}); // never settles: the page is navigating away
}

/**
 * Gets an access token. Call it from a click handler, or the browser blocks the popup.
 * The very first time Google asks for consent; after that it signs you straight in.
 */
export function signIn() {
  if (!isGoogleConfigured()) {
    return Promise.reject(new Error('Add your Google client ID to js/config.js first (see SETUP.md).'));
  }

  const prompt = hasConnectedBefore() ? '' : 'consent';
  if (isRunningAsHomeScreenApp() || !googleLibraryIsReady()) return signInWithRedirect(prompt);

  return new Promise((resolve, reject) => {
    const tokenClient = window.google.accounts.oauth2.initTokenClient({
      client_id: CONFIG.GOOGLE_CLIENT_ID,
      scope: CONFIG.SCOPE,
      prompt,
      hint: rememberedEmail() || undefined,
      callback: (response) => {
        if (response.error) return reject(new Error(response.error_description || response.error));
        saveAccessToken(response.access_token, response.expires_in);
        resolve(response.access_token);
      },
      error_callback: (problem) => {
        // The popup was blocked: go the long way round instead of giving up.
        if (problem?.type === 'popup_failed_to_open') return signInWithRedirect('').then(resolve, reject);
        reject(new Error(problem?.type === 'popup_closed' ? 'Sign-in window was closed' : 'Sign-in failed'));
      },
    });
    tokenClient.requestAccessToken();
  });
}

/** Asks Google to revoke access and forgets everything tied to this Google account. */
export function signOut() {
  const token = currentAccessToken();
  if (token && googleLibraryIsReady()) {
    try {
      window.google.accounts.oauth2.revoke(token);
    } catch {
      // Already revoked or the library is gone. Forgetting it locally is what matters.
    }
  }
  localStore.remove(STORAGE_KEYS.accessToken);
  localStore.remove(STORAGE_KEYS.hasConnectedBefore);
  localStore.remove(STORAGE_KEYS.googleEmail);
  localStore.remove(STORAGE_KEYS.databaseFolderId);
}
