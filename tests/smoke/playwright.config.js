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
    // The app's service worker would answer requests itself and hide them from the checks below.
    // It gets a test of its own in smoke.spec.js.
    serviceWorkers: 'block',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  // Two layouts and both themes: the computer layout (sidebar) in dark, the phone layout (tab bar) in light.
  projects: [
    { name: 'computer-dark', use: { ...devices['Desktop Chrome'], colorScheme: 'dark' } },
    { name: 'phone-light', use: { ...devices['Pixel 7'], colorScheme: 'light' } },
  ],
  webServer: {
    command: `python3 tools/serve.py --port ${PORT}`,
    cwd: '../..',
    url: `http://127.0.0.1:${PORT}/about`,
    reuseExistingServer: !process.env.CI,
    timeout: 30_000,
  },
});
