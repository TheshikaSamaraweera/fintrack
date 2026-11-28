import { defineConfig, devices } from '@playwright/test';

/**
 * Mobile smoke test (SPEC §10): onboarding → add expense → see the day result.
 * Needs the API on :8080 (or API_PROXY_TARGET). The PWA is served by `vite preview`, which reuses the
 * dev proxy for /api. Set PW_CHANNEL=chrome to use an installed Chrome instead of Playwright's Chromium.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['github'], ['list']] : 'list',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:4173',
    trace: 'retain-on-failure',
    ...(process.env.PW_CHANNEL ? { channel: process.env.PW_CHANNEL } : {}),
  },
  projects: [{ name: 'mobile', use: { ...devices['Pixel 7'] } }],
  webServer: process.env.E2E_BASE_URL
    ? undefined
    : { command: 'npm run build && npx vite preview --port 4173 --strictPort', port: 4173, reuseExistingServer: true, timeout: 180_000 },
});
