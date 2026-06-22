import { defineStore } from 'pinia'
import { apiPaths, apiRequest, tokenStorage } from '../services/api'
import type { AuthSession, LoginCredentials, Role } from '../types'

const roleLabels: Record<Role, string> = {
  PATIENT: '患者',
  DOCTOR: '门诊医生',
  MEDICAL_TECH: '检查检验医生',
  TREATMENT: '处置执行人员',
  PHARMACY: '药房人员',
  CASHIER: '挂号收费员',
  ADMIN: '管理员',
}

const roleLanding: Record<Role, string> = {
  PATIENT: '/patient',
  DOCTOR: '/doctor',
  MEDICAL_TECH: '/medical-tech',
  TREATMENT: '/treatment',
  PHARMACY: '/pharmacy',
  CASHIER: '/cashier',
  ADMIN: '/workspace',
}

function normalizeSession(payload: Partial<AuthSession> & Record<string, unknown>): AuthSession & { activeRole?: Role } {
  const rawUser = (payload.user || payload) as Record<string, unknown>
  const roles = Array.from(new Set((payload.roles || rawUser.roles || []) as Role[]))
  const activeRole = String(payload.activeRole || rawUser.activeRole || '')
  return {
    accessToken: String(payload.accessToken || ''),
    refreshToken: payload.refreshToken ? String(payload.refreshToken) : undefined,
    user: {
      id: String(rawUser.id || rawUser.accountId || ''),
      account: String(rawUser.account || rawUser.username || rawUser.phone || ''),
      name: String(rawUser.name || rawUser.accountName || rawUser.nickname || rawUser.username || '未命名用户'),
      phone: rawUser.phone ? String(rawUser.phone) : undefined,
      avatar: rawUser.avatar ? String(rawUser.avatar) : undefined,
    },
    roles,
    permissions: ((payload.permissions || rawUser.permissions || []) as string[]).map(String),
    department: payload.department || rawUser.departmentId
      ? {
          id: String((payload.department as { id?: string })?.id || rawUser.departmentId || ''),
          name: String((payload.department as { name?: string })?.name || rawUser.departmentName || '未分配科室'),
        }
      : null,
    tenant: payload.tenant || rawUser.tenant
      ? {
          id: String((payload.tenant as { id?: string })?.id || rawUser.tenant || ''),
          name: String((payload.tenant as { name?: string })?.name || rawUser.tenantName || rawUser.tenant || '默认机构'),
        }
      : null,
    activeRole: roles.includes(activeRole as Role) ? activeRole as Role : undefined,
  }
}

export const useAuthStore = defineStore('auth', {
  state: () => ({
    bootstrapped: false,
    loading: false,
    loginSubmitting: false,
    error: '',
    session: null as AuthSession | null,
    activeRole: null as Role | null,
    traceId: localStorage.getItem('cloudclinic.traceId') || `FE-${new Date().toISOString().slice(11, 19).replaceAll(':', '')}`,
  }),
  getters: {
    isAuthenticated: (state) => Boolean(state.session?.accessToken || tokenStorage.readAccessToken()),
    user: (state) => state.session?.user || null,
    accountName: (state) => state.session?.user.name || '未登录',
    roles: (state) => state.session?.roles || [],
    permissions: (state) => state.session?.permissions || [],
    activeRoleLabel: (state) => state.activeRole ? roleLabels[state.activeRole] : '未选择身份',
    serviceModeLabel: () => '网关服务在线',
    hasMultipleRoles: (state) => (state.session?.roles.length || 0) > 1,
  },
  actions: {
    hasRole(role?: Role | 'ALL') {
      if (!role || role === 'ALL') return true
      return this.roles.includes(role)
    },
    hasPermission(permission?: string) {
      if (!permission) return true
      return this.permissions.includes(permission)
    },
    nextLanding() {
      if (!this.activeRole && this.roles.length > 1) return '/identity'
      const role = this.activeRole || this.roles[0]
      return role ? roleLanding[role] : '/login'
    },
    applySession(session: AuthSession, remember = true) {
      if (!session.accessToken) {
        throw new Error('登录响应缺少 accessToken')
      }
      const activeRole = (session as AuthSession & { activeRole?: Role }).activeRole
      this.session = session
      this.activeRole = activeRole || (session.roles.length === 1 ? session.roles[0] : null)
      this.error = ''
      tokenStorage.writeTokens(session, remember)
      localStorage.setItem('cloudclinic.traceId', this.traceId)
    },
    async login(credentials: LoginCredentials) {
      this.loginSubmitting = true
      this.error = ''
      try {
        const path = credentials.loginType === 'PATIENT' ? apiPaths.patientLogin : apiPaths.staffLogin
        const payload = credentials.loginType === 'PATIENT'
          ? { phone: credentials.account, password: credentials.password, captcha: credentials.captcha, tenant: credentials.tenantId }
          : { username: credentials.account, password: credentials.password, captcha: credentials.captcha, tenant: credentials.tenantId }
        const result = await apiRequest<Record<string, unknown>>({ method: 'post', url: path, data: payload })
        this.applySession(normalizeSession(result), credentials.remember)
      } catch (error) {
        this.error = error instanceof Error ? error.message : '登录失败'
        throw error
      } finally {
        this.loginSubmitting = false
      }
    },
    async restoreSession() {
      if (this.bootstrapped) return
      this.loading = true
      try {
        const token = tokenStorage.readAccessToken()
        if (!token) {
          this.session = null
          this.activeRole = null
          return
        }
        const result = await apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.me })
        const session = normalizeSession({ ...result, accessToken: token, refreshToken: tokenStorage.readRefreshToken() || undefined })
        this.session = session
        this.activeRole = session.activeRole || (session.roles.length === 1 ? session.roles[0] : null)
      } catch {
        this.clearSession()
      } finally {
        this.bootstrapped = true
        this.loading = false
      }
    },
    async selectRole(role: Role) {
      if (!this.roles.includes(role)) {
        throw new Error('当前账号无此工作身份')
      }
      const result = await apiRequest<Partial<AuthSession>>({ method: 'post', url: apiPaths.switchRole, data: { activeRole: role } })
      if (result.accessToken && this.session) {
        this.session.accessToken = result.accessToken
        tokenStorage.writeTokens({ accessToken: result.accessToken, refreshToken: this.session.refreshToken }, Boolean(localStorage.getItem('cloudclinic.refreshToken')))
      }
      if (result.permissions && this.session) this.session.permissions = result.permissions
      if (result.department && this.session) this.session.department = result.department
      if (result.tenant && this.session) this.session.tenant = result.tenant
      this.activeRole = role
    },
    async logout() {
      try {
        if (tokenStorage.readAccessToken()) {
          await apiRequest<void>({ method: 'post', url: apiPaths.logout })
        }
      } finally {
        this.clearSession()
      }
    },
    clearSession() {
      this.session = null
      this.activeRole = null
      this.error = ''
      tokenStorage.clearTokens()
    },
  },
})

export { roleLabels, roleLanding }
