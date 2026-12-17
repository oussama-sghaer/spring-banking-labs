import { defineConfig, devices } from '@playwright/test';

// Lab checks for the Angular track: `npm run check:a01` ... `check:a05` (see package.json).
// Starts the mock API (ports 3000/3001) and `ng serve` (4300) unless they already run.
export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  fullyParallel: false,
  workers: 1, // the mock API is one shared state
  retries: 0,
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }]],
  use: { baseURL: 'http://localhost:4300', trace: 'retain-on-failure', ...devices['Desktop Chrome'] },
  webServer: [
    { command: 'node mock-api/server.mjs', url: 'http://localhost:3000/__mock/state', reuseExistingServer: true },
    { command: 'npx ng serve --port 4300', url: 'http://localhost:4300', reuseExistingServer: true, timeout: 180_000 },
  ],
});
