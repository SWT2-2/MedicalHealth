import { createRouter, createWebHistory } from 'vue-router'
import LoginView from '@/views/LoginView.vue'
import RegisterView from '@/views/RegisterView.vue'
import WorkspaceView from '@/views/WorkspaceView.vue'
import PatientPortalView from '@/views/patient/PatientPortalView.vue'
import DoctorClinicView from '@/views/doctor/DoctorClinicView.vue'
import MedicalTechView from '@/views/medical-tech/MedicalTechView.vue'
import TreatmentView from '@/views/treatment/TreatmentView.vue'
import PharmacyView from '@/views/pharmacy/PharmacyView.vue'
import CashierView from '@/views/cashier/CashierView.vue'
import AdminConsoleView from '@/views/admin/AdminConsoleView.vue'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/workspace' },
    { path: '/login', component: LoginView },
    { path: '/register', component: RegisterView },
    { path: '/workspace', component: WorkspaceView, meta: { requiresAuth: true } },
    { path: '/patient', component: PatientPortalView, meta: { requiresAuth: true, roles: ['PATIENT'] } },
    { path: '/doctor', component: DoctorClinicView, meta: { requiresAuth: true, roles: ['DOCTOR'] } },
    { path: '/medical-tech', component: MedicalTechView, meta: { requiresAuth: true, roles: ['MEDICAL_TECH', 'EXAM_DOCTOR', 'LAB_DOCTOR'] } },
    { path: '/treatment', component: TreatmentView, meta: { requiresAuth: true, roles: ['TREATMENT'] } },
    { path: '/pharmacy', component: PharmacyView, meta: { requiresAuth: true, roles: ['PHARMACY'] } },
    { path: '/cashier', component: CashierView, meta: { requiresAuth: true, roles: ['CASHIER'] } },
    { path: '/admin', component: AdminConsoleView, meta: { requiresAuth: true, roles: ['ADMIN'] } },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  await auth.restore()
  if (to.meta.requiresAuth && !auth.isAuthenticated) {
    return '/login'
  }
  if (to.path === '/login' && auth.isAuthenticated) {
    return '/workspace'
  }
  const allowedRoles = to.meta.roles as string[] | undefined
  if (allowedRoles?.length && !allowedRoles.includes(auth.activeRole)) {
    return '/workspace'
  }
  return true
})

export default router
