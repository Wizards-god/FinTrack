// The website's verse list as plain JSON, for two things: the app's own copy
// (app/src/main/assets/verses.json, refreshed by "gradlew updateAppCopies") and the test that checks
// that copy still matches (WebsiteCopiesTest.kt).

import { importWebModule, save } from '../lib.mjs';

export default async function exportVerses() {
  const { VERSES } = await importWebModule('data/verses.js');
  save('verses.json', VERSES);
}
