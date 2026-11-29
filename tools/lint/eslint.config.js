// ESLint for the website's code. It lives here, with its own package.json, rather than at the top of
// the repository: Vercel deploys from the top, and a package.json there would change how it builds the site.
// From this folder: npm ci, then npm run lint (it lints public/, with paths relative to the repository).
// GitHub runs it on every push and pull request (.github/workflows/check.yml, the lint job).
import js from '@eslint/js';
import globals from 'globals';

export default [
  { ignores: ['**/node_modules/**', 'tools/lint/**'] },

  js.configs.recommended,

  // The app: ES modules running in the browser.
  {
    files: ['public/js/**/*.js'],
    languageOptions: {
      ecmaVersion: 'latest',
      sourceType: 'module',
      globals: { ...globals.browser },
    },
  },

  // The three small scripts the HTML pages load with a plain <script> tag (not as modules).
  {
    files: ['public/js/fonts.js', 'public/js/theme.js', 'public/js/error-quips.js'],
    languageOptions: { sourceType: 'script' },
  },

  // The service worker.
  {
    files: ['public/sw.js'],
    languageOptions: {
      ecmaVersion: 'latest',
      sourceType: 'script',
      globals: { ...globals.serviceworker },
    },
  },

  {
    rules: {
      // "_" for something deliberately left unused, like an argument a callback has to take, and
      // const { left, ...rest } = thing is the usual way to copy a thing without one of its fields.
      'no-unused-vars': ['error', { argsIgnorePattern: '^_', varsIgnorePattern: '^_', caughtErrors: 'none', ignoreRestSiblings: true }],
    },
  },
];
