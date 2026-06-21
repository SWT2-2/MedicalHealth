import { expect, test } from '@playwright/test'
import { mkdirSync } from 'node:fs'

const screenshotDir = '../deliverables/frontend/screenshots'

async function login(page: import('@playwright/test').Page) {
  await page.goto('/login')
  await page.getByRole('button', { name: /admin_demo/ }).click()
  await page.getByRole('button', { name: '进入工作台' }).click()
  await expect(page).toHaveURL(/\/workspace$/)
}

test('GAP-07 admin page completes catalog, knowledge, schedule AI, permissions, and ops', async ({ page }) => {
  mkdirSync(screenshotDir, { recursive: true })
  await login(page)

  await page.goto('/admin')
  await expect(page.getByRole('heading', { name: '管理端' })).toBeVisible()

  await page.getByTestId('admin-catalog-flow').click()
  await expect(page.getByTestId('admin-department-id')).not.toHaveText('-')
  await expect(page.getByTestId('admin-staff-id')).not.toHaveText('-')
  await expect(page.getByTestId('admin-doctor-profile-id')).not.toHaveText('-')
  await expect(page.getByTestId('admin-permission-count')).not.toHaveText('0')

  await page.getByTestId('admin-knowledge-flow').click()
  await expect(page.getByTestId('admin-knowledge-document-id')).not.toHaveText('-')
  await expect(page.getByTestId('admin-embedding-job-no')).not.toHaveText('-')
  await expect(page.getByTestId('admin-index-version')).not.toHaveText('-')
  await expect(page.getByTestId('admin-rag-hit')).toContainText('true')

  await page.getByTestId('admin-schedule-flow').click()
  await expect(page.getByTestId('admin-schedule-draft-id')).not.toHaveText('-')
  await expect(page.getByTestId('admin-schedule-status')).toContainText('APPLIED')

  await page.getByTestId('admin-ops-flow').click()
  await expect(page.getByTestId('admin-ops-target-count')).not.toHaveText('0')

  await page.screenshot({ path: `${screenshotDir}/gap07_admin.png`, fullPage: true })
})
