import { expect, test } from '@playwright/test'
import { mkdirSync } from 'node:fs'

const screenshotDir = '../deliverables/frontend/screenshots'

async function login(page: import('@playwright/test').Page) {
  await page.goto('/login')
  await page.getByRole('button', { name: '医技端' }).click()
  await page.getByRole('button', { name: '进入工作台' }).click()
  await expect(page).toHaveURL(/\/workspace$/)
}

test('GAP-04 medical tech page completes task, AI reports, image analysis, and final result', async ({ page }) => {
  mkdirSync(screenshotDir, { recursive: true })
  await login(page)

  await page.goto('/medical-tech')
  await expect(page.getByRole('heading', { name: '医技端' })).toBeVisible()
  await expect(page.getByTestId('medical-tech-task-id')).not.toHaveText('-')

  await page.getByTestId('medical-tech-lifecycle').click()
  await expect(page.getByTestId('medical-tech-task-status')).toContainText('IN_PROGRESS')

  await page.getByTestId('medical-tech-ai-review').click()
  await expect(page.getByTestId('medical-tech-ai-report-id')).not.toHaveText('-')
  await expect(page.getByTestId('medical-tech-ai-record-id')).not.toHaveText('-')
  await expect(page.getByTestId('medical-tech-image-analysis-id')).not.toHaveText('-')
  await expect(page.getByTestId('medical-tech-image-status')).toContainText('MODIFIED_ADOPTED')

  await page.getByTestId('medical-tech-final-result').click()
  await expect(page.getByTestId('medical-tech-final-result-id')).not.toHaveText('-')
  await expect(page.getByTestId('medical-tech-final-status')).toContainText('FINAL_RESULT_CONFIRMED')

  await page.screenshot({ path: `${screenshotDir}/gap04_medical_tech.png`, fullPage: true })
})
