import { expect, test, type Page } from '@playwright/test'

const screenshotDir = '../capture_pictures'

type Role =
  | 'PATIENT'
  | 'DOCTOR'
  | 'MEDICAL_TECH'
  | 'TREATMENT'
  | 'PHARMACY'
  | 'CASHIER'
  | 'ADMIN'

const allPermissions = [
  'workspace:view',
  'patient:portal',
  'outpatient:visit',
  'medical-tech:task',
  'treatment:task',
  'pharmacy:dispense',
  'billing:cashier',
  'admin:ops',
  'notifications:view',
]

const business = {
  patient: { id: 'P10001', name: '林晨', gender: '女', age: 32, phone: '13910001000', allergy: '青霉素' },
  overview: {
    visitCaseId: 'VC202606220001',
    chiefComplaint: '咳嗽、低热三天，夜间胸闷，既往有药物过敏史。',
    initialConsultation: '生命体征平稳，咽部充血，双肺呼吸音粗。',
    diagnosis: '急性上呼吸道感染',
    patient: { id: 'P10001', name: '林晨', gender: '女', age: 32, allergy: '青霉素' },
    registration: {
      id: 'REG202606220001',
      chargeBillId: 'BILL202606220001',
      payment: 'PAID',
      department: '呼吸与感染门诊',
      doctor: '陈岚',
      time: '2026-06-22 09:30',
    },
    triage: {
      recordId: 'TR202606220001',
      department: '呼吸与感染门诊',
      urgency: 'MEDIUM',
      reason: '症状持续三天并伴胸闷，建议呼吸专科评估。',
      recommendedDoctor: '陈岚',
      ragHits: ['成人急性咳嗽路径', '发热分诊规范'],
    },
    orders: [
      { id: 'MO-1', type: 'LAB_TEST', name: '血常规 + CRP', payment: 'PAID', status: 'RESULT_READY' },
      { id: 'MO-2', type: 'TREATMENT', name: '雾化吸入', payment: 'PAID', status: 'COMPLETED' },
    ],
    prescription: {
      id: 'RX202606220001',
      template: '成人急性呼吸道感染方案',
      status: 'CONFIRMED',
      aiReviewId: 'AIR-20260622-09',
      risk: 'LOW',
      items: [
        { name: '氨溴索口服液', dose: '10ml', frequency: 'tid', days: 5 },
        { name: '布地奈德雾化液', dose: '1mg', frequency: 'bid', days: 3 },
      ],
    },
    archive: {
      status: 'READY',
      readiness: 'READY_WITH_WARNINGS',
      warnings: ['缺少患者电子签名'],
      recordId: 'MR202606220001',
    },
  },
  queue: [
    { id: 'Q1', no: 'A016', patient: '林晨', department: '呼吸与感染门诊', status: 'CALLED', eta: '2min' },
    { id: 'Q2', no: 'A017', patient: '周宁', department: '呼吸与感染门诊', status: 'WAITING', eta: '8min' },
  ],
  bills: [{ id: 'BILL202606220001', amount: 286.5, paidAmount: 286.5, invoiceNo: 'INV202606220008', settlementStatus: 'OPEN', refundStatus: 'NONE' }],
  pharmacy: [{ id: 'DO202606220001', orderId: 'DO202606220001', status: 'READY', prepareLine: '窗口 3 待核对', returnStatus: 'NONE', items: [
    { name: '氨溴索口服液', dose: '10ml', frequency: 'tid', days: 5 },
    { name: '布地奈德雾化液', dose: '1mg', frequency: 'bid', days: 3 },
  ] }],
  medicalTech: [{ id: 'MT202606220001', status: 'RESULT_READY', collectionStatus: 'COLLECTED', aiReport: '炎症指标轻度升高，建议结合临床症状复核。', finalResult: 'WBC 10.2x10^9/L，CRP 18mg/L。', imageAnalysis: '胸片未见明显实变影。' }],
  treatment: [{ id: 'TT202606220001', status: 'IN_PROGRESS', record: '已完成第一次雾化，患者耐受良好。', manualReview: 'NONE' }],
  notifications: [
    { notificationId: 1007, cursor: 1007, title: '检验结果已回流', content: '血常规与 CRP 结果完成，门诊医生端可查看。', severity: 'SUCCESS', status: 'UNREAD', businessType: 'MEDICAL_RESULT_COMPLETED', businessId: 'MT202606220001', primaryTopic: 'DOCTOR', topics: ['DOCTOR'], createdAt: '2026-06-22T09:42:00', version: 1 },
    { notificationId: 1006, cursor: 1006, title: '处方审核完成', content: 'AI 审核结果为低风险，医生可确认处方。', severity: 'INFO', status: 'READ', businessType: 'PRESCRIPTION_REVIEW', businessId: 'RX202606220001', primaryTopic: 'DOCTOR', topics: ['DOCTOR'], createdAt: '2026-06-22T09:36:00', version: 1 },
  ],
  aiRecords: [
    { aiRecordId: 1, aiRecordNo: 'AI202606220001', scene: 'TRIAGE', businessObjectType: 'VISIT', businessObjectId: 'VC202606220001', promptVersion: 'v4.3', mode: 'STREAM', status: 'COMPLETED', ragHit: true, completedAt: '2026-06-22T09:12:00', streamSessionNo: 'SS202606220001' },
    { aiRecordId: 2, aiRecordNo: 'AI202606220002', scene: 'PRESCRIPTION_REVIEW', businessObjectType: 'PRESCRIPTION', businessObjectId: 'RX202606220001', promptVersion: 'v5.1', mode: 'SYNC', status: 'COMPLETED', ragHit: true, completedAt: '2026-06-22T09:36:00' },
  ],
  templates: [
    { id: 1, scenario: 'TRIAGE', templateVersion: 'v4.3', title: '预问诊分诊模板', active: true, status: 'PUBLISHED', activeVersion: 'v4.3', latestVersion: 'v4.3', owner: 'admin', updatedAt: '2026-06-22T09:00:00', versionNote: '更新发热路径' },
    { id: 2, scenario: 'PRESCRIPTION_REVIEW', templateVersion: 'v5.1', title: '处方审核模板', active: true, status: 'PUBLISHED', activeVersion: 'v5.1', latestVersion: 'v5.1', owner: 'admin', updatedAt: '2026-06-22T09:10:00', versionNote: '补充过敏规则' },
  ],
}

function envelope(data: unknown) {
  return { code: 'SUCCESS', message: 'ok', data, traceId: 'PW-CAPTURE', timestamp: '2026-06-22T10:00:00' }
}

function session(roles: Role[], permissions = allPermissions, activeRole?: Role) {
  return {
    accessToken: `jwt-${roles.join('-').toLowerCase()}`,
    refreshToken: 'refresh-token',
    user: { id: 'U10001', account: 'linchen', name: roles.includes('PATIENT') ? '林晨' : '赵医生', phone: '13910001000' },
    roles,
    activeRole,
    permissions,
    department: { id: 'D01', name: roles.includes('PHARMACY') ? '中心药房' : '呼吸与感染门诊' },
    tenant: { id: 'MAIN', name: '云诊疗总院' },
  }
}

async function routeApi(page: Page, currentSession = session(['ADMIN', 'DOCTOR', 'PHARMACY'], allPermissions)) {
  let activeSession = currentSession
  await page.unroute('**/api/**').catch(() => undefined)
  await page.unroute('**/ws/notifications**').catch(() => undefined)
  await page.addInitScript(() => {
    window.__CLOUDCLINIC_DISABLE_WS__ = true
  })
  await page.route('**/ws/notifications**', (route) => route.abort())
  await page.route('**/api/**', async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    const method = request.method()
    const path = url.pathname
    const ok = (data: unknown) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(envelope(data)) })

    if (path === '/api/auth/login' && method === 'POST') return ok(activeSession)
    if (path === '/api/patient/login' && method === 'POST') {
      activeSession = session(['PATIENT'], ['patient:portal', 'notifications:view'], 'PATIENT')
      return ok(activeSession)
    }
    if (path === '/api/auth/me') return ok(activeSession)
    if (path === '/api/auth/permissions') return ok({ activeRole: activeSession.activeRole, permissions: activeSession.permissions })
    if (path === '/api/auth/refresh') return ok({ ...activeSession, accessToken: `${activeSession.accessToken}-refreshed` })
    if (path === '/api/auth/logout') return ok({})
    if (path === '/api/auth/switch-role' && method === 'POST') {
      const body = JSON.parse(request.postData() || '{}')
      activeSession = { ...activeSession, activeRole: body.activeRole || body.targetRole }
      return ok(activeSession)
    }

    if (path === '/api/patient/profile' || path === '/api/patient/info') return ok(business.patient)
    if (path === '/api/outpatient/doctor/visit-overviews') return ok([business.overview])
    if (path === '/api/registrations/queue') return ok(business.queue)
    if (path === '/api/billing/charge-bills') return ok(business.bills)
    if (path === '/api/pharmacy/queue') return ok(business.pharmacy)
    if (path === '/api/medical-tech/tasks/mine') return ok(business.medicalTech)
    if (path === '/api/treatment/tasks/mine') return ok(business.treatment)
    if (path === '/api/notifications') return ok(business.notifications)
    if (path === '/api/notifications/pull') return ok({ nextCursor: 1007, hasMore: false, notifications: business.notifications })
    if (path === '/api/notifications/read') return ok(business.notifications.map((item) => ({ ...item, status: 'READ' })))
    if (path === '/api/ai/records') return ok(business.aiRecords)
    if (path === '/api/ai/prompt-templates') return ok(business.templates)
    if (path === '/api/ai/stream-sessions/SS202606220001') return ok({ streamSessionNo: 'SS202606220001', status: 'COMPLETED', streamAccessToken: 'read-token', nextSequence: 3, finalResult: '完成', chunks: [] })
    if (path === '/api/ai/stream-sessions/SS202606220001/fragments') return ok({ streamSessionNo: 'SS202606220001', fragments: [
      { sequenceNo: 1, eventType: 'message', content: '读取主诉与过敏史', finalChunk: false },
      { sequenceNo: 2, eventType: 'message', content: '完成分诊建议', finalChunk: true },
    ], nextSequence: 3, hasMore: false, terminalStatus: 'COMPLETED' })
    if (path === '/api/ops/targets') return ok(['auth-service', 'outpatient-service', 'billing-service', 'notification-service'])
    if (path === '/api/ops/events/outbox' || path === '/api/ops/events/inbox' || path === '/api/ops/events/dead-letters') return ok({ stream: path.split('/').pop()?.toUpperCase(), degraded: false, services: [
      { serviceName: 'outpatient-service', stream: 'OUTBOX', status: 'OK', data: [], message: 'ok' },
      { serviceName: 'notification-service', stream: 'INBOX', status: 'OK', data: [], message: 'ok' },
    ] })
    if (method === 'POST' || method === 'PUT' || method === 'PATCH') return ok({})

    return route.fulfill({ status: 404, contentType: 'application/json', body: JSON.stringify({ code: 'NOT_FOUND', message: path }) })
  })
}

async function login(page: Page, type: 'staff' | 'patient' = 'staff') {
  await page.goto('/login')
  if (type === 'patient') {
    await page.getByText('患者账号').click()
    await page.getByPlaceholder('请输入手机号').fill('13910001000')
  } else {
    await page.getByPlaceholder('请输入账号').fill('doctor01')
  }
  await page.getByPlaceholder('请输入密码').fill('SecurePass!2026')
  await page.getByPlaceholder('请输入验证码').fill('7K4D')
  await page.getByRole('button', { name: '登录' }).click()
}

async function clearStorage(page: Page) {
  await page.evaluate(() => {
    localStorage.removeItem('cloudclinic.accessToken')
    localStorage.removeItem('cloudclinic.refreshToken')
    sessionStorage.removeItem('cloudclinic.accessToken')
    sessionStorage.removeItem('cloudclinic.refreshToken')
  })
}

async function waitForNotifications(page: Page) {
  await expect(page.getByRole('heading', { name: '实时通知与AI流式' })).toBeVisible()
  await expect(page.getByText('检验结果已回流')).toBeVisible()
}

test.describe('公共页面', () => {
  test('登录、建档与身份选择', async ({ page }) => {
    await routeApi(page)
    await page.goto('/login')
    await expect(page.getByRole('heading', { name: '智慧云脑诊疗平台' })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/01-login.png`, fullPage: true })

    await page.getByRole('button', { name: '新患者建档' }).click()
    await expect(page.getByText('提交建档')).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/02-register.png`, fullPage: true })

    await page.getByText('患者账号').click()
    await expect(page.getByPlaceholder('请输入手机号')).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/03-login-patient.png`, fullPage: true })

    await page.getByText('院内账号').click()
    await login(page)
    await expect(page.getByRole('heading', { name: '选择本次工作身份' })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/04-identity-select.png`, fullPage: true })
  })

  test('系统状态页 401 403 500 404', async ({ page }) => {
    await routeApi(page)
    await page.goto('/401')
    await expect(page.getByRole('heading', { name: '登录已失效' })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/05-401.png`, fullPage: true })

    await page.goto('/403')
    await expect(page.getByRole('heading', { name: '权限不足' })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/06-403.png`, fullPage: true })

    await page.goto('/500')
    await expect(page.getByRole('heading', { name: '服务异常' })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/07-500.png`, fullPage: true })

    await page.goto('/not-found-page-xyz')
    await expect(page.getByRole('heading', { name: '页面不存在' })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/public/08-404.png`, fullPage: true })
  })
})

test.describe('患者端', () => {
  test('患者门户桌面与移动端', async ({ page }) => {
    await routeApi(page, session(['PATIENT'], ['patient:portal', 'notifications:view'], 'PATIENT'))
    await login(page, 'patient')
    await expect(page.getByRole('heading', { name: /林晨.*请补充本次就诊诉求/ })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/patient/01-portal-desktop.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/patient/02-notifications.png`, fullPage: true })

    await page.setViewportSize({ width: 390, height: 844 })
    await clearStorage(page)
    await login(page, 'patient')
    await expect(page.getByRole('heading', { name: /林晨.*请补充本次就诊诉求/ })).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/patient/03-portal-mobile.png`, fullPage: true })
  })
})

test.describe('门诊医生端', () => {
  test('门诊医生坐诊台与全流程总览', async ({ page }) => {
    await routeApi(page, session(['DOCTOR'], allPermissions, 'DOCTOR'))
    await login(page)
    await expect(page.getByRole('heading', { name: '门诊医生坐诊台' })).toBeVisible()
    await expect(page.getByText('林晨').first()).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/doctor/01-clinic.png`, fullPage: true })

    await page.goto('/workspace')
    await expect(page.getByRole('heading', { name: '全流程总览' })).toBeVisible()
    await expect(page.getByText('林晨').first()).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/doctor/02-workspace.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/doctor/03-notifications.png`, fullPage: true })
  })
})

test.describe('检查检验端', () => {
  test('检查检验工作台', async ({ page }) => {
    await routeApi(page, session(['MEDICAL_TECH'], allPermissions, 'MEDICAL_TECH'))
    await login(page)
    await expect(page.getByRole('heading', { name: '检查检验工作台' })).toBeVisible()
    await expect(page.getByText('MT202606220001')).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/medical_tech/01-desk.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/medical_tech/02-notifications.png`, fullPage: true })
  })
})

test.describe('处置执行端', () => {
  test('门诊处置执行', async ({ page }) => {
    await routeApi(page, session(['TREATMENT'], allPermissions, 'TREATMENT'))
    await login(page)
    await expect(page.getByRole('heading', { name: '门诊处置执行' })).toBeVisible()
    await expect(page.getByText('TT202606220001')).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/treatment/01-desk.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/treatment/02-notifications.png`, fullPage: true })
  })
})

test.describe('药房端', () => {
  test('药房发药工作台', async ({ page }) => {
    await routeApi(page, session(['PHARMACY'], allPermissions, 'PHARMACY'))
    await login(page)
    await expect(page.getByRole('heading', { name: '药房发药工作台' })).toBeVisible()
    await expect(page.getByText('DO202606220001')).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/pharmacy/01-desk.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/pharmacy/02-notifications.png`, fullPage: true })
  })
})

test.describe('收费端', () => {
  test('收费与日结', async ({ page }) => {
    await routeApi(page, session(['CASHIER'], allPermissions, 'CASHIER'))
    await login(page)
    await expect(page.getByRole('heading', { name: '收费与日结' })).toBeVisible()
    await expect(page.getByText('BILL202606220001')).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/cashier/01-desk.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/cashier/02-notifications.png`, fullPage: true })
  })
})

test.describe('管理员端', () => {
  test('全流程总览、管理端与AI运营、通知', async ({ page }) => {
    await routeApi(page, session(['ADMIN'], allPermissions, 'ADMIN'))
    await login(page)
    await expect(page.getByRole('heading', { name: '全流程总览' })).toBeVisible()
    await expect(page.getByText('auth-service').first()).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/admin/01-workspace.png`, fullPage: true })

    await page.goto('/admin')
    await expect(page.getByRole('heading', { name: '管理端与AI运营' })).toBeVisible()
    await expect(page.getByText('TRIAGE').first()).toBeVisible()
    await page.screenshot({ path: `${screenshotDir}/admin/02-admin-console.png`, fullPage: true })

    await page.goto('/notifications')
    await waitForNotifications(page)
    await page.screenshot({ path: `${screenshotDir}/admin/03-notifications.png`, fullPage: true })
  })
})
