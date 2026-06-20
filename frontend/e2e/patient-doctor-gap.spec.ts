import { expect, test } from '@playwright/test'
import { mkdirSync } from 'node:fs'

const screenshotDir = '../deliverables/frontend/screenshots'

async function login(page: import('@playwright/test').Page) {
  await page.goto('/login')
  await page.getByRole('button', { name: '患者端' }).click()
  await page.getByRole('button', { name: '进入工作台' }).click()
  await expect(page).toHaveURL(/\/workspace$/)
}

test('GAP-02 patient portal and GAP-03 doctor clinic complete one browser journey', async ({ page }) => {
  await login(page)
  mkdirSync(screenshotDir, { recursive: true })

  await page.goto('/patient')
  await expect(page.getByRole('heading', { name: '患者端' })).toBeVisible()
  await page.getByTestId('patient-intake').click()
  await expect(page.getByTestId('patient-id')).not.toHaveText('-')
  await expect(page.getByTestId('session-id')).not.toHaveText('-')
  await expect(page.getByTestId('triage-ai-record')).not.toHaveText('-')

  await page.getByTestId('patient-register-pay').click()
  await expect(page.getByTestId('patient-registration-id')).not.toHaveText('-')
  await expect(page.getByTestId('patient-queue-ticket-id')).not.toHaveText('-')
  await expect(page.getByTestId('patient-queue-status')).toContainText(/WAITING|未入队/)
  await page.screenshot({ path: `${screenshotDir}/gap02_patient_portal.png`, fullPage: true })

  await page.getByRole('button', { name: '医生端' }).click()
  await expect(page.getByRole('heading', { name: '医生端' })).toBeVisible()
  await page.getByTestId('doctor-reception').click()
  await expect(page.getByTestId('doctor-visit-case-id')).not.toHaveText('-')

  await page.getByTestId('doctor-clinical-plan').click()
  await expect(page.getByTestId('doctor-ai-record-id')).not.toHaveText('-')

  await page.getByTestId('doctor-prescription-record').click()
  await expect(page.getByTestId('doctor-prescription-id')).not.toHaveText('-')
  await expect(page.getByTestId('doctor-medical-record-id')).not.toHaveText('-')
  await expect(page.getByTestId('doctor-archive-status')).toContainText('ARCHIVED')
  await page.screenshot({ path: `${screenshotDir}/gap03_doctor_clinic.png`, fullPage: true })

  await page.getByRole('button', { name: '患者端' }).click()
  await page.getByRole('button', { name: '同步' }).click()
  await expect(page.getByTestId('patient-prescription-id')).not.toHaveText('-')
  await expect(page.getByTestId('patient-medical-record-id')).not.toHaveText('-')
  await page.screenshot({ path: `${screenshotDir}/gap02_patient_follow_up.png`, fullPage: true })
})
