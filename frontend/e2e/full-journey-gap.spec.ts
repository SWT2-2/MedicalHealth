import { expect, test } from '@playwright/test'
import { mkdirSync } from 'node:fs'

const screenshotDir = '../deliverables/frontend/screenshots'

async function login(page: import('@playwright/test').Page) {
  await page.goto('/login')
  await page.getByRole('button', { name: '患者端' }).click()
  await page.getByRole('button', { name: '进入工作台' }).click()
  await expect(page).toHaveURL(/\/workspace$/)
}

async function textOf(page: import('@playwright/test').Page, testId: string) {
  return (await page.getByTestId(testId).innerText()).trim()
}

test('GAP-09 full browser E2E links outpatient journey, finance, pharmacy, admin, AI stream, and notifications', async ({ page }) => {
  test.setTimeout(120_000)
  mkdirSync(screenshotDir, { recursive: true })
  await login(page)

  await page.goto('/patient')
  await page.getByTestId('patient-intake').click()
  await expect(page.getByTestId('patient-id')).not.toHaveText('-')
  await expect(page.getByTestId('session-id')).not.toHaveText('-')
  await expect(page.getByTestId('triage-ai-record')).not.toHaveText('-')
  const patientId = await textOf(page, 'patient-id')
  const triageAiRecordId = await textOf(page, 'triage-ai-record')

  await page.getByTestId('patient-register-pay').click()
  await expect(page.getByTestId('patient-registration-id')).not.toHaveText('-')
  await expect(page.getByTestId('patient-queue-ticket-id')).not.toHaveText('-')
  const registrationId = await textOf(page, 'patient-registration-id')
  const queueTicketId = await textOf(page, 'patient-queue-ticket-id')

  await page.goto('/doctor')
  await page.getByTestId('doctor-reception').click()
  await expect(page.getByTestId('doctor-visit-case-id')).not.toHaveText('-')
  const visitCaseId = await textOf(page, 'doctor-visit-case-id')

  await page.getByTestId('doctor-clinical-plan').click()
  await expect(page.getByTestId('doctor-ai-record-id')).not.toHaveText('-')
  const diagnosisAiRecordId = await textOf(page, 'doctor-ai-record-id')

  await page.getByTestId('doctor-prescription-record').click()
  await expect(page.getByTestId('doctor-prescription-id')).not.toHaveText('-')
  await expect(page.getByTestId('doctor-medical-record-id')).not.toHaveText('-')
  await expect(page.getByTestId('doctor-archive-status')).toContainText('ARCHIVED')
  const prescriptionId = await textOf(page, 'doctor-prescription-id')
  const medicalRecordId = await textOf(page, 'doctor-medical-record-id')
  await page.screenshot({ path: `${screenshotDir}/gap09_clinical_journey.png`, fullPage: true })

  await page.goto('/medical-tech')
  await expect(page.getByTestId('medical-tech-task-id')).not.toHaveText('-')
  const medicalTechTaskId = await textOf(page, 'medical-tech-task-id')
  await page.getByTestId('medical-tech-lifecycle').click()
  await expect(page.getByTestId('medical-tech-task-status')).toContainText('IN_PROGRESS')
  await page.getByTestId('medical-tech-ai-review').click()
  await expect(page.getByTestId('medical-tech-ai-report-id')).not.toHaveText('-')
  await expect(page.getByTestId('medical-tech-image-analysis-id')).not.toHaveText('-')
  await page.getByTestId('medical-tech-final-result').click()
  await expect(page.getByTestId('medical-tech-final-result-id')).not.toHaveText('-')
  await expect(page.getByTestId('medical-tech-final-status')).toContainText('FINAL_RESULT_CONFIRMED')
  await page.screenshot({ path: `${screenshotDir}/gap09_medtech_result.png`, fullPage: true })

  await page.goto('/cashier')
  await expect(page.getByTestId('cashier-charge-bill-id')).not.toHaveText('-')
  const chargeBillId = await textOf(page, 'cashier-charge-bill-id')
  await page.getByTestId('cashier-payment-invoice-flow').click()
  await expect(page.getByTestId('cashier-bill-status')).toContainText('PAID')
  await expect(page.getByTestId('cashier-payment-record-id')).not.toHaveText('-')
  await expect(page.getByTestId('cashier-invoice-id')).not.toHaveText('-')
  await page.getByTestId('cashier-refund-flow').click()
  await expect(page.getByTestId('cashier-refund-status')).toContainText('SUCCEEDED')
  await page.getByTestId('cashier-settlement-flow').click()
  await expect(page.getByTestId('cashier-settlement-status')).toContainText('CONFIRMED')
  await expect(page.getByTestId('cashier-settlement-export-format')).toContainText('CSV')

  await page.goto('/pharmacy')
  await expect(page.getByTestId('pharmacy-dispense-order-id')).not.toHaveText('-')
  const dispenseOrderId = await textOf(page, 'pharmacy-dispense-order-id')
  await page.getByTestId('pharmacy-dispense-flow').click()
  await expect(page.getByTestId('pharmacy-dispense-status')).toContainText('DISPENSED')
  await page.getByTestId('pharmacy-return-flow').click()
  await expect(page.getByTestId('pharmacy-return-status')).toContainText('RETURNED')
  await expect(page.getByTestId('pharmacy-refund-record-id')).not.toHaveText('-')
  await page.screenshot({ path: `${screenshotDir}/gap09_finance_pharmacy.png`, fullPage: true })

  await page.goto('/admin')
  await page.getByTestId('admin-catalog-flow').click()
  await expect(page.getByTestId('admin-department-id')).not.toHaveText('-')
  await page.getByTestId('admin-knowledge-flow').click()
  await expect(page.getByTestId('admin-rag-hit')).toContainText('true')
  await page.getByTestId('admin-schedule-flow').click()
  await expect(page.getByTestId('admin-schedule-status')).toContainText('APPLIED')
  await page.getByTestId('admin-ops-flow').click()
  await expect(page.getByTestId('admin-ops-target-count')).not.toHaveText('0')
  await page.screenshot({ path: `${screenshotDir}/gap09_admin_ai_ops.png`, fullPage: true })

  await page.goto('/workspace')
  await page.getByTestId('workspace-module-ai').click()
  await page.getByRole('textbox', { name: /输入.*相关上下文/ }).fill(
    `patientId=${patientId}; registrationId=${registrationId}; queueTicketId=${queueTicketId}; visitCaseId=${visitCaseId}; prescriptionId=${prescriptionId}; chargeBillId=${chargeBillId}; dispenseOrderId=${dispenseOrderId}; medicalTechTaskId=${medicalTechTaskId}; triageAiRecordId=${triageAiRecordId}; diagnosisAiRecordId=${diagnosisAiRecordId}; medicalRecordId=${medicalRecordId}`,
  )
  await page.getByTestId('ai-stream-generate').click()
  await expect(page.getByTestId('ai-stream-output')).toContainText('RAG 命中')
  await expect(page.getByTestId('ai-stream-status')).toContainText('READY')
  await page.screenshot({ path: `${screenshotDir}/gap09_ai_stream.png`, fullPage: true })

  await page.getByTestId('workspace-module-notices').click()
  await expect(page.getByText('/ws/notifications')).toBeVisible()
  await expect(page.getByText('/api/notifications/pull')).toBeVisible()
  await page.getByTestId('notification-open').first().click()
  await expect(page.getByTestId('notification-connection').first()).toContainText(/WebSocket 已连接|重连中|离线/)
  await page.getByTestId('notification-pull').first().click()
  await expect(page.getByTestId('notification-row').first()).toBeVisible()
  await page.getByTestId('notification-mark-read').first().click()
  await page.screenshot({ path: `${screenshotDir}/gap09_notification_center.png`, fullPage: true })
})
