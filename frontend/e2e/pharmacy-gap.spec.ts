import { expect, test } from '@playwright/test'
import { mkdirSync } from 'node:fs'

const screenshotDir = '../deliverables/frontend/screenshots'

async function login(page: import('@playwright/test').Page) {
  await page.goto('/login')
  await page.getByRole('button', { name: '药房端' }).click()
  await page.getByRole('button', { name: '进入工作台' }).click()
  await expect(page).toHaveURL(/\/workspace$/)
}

test('GAP-05 pharmacy page completes dispense and return flow', async ({ page }) => {
  mkdirSync(screenshotDir, { recursive: true })
  await login(page)

  await page.goto('/pharmacy')
  await expect(page.getByRole('heading', { name: '药房端' })).toBeVisible()
  await expect(page.getByTestId('pharmacy-dispense-order-id')).not.toHaveText('-')

  await page.getByTestId('pharmacy-dispense-flow').click()
  await expect(page.getByTestId('pharmacy-dispense-status')).toContainText('DISPENSED')

  await page.getByTestId('pharmacy-return-flow').click()
  await expect(page.getByTestId('pharmacy-return-id')).not.toHaveText('-')
  await expect(page.getByTestId('pharmacy-refund-record-id')).not.toHaveText('-')
  await expect(page.getByTestId('pharmacy-return-status')).toContainText('RETURNED')

  await page.screenshot({ path: `${screenshotDir}/gap05_pharmacy.png`, fullPage: true })
})
