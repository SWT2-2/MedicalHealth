import { defineStore } from 'pinia'
import type { Role } from '../types'
import { apiRequest } from '../services/api'

const roleLabels: Record<Role, string> = {
  PATIENT: '患者',
  DOCTOR: '门诊医生',
  MEDICAL_TECH: '检查检验医生',
  TREATMENT: '处置执行人员',
  PHARMACY: '药房人员',
  CASHIER: '挂号收费员',
  ADMIN: '管理员',
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    isAuthenticated: localStorage.getItem('cloudclinic.auth') === '1',
    activeRole: (localStorage.getItem('cloudclinic.role') as Role) || 'ADMIN',
    accountName: localStorage.getItem('cloudclinic.account') || '演示管理员',
    token: localStorage.getItem('cloudclinic.token') || 'demo.jwt.token',
    traceId: localStorage.getItem('cloudclinic.traceId') || `FE-${new Date().toISOString().slice(11, 19).replaceAll(':', '')}`,
    demoMode: import.meta.env.VITE_DEMO_MODE !== 'false',
  }),
  getters: {
    activeRoleLabel: (state) => roleLabels[state.activeRole],
  },
  actions: {
    async login(role: Role) {
      const fallback = {
        accessToken: `demo.${role.toLowerCase()}.token`,
        accountName: roleLabels[role],
        activeRole: role,
      }
      const path = role === 'PATIENT' ? '/api/patient/login' : '/api/auth/login'
      const result = await apiRequest(path === '/api/patient/login'
        ? { method: 'post', url: path, data: { phone: '13800000000', password: 'demo123456' } }
        : { method: 'post', url: path, data: { username: role.toLowerCase(), password: 'demo123456', activeRole: role } },
      fallback)
      this.isAuthenticated = true
      this.activeRole = (result.activeRole || role) as Role
      this.accountName = result.accountName || roleLabels[role]
      this.token = result.accessToken || fallback.accessToken
      this.traceId = `FE-${crypto.randomUUID().slice(0, 8).toUpperCase()}`
      localStorage.setItem('cloudclinic.auth', '1')
      localStorage.setItem('cloudclinic.role', this.activeRole)
      localStorage.setItem('cloudclinic.account', this.accountName)
      localStorage.setItem('cloudclinic.token', this.token)
      localStorage.setItem('cloudclinic.traceId', this.traceId)
    },
    switchRole(role: Role) {
      this.activeRole = role
      this.accountName = roleLabels[role]
      localStorage.setItem('cloudclinic.role', role)
      localStorage.setItem('cloudclinic.account', this.accountName)
    },
    logout() {
      this.isAuthenticated = false
      localStorage.removeItem('cloudclinic.auth')
      localStorage.removeItem('cloudclinic.token')
    },
  },
})
