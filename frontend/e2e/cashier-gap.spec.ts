import { expect, test } from '@playwright/test'
import { mkdirSync } from 'node:fs'

const screenshotDir = '../deliverables/frontend/screenshots'

async function login(page: import('@playwright/test').Page) {
  await page.goto('/login')
  await page.getByRole('button', { name: '收费员端' }).click()
  await page.getByRole('button', { name: '进入工作台' }).click()
  await expect(page).toHaveURL(/\/workspace$/)
}

test('GAP-06 cashier page completes payment, refunds, invoice, and settlement', async ({ page }) => {
  mkdirSync(screenshotDir, { recursive: true })
  await login(page)

  await page.goto('/cashier')
  await expect(page.getByRole('heading', { name: '收费员端' })).toBeVisible()
  await expect(page.getByTestId('cashier-charge-bill-id')).not.toHaveText('-')

  await page.getByTestId('cashier-payment-invoice-flow').click()
  await expect(page.getByTestId('cashier-bill-status')).toContainText('PAID')
  await expect(page.getByTestId('cashier-payment-record-id')).not.toHaveText('-')
  await expect(page.getByTestId('cashier-invoice-id')).not.toHaveText('-')
  await expect(page.getByTestId('cashier-invoice-printed-count')).toContainText('1')

  await page.getByTestId('cashier-refund-flow').click()
  await expect(page.getByTestId('cashier-refund-id')).not.toHaveText('-')
  await expect(page.getByTestId('cashier-refund-status')).toContainText('SUCCEEDED')
  await expect(page.getByTestId('cashier-refund-rejected-status')).toContainText('REJECTED')
  await expect(page.getByTestId('cashier-refund-manual-status')).toContainText('MANUAL_CLOSED')

  await page.getByTestId('cashier-settlement-flow').click()
  await expect(page.getByTestId('cashier-settlement-id')).not.toHaveText('-')
  await expect(page.getByTestId('cashier-settlement-status')).toContainText('CONFIRMED')
  await expect(page.getByTestId('cashier-settlement-export-format')).toContainText('CSV')

  await page.screenshot({ path: `${screenshotDir}/gap06_cashier.png`, fullPage: true })
})
