import { expect, test } from '@playwright/test'

const screenshotDir = '../deliverables/frontend/screenshots'

test('mature frontend visual sweep across core workspaces', async ({ page }) => {
  await page.goto('/login')
  await expect(page.getByRole('heading', { name: '智慧云脑诊疗平台' })).toBeVisible()
  await page.waitForTimeout(450)
  await page.screenshot({ path: `${screenshotDir}/frontend_login.png`, fullPage: true })

  await page.getByRole('button', { name: /管理员/ }).click()
  await expect(page.getByRole('heading', { name: '全流程总览' })).toBeVisible()
  await page.waitForTimeout(650)
  await page.screenshot({ path: `${screenshotDir}/frontend_workspace.png`, fullPage: true })

  for (const [path, heading, shot] of [
    ['/patient', '患者移动端', 'frontend_patient.png'],
    ['/doctor', '门诊医生坐诊台', 'frontend_doctor.png'],
    ['/medical-tech', '检查检验工作台', 'frontend_medical_tech.png'],
    ['/treatment', '门诊处置执行', 'frontend_treatment.png'],
    ['/cashier', '收费与日结', 'frontend_cashier.png'],
    ['/pharmacy', '药房发药工作台', 'frontend_pharmacy.png'],
    ['/admin', '管理端与AI运营', 'frontend_admin.png'],
    ['/notifications', '实时通知与AI流式', 'frontend_notifications.png'],
  ]) {
    await page.goto(path)
    await expect(page.getByRole('heading', { name: heading })).toBeVisible()
    await page.waitForTimeout(650)
    await page.screenshot({ path: `${screenshotDir}/${shot}`, fullPage: true })
  }
})

test('polished shell interaction states', async ({ page }) => {
  await page.goto('/login')
  await page.getByRole('button', { name: /管理员/ }).click()
  await expect(page.getByRole('heading', { name: '全流程总览' })).toBeVisible()
  await page.waitForTimeout(650)

  await page.getByPlaceholder('搜索页面、岗位或流程').fill('药房')
  await expect(page.getByRole('button', { name: /药房发药/ })).toBeVisible()
  await page.screenshot({ path: `${screenshotDir}/frontend_command_search.png`, fullPage: true })

  await page.getByTitle('收起导航').click()
  await page.waitForTimeout(350)
  await page.screenshot({ path: `${screenshotDir}/frontend_collapsed_shell.png`, fullPage: true })

  await page.setViewportSize({ width: 390, height: 844 })
  await page.goto('/patient')
  await expect(page.getByRole('heading', { name: '患者移动端' })).toBeVisible()
  await page.waitForTimeout(650)
  await page.screenshot({ path: `${screenshotDir}/frontend_mobile_patient.png`, fullPage: true })
})
