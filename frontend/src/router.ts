import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from './stores/auth'
import type { Role } from './types'
import { appBasePath } from './services/basePath'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    role?: Role | 'ALL'
    permission?: string
    public?: boolean
    patientShell?: boolean
  }
}

const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/workspace' },
  {
    path: '/login',
    name: 'login',
    meta: { title: '统一登录', public: true },
    component: () => import('./views/LoginView.vue'),
  },
  {
    path: '/identity',
    name: 'identity',
    meta: { title: '工作身份选择' },
    component: () => import('./views/IdentitySelect.vue'),
  },
  {
    path: '/workspace',
    name: 'workspace',
    meta: { title: '全流程总览', role: 'ALL', permission: 'workspace:view' },
    component: () => import('./views/WorkspaceView.vue'),
  },
  {
    path: '/patient',
    name: 'patient',
    meta: { title: '患者门户', role: 'PATIENT', permission: 'patient:portal', patientShell: true },
    component: () => import('./views/PatientPortal.vue'),
  },
  {
    path: '/doctor',
    name: 'doctor',
    meta: { title: '门诊医生坐诊台', role: 'DOCTOR', permission: 'outpatient:visit' },
    component: () => import('./views/DoctorClinic.vue'),
  },
  {
    path: '/medical-tech',
    name: 'medical-tech',
    meta: { title: '检查检验工作台', role: 'MEDICAL_TECH', permission: 'medical-tech:task' },
    component: () => import('./views/MedicalTechDesk.vue'),
  },
  {
    path: '/treatment',
    name: 'treatment',
    meta: { title: '门诊处置执行', role: 'TREATMENT', permission: 'treatment:task' },
    component: () => import('./views/TreatmentDesk.vue'),
  },
  {
    path: '/pharmacy',
    name: 'pharmacy',
    meta: { title: '药房发药工作台', role: 'PHARMACY', permission: 'pharmacy:dispense' },
    component: () => import('./views/PharmacyDesk.vue'),
  },
  {
    path: '/cashier',
    name: 'cashier',
    meta: { title: '收费与日结', role: 'CASHIER', permission: 'billing:cashier' },
    component: () => import('./views/CashierDesk.vue'),
  },
  {
    path: '/admin',
    name: 'admin',
    meta: { title: '管理端与AI运营', role: 'ADMIN', permission: 'admin:ops' },
    component: () => import('./views/AdminConsole.vue'),
  },
  {
    path: '/notifications',
    name: 'notifications',
    meta: { title: '实时通知与AI流式', role: 'ALL', permission: 'notifications:view' },
    component: () => import('./views/NotificationCenter.vue'),
  },
  {
    path: '/401',
    name: 'unauthorized',
    meta: { title: '登录失效', public: true },
    component: () => import('./views/SystemState.vue'),
    props: { status: 401 },
  },
  {
    path: '/403',
    name: 'forbidden',
    meta: { title: '权限不足', public: true },
    component: () => import('./views/SystemState.vue'),
    props: { status: 403 },
  },
  {
    path: '/500',
    name: 'server-error',
    meta: { title: '服务异常', public: true },
    component: () => import('./views/SystemState.vue'),
    props: { status: 500 },
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    meta: { title: '页面不存在', public: true },
    component: () => import('./views/SystemState.vue'),
    props: { status: 404 },
  },
]

export const router = createRouter({
  history: createWebHistory(appBasePath),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (!auth.bootstrapped && (!to.meta.public || to.name === 'login')) {
    await auth.restoreSession()
  }
  if (to.meta.public) {
    if (to.name === 'login' && auth.isAuthenticated) {
      return auth.nextLanding()
    }
    return true
  }
  if (!auth.isAuthenticated) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.name !== 'identity' && !auth.activeRole && auth.roles.length > 1) {
    return { path: '/identity', query: { redirect: to.fullPath } }
  }
  if (to.meta.role && to.meta.role !== 'ALL' && !auth.hasRole(to.meta.role)) {
    return '/403'
  }
  if (to.meta.role && to.meta.role !== 'ALL' && !auth.isActiveRoleAllowed(to.meta.role)) {
    return '/403'
  }
  if (to.meta.permission && !auth.hasPermission(to.meta.permission)) {
    return '/403'
  }
  return true
})
