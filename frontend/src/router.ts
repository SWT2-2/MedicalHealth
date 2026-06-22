import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from './stores/auth'

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    redirect: '/workspace',
  },
  {
    path: '/login',
    name: 'login',
    meta: { title: '登录' },
    component: () => import('./views/LoginView.vue'),
  },
  {
    path: '/workspace',
    name: 'workspace',
    meta: { title: '全流程总览', role: 'ALL' },
    component: () => import('./views/WorkspaceView.vue'),
  },
  {
    path: '/patient',
    name: 'patient',
    meta: { title: '患者移动端', role: 'PATIENT' },
    component: () => import('./views/PatientPortal.vue'),
  },
  {
    path: '/doctor',
    name: 'doctor',
    meta: { title: '门诊医生坐诊台', role: 'DOCTOR' },
    component: () => import('./views/DoctorClinic.vue'),
  },
  {
    path: '/medical-tech',
    name: 'medical-tech',
    meta: { title: '检查检验工作台', role: 'MEDICAL_TECH' },
    component: () => import('./views/MedicalTechDesk.vue'),
  },
  {
    path: '/treatment',
    name: 'treatment',
    meta: { title: '门诊处置执行', role: 'TREATMENT' },
    component: () => import('./views/TreatmentDesk.vue'),
  },
  {
    path: '/pharmacy',
    name: 'pharmacy',
    meta: { title: '药房发药工作台', role: 'PHARMACY' },
    component: () => import('./views/PharmacyDesk.vue'),
  },
  {
    path: '/cashier',
    name: 'cashier',
    meta: { title: '收费与日结', role: 'CASHIER' },
    component: () => import('./views/CashierDesk.vue'),
  },
  {
    path: '/admin',
    name: 'admin',
    meta: { title: '管理端与AI运营', role: 'ADMIN' },
    component: () => import('./views/AdminConsole.vue'),
  },
  {
    path: '/notifications',
    name: 'notifications',
    meta: { title: '实时通知与AI流式', role: 'ALL' },
    component: () => import('./views/NotificationCenter.vue'),
  },
]

export const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.name !== 'login' && !auth.isAuthenticated) {
    return '/login'
  }
  const role = to.meta.role
  if (role && role !== 'ALL' && auth.activeRole !== role && auth.activeRole !== 'ADMIN') {
    return '/workspace'
  }
  return true
})
