// The website smoke test: opens every page of the demo in a headless browser (see smoke.spec.js).
// It runs the site with tools/serve.py, the same local server as serve.sh, which reads vercel.json
// for its page addresses and headers, so the pages are served as on fintrack.parjanya.me.
import { defineConfig, devices } from '@playwright/test';

const PORT = 8484;

export default defineConfig({
  testDir: '.',
  timeout: 60_000,
  fullyParallel: true,
  forbidOnly: !!process.env.CI,
  retries: 0, // a flaky page is a finding, not something to retry away
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }], ['github']] : [['list']],
  use: {
    baseURL: `http://127.0.0.1:${PORT}`,
    // Service workers stay on, as for a real visitor. Each test starts in a fresh browser profile, so
    // the page's first load still comes from the server and every check sees it. (Blocking them makes
    // Playwright's own code log a false CSP error for Google Fonts on every page.)
    serviceWorkers: 'allow',
    // The pages fade and grow in; without this, axe could read text halfway through a fade and report
    // a contrast problem only some of the time. Both stylesheets already honour this setting.
    reducedMotion: 'reduce',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  // Two layouts and both themes: the computer layout (sidebar) in dark, the phone layout (tab bar) in light.
  projects: [
    { name: 'computer-dark', use: { ...devices['Desktop Chrome'], colorScheme: 'dark' } },
    { name: 'phone-light', use: { ...devices['Pixel 7'], colorScheme: 'light' } },
  ],
  webServer: {
    command: `${process.platform === 'win32' ? 'python' : 'python3'} tools/serve.py --port ${PORT}`,
    cwd: '../..',
    url: `http://127.0.0.1:${PORT}/about`,
    reuseExistingServer: !process.env.CI,
    timeout: 30_000,
  },
});
