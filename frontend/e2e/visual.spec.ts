import { expect, test, type Page } from '@playwright/test'

type LoginKind = 'staff' | 'patient'

interface VisualRoute {
  name: string
  route: string
  heading: RegExp
  kind: LoginKind
  account: string
  password: string
}

const screenshotDir = process.env.E2E_SCREENSHOT_DIR || '/tmp/medicalhealth-screenshots'

const routes: VisualRoute[] = [
  {
    name: 'patient',
    route: '/patient',
    heading: /请补充本次就诊诉求|患者门户/,
    kind: 'patient',
    account: process.env.E2E_PATIENT_PHONE || '13800000000',
    password: process.env.E2E_PATIENT_PASSWORD || 'password',
  },
  {
    name: 'doctor',
    route: '/doctor',
    heading: /门诊医生坐诊台/,
    kind: 'staff',
    account: process.env.E2E_DOCTOR_USERNAME || 'doctor_demo',
    password: process.env.E2E_DOCTOR_PASSWORD || 'password',
  },
  {
    name: 'medical-tech',
    route: '/medical-tech',
    heading: /检查检验工作台/,
    kind: 'staff',
    account: process.env.E2E_EXAM_DOCTOR_USERNAME || 'exam_doctor_demo',
    password: process.env.E2E_EXAM_DOCTOR_PASSWORD || 'password',
  },
  {
    name: 'cashier',
    route: '/cashier',
    heading: /收费与日结/,
    kind: 'staff',
    account: process.env.E2E_CASHIER_USERNAME || 'cashier_demo',
    password: process.env.E2E_CASHIER_PASSWORD || 'password',
  },
  {
    name: 'admin',
    route: '/admin',
    heading: /管理端与AI运营/,
    kind: 'staff',
    account: process.env.E2E_ADMIN_USERNAME || 'admin_demo',
    password: process.env.E2E_ADMIN_PASSWORD || 'password',
  },
  {
    name: 'notifications',
    route: '/notifications',
    heading: /实时通知与AI流式/,
    kind: 'staff',
    account: process.env.E2E_ADMIN_USERNAME || 'admin_demo',
    password: process.env.E2E_ADMIN_PASSWORD || 'password',
  },
]

async function clearStorage(page: Page) {
  await page.context().clearCookies()
  await page.goto('/login')
  await page.evaluate(() => {
    localStorage.clear()
    sessionStorage.clear()
  })
  await page.goto('/login')
}

async function login(page: Page, route: VisualRoute) {
  await clearStorage(page)
  if (route.kind === 'patient') {
    await page.getByText('患者账号').click()
    await page.getByPlaceholder('请输入手机号').fill(route.account)
  } else {
    await page.getByText('院内账号').click()
    await page.getByPlaceholder('请输入账号').fill(route.account)
  }
  await page.getByPlaceholder('请输入密码').fill(route.password)
  await page.getByPlaceholder('请输入验证码').fill('7K4D')
  await page.getByRole('button', { name: /^登录$/ }).click()
  await page.waitForLoadState('networkidle').catch(() => undefined)
}

test.describe('live visual smoke coverage', () => {
  for (const route of routes) {
    test(`${route.name} page captures from live backend`, async ({ page }) => {
      await login(page, route)
      await page.goto(route.route)
      await expect(page).not.toHaveURL(/\/(login|401|403|500)(?:[/?#]|$)/)
      await expect(page.getByRole('heading', { name: route.heading }).first()).toBeVisible({ timeout: 30000 })
      await page.screenshot({ path: `${screenshotDir}/${route.name}.png`, fullPage: true })
    })
  }

  test('patient mobile viewport captures from live backend', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 })
    await login(page, {
      name: 'patient-mobile',
      route: '/patient',
      heading: /请补充本次就诊诉求|患者门户/,
      kind: 'patient',
      account: process.env.E2E_PATIENT_PHONE || '13800000000',
      password: process.env.E2E_PATIENT_PASSWORD || 'password',
    })
    await page.goto('/patient')
    await expect(page.getByRole('heading', { name: /请补充本次就诊诉求|患者门户/ }).first()).toBeVisible({ timeout: 30000 })
    await page.screenshot({ path: `${screenshotDir}/patient-mobile.png`, fullPage: true })
  })
})
