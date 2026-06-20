import { defineConfig, devices } from '@playwright/test'

const port = Number(process.env.FRONTEND_PORT ?? 15173)
const baseURL = process.env.PLAYWRIGHT_BASE_URL ?? `http://127.0.0.1:${port}`
const apiBaseUrl = process.env.VITE_API_BASE_URL ?? 'http://localhost:8080'
const mockFlag = process.env.VITE_ENABLE_MOCKS === 'true' ? ' VITE_ENABLE_MOCKS=true' : ''

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: {
    timeout: 10_000,
  },
  reporter: [
    ['list'],
    ['html', { outputFolder: '../deliverables/frontend/playwright-report', open: 'never' }],
    ['json', { outputFile: '../deliverables/frontend/gap02_gap03_playwright_results.json' }],
  ],
  use: {
    baseURL,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  webServer: {
    command: `VITE_API_BASE_URL=${apiBaseUrl}${mockFlag} npm run dev -- --port ${port}`,
    url: baseURL,
    reuseExistingServer: true,
    timeout: 120_000,
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
})
