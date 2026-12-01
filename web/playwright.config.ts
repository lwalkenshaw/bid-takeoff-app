import { defineConfig } from '@playwright/test';

/**
 * End-to-end tests against the running stack (docker compose up), in the Chrome that is already
 * installed: nothing is mocked, including the Keycloak login.
 *
 *   docker compose up -d --build && ./scripts/smoke-test.sh && (cd web && npm run e2e)
 *
 * The smoke test goes first because it uploads the sample documents these tests look at.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 180_000,
  expect: { timeout: 20_000 },
  retries: 0,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: process.env['WEB_URL'] ?? 'http://localhost:4200',
    channel: 'chrome',
    viewport: { width: 1440, height: 900 },
    screenshot: 'only-on-failure',
    trace: 'retain-on-failure',
  },
  outputDir: 'e2e-results',
});
