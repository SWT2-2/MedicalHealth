import { expect, test, type Page, type TestInfo } from '@playwright/test'

type LoginKind = 'staff' | 'patient'

interface AccountRoute {
  title: string
  route: string
  heading: RegExp
  kind: LoginKind
  account: string
  password: string
}

const accounts = {
  admin: { account: process.env.E2E_ADMIN_USERNAME || 'admin_demo', password: process.env.E2E_ADMIN_PASSWORD || 'password' },
  doctor: { account: process.env.E2E_DOCTOR_USERNAME || 'doctor_demo', password: process.env.E2E_DOCTOR_PASSWORD || 'password' },
  patient: { account: process.env.E2E_PATIENT_PHONE || '13800000000', password: process.env.E2E_PATIENT_PASSWORD || 'password' },
  examDoctor: { account: process.env.E2E_EXAM_DOCTOR_USERNAME || 'exam_doctor_demo', password: process.env.E2E_EXAM_DOCTOR_PASSWORD || 'password' },
  labDoctor: { account: process.env.E2E_LAB_DOCTOR_USERNAME || 'lab_doctor_demo', password: process.env.E2E_LAB_DOCTOR_PASSWORD || 'password' },
  treatment: { account: process.env.E2E_TREATMENT_USERNAME || 'treatment_demo', password: process.env.E2E_TREATMENT_PASSWORD || 'password' },
  pharmacy: { account: process.env.E2E_PHARMACY_USERNAME || 'pharmacy_demo', password: process.env.E2E_PHARMACY_PASSWORD || 'password' },
  cashier: { account: process.env.E2E_CASHIER_USERNAME || 'cashier_demo', password: process.env.E2E_CASHIER_PASSWORD || 'password' },
}

const protectedRoutes: AccountRoute[] = [
  { title: 'workspace', route: '/workspace', heading: /全流程总览/, kind: 'staff', ...accounts.admin },
  { title: 'admin', route: '/admin', heading: /管理端与AI运营/, kind: 'staff', ...accounts.admin },
  { title: 'doctor', route: '/doctor', heading: /门诊医生坐诊台/, kind: 'staff', ...accounts.doctor },
  { title: 'patient', route: '/patient', heading: /请补充本次就诊诉求|患者门户/, kind: 'patient', ...accounts.patient },
  { title: 'medical-tech-exam', route: '/medical-tech', heading: /检查检验工作台/, kind: 'staff', ...accounts.examDoctor },
  { title: 'medical-tech-lab', route: '/medical-tech', heading: /检查检验工作台/, kind: 'staff', ...accounts.labDoctor },
  { title: 'treatment', route: '/treatment', heading: /门诊处置执行/, kind: 'staff', ...accounts.treatment },
  { title: 'pharmacy', route: '/pharmacy', heading: /药房发药工作台/, kind: 'staff', ...accounts.pharmacy },
  { title: 'cashier', route: '/cashier', heading: /收费与日结/, kind: 'staff', ...accounts.cashier },
  { title: 'notifications', route: '/notifications', heading: /实时通知与AI流式/, kind: 'staff', ...accounts.admin },
]

function installApiFailureGuard(page: Page, testInfo: TestInfo) {
  const failures: string[] = []
  const ignored = [/\/api\/ai\/stream-sessions\/not-exist/, /\/actuator\/health/]

  page.on('response', (response) => {
    const url = response.url()
    if (!url.includes('/api/') || ignored.some((pattern) => pattern.test(url))) return
    if (response.status() >= 400) failures.push(`${response.status()} ${response.request().method()} ${url}`)
  })

  page.on('requestfailed', (request) => {
    const url = request.url()
    if (url.includes('/api/')) failures.push(`REQUEST_FAILED ${request.method()} ${url}: ${request.failure()?.errorText || 'unknown'}`)
  })

  return async () => {
    await testInfo.attach('api-failures', {
      body: failures.length ? failures.join('\n') : 'none',
      contentType: 'text/plain',
    })
    expect(failures).toEqual([])
  }
}

async function clearStorage(page: Page) {
  await page.context().clearCookies()
  await page.goto('/login')
  await page.evaluate(() => {
    localStorage.clear()
    sessionStorage.clear()
    window.dispatchEvent(new Event('storage'))
  })
  await page.goto('/login')
}

async function login(page: Page, route: AccountRoute) {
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

async function openProtectedRoute(page: Page, route: AccountRoute) {
  await login(page, route)
  await page.goto(route.route)
  await expect(page).not.toHaveURL(/\/(login|401|403|500)(?:[/?#]|$)/)
  await expect(page.getByRole('heading', { name: route.heading }).first()).toBeVisible({ timeout: 30000 })
}

test.describe('live frontend routing and API integration', () => {
  test('public login and system state pages render without API mocks', async ({ page }, testInfo) => {
    const assertNoApiFailures = installApiFailureGuard(page, testInfo)

    await page.goto('/login')
    await expect(page.getByRole('heading', { name: /智慧云脑诊疗平台/ })).toBeVisible()
    await page.getByRole('button', { name: '新患者建档' }).click()
    await expect(page.getByText('提交建档')).toBeVisible()

    await page.goto('/401')
    await expect(page.getByRole('heading', { name: '登录已失效' })).toBeVisible()
    await page.goto('/403')
    await expect(page.getByRole('heading', { name: '权限不足' })).toBeVisible()
    await page.goto('/500')
    await expect(page.getByRole('heading', { name: '服务异常' })).toBeVisible()
    await page.goto('/not-found-page-xyz')
    await expect(page.getByRole('heading', { name: '页面不存在' })).toBeVisible()

    await assertNoApiFailures()
  })

  for (const route of protectedRoutes) {
    test(`${route.title} opens with real login and live APIs`, async ({ page }, testInfo) => {
      const assertNoApiFailures = installApiFailureGuard(page, testInfo)

      await openProtectedRoute(page, route)
      await expect(page.locator('body')).not.toContainText('请求处理失败')
      await expect(page.locator('body')).not.toContainText('权限接口不可用')

      await assertNoApiFailures()
    })
  }
})
