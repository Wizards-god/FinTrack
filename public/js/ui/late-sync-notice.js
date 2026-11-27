// "Nothing new, hide for a day": the late-sync notice (ui/shell.js) can be hidden for 24 hours on this
// device. The hiding is remembered together with the meta.updated it was pressed for, so a newer sync
// (a new meta.updated) brings the notice back to life, and after 24 hours it returns if the data is
// still old. The Android app keeps the same rule (core Banners.kt), so the two behave alike.

import { localStore, STORAGE_KEYS } from '../core/storage.js';

const HIDE_FOR_MS = 24 * 60 * 60 * 1000;

/** True while the notice for this meta.updated is hidden: pressed less than a day ago, for this same sync. */
export function lateSyncNoticeIsHidden(lastSyncAt, now = Date.now()) {
  const hidden = localStore.read(STORAGE_KEYS.lateNoticeHidden);
  if (!hidden || hidden.updated !== lastSyncAt) return false;
  const hiddenUntil = new Date(hidden.until).getTime();
  return Number.isFinite(hiddenUntil) && now < hiddenUntil;
}

/** Hides the notice for a day, for the sync that wrote `lastSyncAt` (meta.updated). */
export function hideLateSyncNotice(lastSyncAt, now = Date.now()) {
  localStore.write(STORAGE_KEYS.lateNoticeHidden, {
    until: new Date(now + HIDE_FOR_MS).toISOString(),
    updated: lastSyncAt,
  });
}
