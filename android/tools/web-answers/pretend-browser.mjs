// A pretend browser: just enough for the website's modules to load and to ask "am I online?", "am I signed
// in?" and to keep a few things in localStorage. Shared by the sections that run code which needs a browser
// (banners.mjs, failed-edits.mjs). Call installPretendBrowser() before importing or running the website's
// code, and removePretendBrowser() after, so the sections that follow see the plain Node they always did.

/** What localStorage holds, as key → text. */
export const storage = new Map();

export function installPretendBrowser() {
  storage.clear();
  const fakeRoot = { dataset: {}, classList: { add() {}, remove() {}, toggle() {} }, style: {} };
  globalThis.document = { documentElement: fakeRoot, querySelector: () => null, querySelectorAll: () => [], addEventListener() {}, createElement: () => ({ style: {}, classList: { add() {} } }) };
  globalThis.window = globalThis;
  globalThis.localStorage = {
    getItem: (key) => (storage.has(key) ? storage.get(key) : null),
    setItem: (key, value) => storage.set(key, String(value)),
    removeItem: (key) => storage.delete(key),
  };
  globalThis.sessionStorage = globalThis.localStorage;
  globalThis.matchMedia = () => ({ matches: false, addEventListener() {}, addListener() {} });
  Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true, writable: true });
}

export function removePretendBrowser() {
  for (const name of ['document', 'window', 'localStorage', 'sessionStorage', 'matchMedia', 'navigator']) delete globalThis[name];
}
