// The copy of your database kept on this device, in IndexedDB, so the app opens straight away next
// time, even with no connection. data/database.js decides when to save it and when to read it.
//
// Why IndexedDB rather than localStorage: localStorage holds only about 5 MB per site and stores
// everything as one long string. A growing database can outgrow that, and then saving quietly fails.
// IndexedDB keeps the object as it is and has far more room.
//
// Like core/storage.js, nothing here ever throws. IndexedDB can be missing or blocked (some private
// windows, strict browser settings). Then reading answers null, saving answers false, and the app
// carries on without a saved copy.

// What it's called inside IndexedDB: one database, holding one store, holding a single entry.
const DATABASE_NAME = 'fintrack';
const DATABASE_VERSION = 1; // raise it only when the stores change (that's when onupgradeneeded runs again)
const STORE_NAME = 'saved';
const SAVED_COPY_KEY = 'database';

// Start-up waits for the saved copy, so a browser that never answers mustn't leave the app stuck on
// its spinner. Opening normally takes milliseconds, but some older Safari versions could leave it
// hanging for good.
const OPEN_TIMEOUT_MS = 3000;

/**
 * The saved raw database (the same shape data/database.js loads from Drive), or null if there's
 * none or IndexedDB can't be used here.
 */
export async function readSavedCopy() {
  const outcome = await runInSavedStore('readonly', (store) => store.get(SAVED_COPY_KEY));
  if (!outcome.succeeded || outcome.result === undefined) return null;
  return outcome.result;
}

/** Saves the raw database, replacing any earlier copy. Answers true once it's safely stored, false if it couldn't be. */
export async function writeSavedCopy(raw) {
  const outcome = await runInSavedStore('readwrite', (store) => store.put(raw, SAVED_COPY_KEY));
  return outcome.succeeded;
}

/** Deletes the saved copy (signing out, leaving the demo). Answers true once it's gone, false if IndexedDB couldn't be reached. */
export async function clearSavedCopy() {
  const outcome = await runInSavedStore('readwrite', (store) => store.delete(SAVED_COPY_KEY));
  return outcome.succeeded;
}

/**
 * Opens the database, runs one request on the store, and closes the database again.
 * Answers { succeeded: true, result } once the transaction has completed (for a write, that's when
 * it's really stored), or { succeeded: false } if anything went wrong along the way.
 *
 * Opening it fresh every time keeps things simple and costs nothing you'd notice: FinTrack only
 * does this at start-up and after a sync. It also means no connection is left to go stale while
 * the phone sleeps.
 */
async function runInSavedStore(mode, makeRequest) {
  const connection = await openConnection();
  if (!connection) return { succeeded: false };

  try {
    return await new Promise((resolve) => {
      const transaction = connection.transaction(STORE_NAME, mode);
      const request = makeRequest(transaction.objectStore(STORE_NAME));
      transaction.oncomplete = () => resolve({ succeeded: true, result: request.result });
      // A failed request aborts its transaction, and so does running out of space, so this one
      // handler covers both.
      transaction.onabort = () => resolve({ succeeded: false });
    });
  } catch {
    // The transaction couldn't even start: the connection was lost, or the data can't be stored as is.
    return { succeeded: false };
  } finally {
    connection.close();
  }
}

/**
 * Opens FinTrack's IndexedDB database, creating it the first time. Answers the open connection, or
 * null if IndexedDB is missing, blocked, or doesn't answer within OPEN_TIMEOUT_MS.
 */
function openConnection() {
  return new Promise((resolve) => {
    let request;
    try {
      request = indexedDB.open(DATABASE_NAME, DATABASE_VERSION);
    } catch {
      resolve(null); // this browser has no IndexedDB, or forbids it here
      return;
    }

    let gaveUp = false;
    const giveUpTimer = setTimeout(() => {
      gaveUp = true;
      resolve(null);
    }, OPEN_TIMEOUT_MS);

    // Runs the very first time (and whenever DATABASE_VERSION goes up). The store holds plain
    // key → value entries, so creating it is all the setting up there is.
    request.onupgradeneeded = () => {
      const connection = request.result;
      if (!connection.objectStoreNames.contains(STORE_NAME)) connection.createObjectStore(STORE_NAME);
    };

    request.onsuccess = () => {
      clearTimeout(giveUpTimer);
      if (gaveUp) request.result.close(); // it answered too late: we've already carried on without it
      else resolve(request.result);
    };

    request.onerror = () => {
      clearTimeout(giveUpTimer);
      resolve(null);
    };
  });
}
