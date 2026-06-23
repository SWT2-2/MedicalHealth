import { defineConfig, devices } from '@playwright/test'

const port = Number(process.env.FRONTEND_PORT || 5173)
const externalBaseURL = process.env.PLAYWRIGHT_BASE_URL || process.env.FRONTEND_URL
const baseURL = externalBaseURL || `http://127.0.0.1:${port}`

export default defineConfig({
  testDir: './e2e',
  timeout: 60000,
  fullyParallel: false,
  reporter: [
    ['list'],
    ['html', { outputFolder: process.env.PLAYWRIGHT_HTML_REPORT || '/tmp/medicalhealth-playwright-report', open: 'never' }],
  ],
  use: {
    baseURL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  webServer: externalBaseURL ? undefined : {
    command: `npm run dev -- --host 127.0.0.1 --port ${port}`,
    url: baseURL,
    reuseExistingServer: true,
    timeout: 120000,
  },
  projects: [
    { name: 'chromium', use: { ...devices['Desktop Chrome'] } },
  ],
})
