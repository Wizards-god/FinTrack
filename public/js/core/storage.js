// Everything FinTrack remembers inside this browser, in one place.
//
// localStorage survives closing the app (sign-in token, your theme, your saved searches…).
// sessionStorage only lasts for this tab (the month you're looking at). The saved copy of the
// database is bigger, so it lives in IndexedDB instead (data/offline-store.js).
// Every read and write is wrapped in try/catch: private windows and strict browser settings
// can block storage completely, and the app should keep working, just with a worse memory.

export const STORAGE_KEYS = {
  // Kept until you change it (localStorage)
  theme: 'ft.theme', // also read by theme.js before the page paints
  accessToken: 'ft.token',
  hasConnectedBefore: 'ft.connected',
  googleEmail: 'ft.email',
  databaseFolderId: 'ft.dbFolder',
  savedDatabase: 'ft.db', // the last copy fetched from Drive, only where IndexedDB doesn't work (see data/database.js)
  dataSource: 'ft.mode', // 'drive' or 'demo'
  privacyMode: 'ft.privacy', // true while amounts are hidden
  savedFilters: 'ft.filters', // Activity searches you saved: [{ name, query }]
  dismissedInsights: 'ft.dismissed', // ids of unusual-activity items you've marked as fine
  notificationsOn: 'ft.notify', // true once you've turned on notifications
  notificationDetails: 'ft.notifyDetails', // true when notifications may name merchants and amounts (off = discreet)
  deletePending: 'ft.forgetPending', // true while a sign-out still owes a delete of the saved copy (see data/database.js)
  notifiedInsights: 'ft.notified', // ids already sent as a notification, so none repeats
  lastDigestWeek: 'ft.digestWeek', // the week ("2026-10-26") of the last weekly digest notification
  notifiedBudgets: 'ft.notifiedBudgets', // budget alerts already sent ("budget:2026-10:Dining Out:over"), so none repeats
  notifiedForecast: 'ft.notifiedForecast', // "money gets tight" warnings already sent
  wantsWriteAccess: 'ft.wantsWrite', // true once you've allowed FinTrack to save changes to your Drive
  inboxFolderId: 'ft.inboxFolder', // the FinTrack folder, where the app's change files go (the Database folder's parent)
  unsentChanges: 'ft.unsentChanges', // changes made in the app that haven't reached Drive yet (data/changes.js)
  changeFilesToTrash: 'ft.filesToTrash', // change files you undid that still have to be moved to Drive's trash (data/changes.js)
  notes: 'ft.notes', // notes for the nightly sync that haven't been applied yet (data/notes.js)
  unsentSettings: 'ft.unsentSettings', // settings changes that haven't reached Drive yet (data/settings.js)
  settingsMigrated: 'ft.settingsMigrated', // true once the older saved searches and dismissals were moved into the settings
  demoChanges: 'ft.demoChanges', // the demo's changes: they never leave this device
  demoNotes: 'ft.demoNotes', // the demo's notes: they never leave this device
  demoSettings: 'ft.demoSettings', // the demo's settings changes: they never leave this device
  lateNoticeHidden: 'ft.lateNoticeHidden', // { until, updated }: the late-sync notice is hidden until then, for that meta.updated (ui/late-sync-notice.js)
  sentItems: 'ft.sentItems', // what this device sent to the nightly sync, so a refusal can say what it was (data/failed-edits.js)
  dismissedFailures: 'ft.dismissedFailures', // Drive file ids of "Couldn't apply" cards you dismissed (data/failed-edits.js)
  versesSeen: 'ft.versesSeen', // which verses have shown lately, so each comes round before any repeats (ui/verse.js)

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
