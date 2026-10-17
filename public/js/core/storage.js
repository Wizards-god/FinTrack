// Everything FinTrack remembers inside this browser, in one place.
//
// localStorage survives closing the app (sign-in token, your theme, the saved copy of the
// database). sessionStorage only lasts for this tab (the month you're looking at).
// Every read and write is wrapped in try/catch: private windows and strict browser settings
// can block storage completely, and the app should keep working, just with a worse memory.

export const STORAGE_KEYS = {
  // Kept until you change it (localStorage)
  theme: 'ft.theme', // also read by theme.js before the page paints
  accessToken: 'ft.token',
  hasConnectedBefore: 'ft.connected',
  googleEmail: 'ft.email',
  databaseFolderId: 'ft.dbFolder',
  savedDatabase: 'ft.db', // the last copy fetched from Drive, for an instant start next time
  dataSource: 'ft.mode', // 'drive' or 'demo'

  // Only for this tab (sessionStorage)
  selectedPeriod: 'ft.period',
  signInState: 'ft.oauth.state',
  pageToReturnTo: 'ft.oauth.return',
};

function createStore(getStorage) {
  return {
    read(key, fallback = null) {
      try {
        const stored = getStorage().getItem(key);
        return stored == null ? fallback : JSON.parse(stored);
      } catch {
        return fallback;
      }
    },

    write(key, value) {
      try {
        getStorage().setItem(key, JSON.stringify(value));
      } catch {
        // Storage is full or blocked. Nothing to do; the app just won't remember this.
      }
    },

    remove(key) {
      try {
        getStorage().removeItem(key);
      } catch {
        // Same as above: if storage is blocked there was nothing to remove anyway.
      }
    },
  };
}

export const localStore = createStore(() => window.localStorage);
export const sessionStore = createStore(() => window.sessionStorage);
