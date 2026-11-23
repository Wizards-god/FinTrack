// Writes down what the WEBSITE's own code answers for the demo database, so the Android app's tests
// can check that the Kotlin port in android/core gives exactly the same numbers.
//
//   node android/tools/export-web-answers.mjs            every section
//   node android/tools/export-web-answers.mjs core       only web-answers/sections/core.mjs
//
// It imports the real modules from public/js (nothing is copied), runs them on public/demo, and
// saves the answers to android/core/build/web-answers/. You rarely need to run it by hand: the tests
// run it first (core/build.gradle.kts), and Gradle runs it again whenever the website's code, the
// demo data or these scripts change. So after changing the website's money logic, just run
//
//   cd android && ./gradlew :core:test
//
// It needs Node.js, and Python for the morning-summary section.
//
// Each file in web-answers/sections is one group of answers, with a matching test class in
// android/core/src/test. To cover a new module, add a section file and a test.

import { readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const SECTIONS_FOLDER = join(dirname(fileURLToPath(import.meta.url)), 'web-answers', 'sections');

const wanted = process.argv.slice(2);
const sectionFiles = readdirSync(SECTIONS_FOLDER).filter((fileName) => fileName.endsWith('.mjs')).sort();

for (const fileName of sectionFiles) {
  const sectionName = fileName.replace(/\.mjs$/, '');
  if (wanted.length && !wanted.includes(sectionName)) continue;

  const section = await import(pathToFileURL(join(SECTIONS_FOLDER, fileName)).href);
  await section.default();
}
