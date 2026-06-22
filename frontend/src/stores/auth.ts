import { defineStore } from 'pinia'
import { apiPaths, apiRequest, tokenStorage } from '../services/api'
import type { AuthSession, LoginCredentials, Role } from '../types'

const roleLabels: Record<Role, string> = {
  PATIENT: '患者',
  DOCTOR: '门诊医生',
  MEDICAL_TECH: '检查检验医生',
  EXAM_DOCTOR: '检查医生',
  LAB_DOCTOR: '检验医生',
  TREATMENT: '处置执行人员',
  PHARMACY: '药房人员',
  CASHIER: '挂号收费员',
  ADMIN: '管理员',
}

const roleLanding: Record<Role, string> = {
  PATIENT: '/patient',
  DOCTOR: '/doctor',
  MEDICAL_TECH: '/medical-tech',
  EXAM_DOCTOR: '/medical-tech',
  LAB_DOCTOR: '/medical-tech',
  TREATMENT: '/treatment',
  PHARMACY: '/pharmacy',
  CASHIER: '/cashier',
  ADMIN: '/workspace',
}

const compatibleRoles: Partial<Record<Role, Role[]>> = {
  MEDICAL_TECH: ['MEDICAL_TECH', 'EXAM_DOCTOR', 'LAB_DOCTOR'],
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
      patientId: rawUser.patientId ? String(rawUser.patientId) : undefined,
      staffId: rawUser.staffId ? String(rawUser.staffId) : undefined,
      departmentId: rawUser.departmentId ? String(rawUser.departmentId) : undefined,
      profileId: rawUser.profileId ? String(rawUser.profileId) : undefined,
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

const permissionFallbackByRole: Record<Role, string[]> = {
  PATIENT: ['menu.patient', 'patient:portal', 'notifications:view'],
  DOCTOR: ['menu.doctor', 'workspace:view', 'outpatient:visit', 'notifications:view'],
  MEDICAL_TECH: ['menu.medical-tech', 'medical-tech:task', 'notifications:view'],
  EXAM_DOCTOR: ['menu.medical-tech', 'medical-tech:task', 'notifications:view'],
  LAB_DOCTOR: ['menu.medical-tech', 'medical-tech:task', 'notifications:view'],
  TREATMENT: ['menu.treatment', 'treatment:task', 'notifications:view'],
  PHARMACY: ['menu.pharmacy', 'pharmacy:dispense', 'notifications:view'],
  CASHIER: ['menu.cashier', 'billing:cashier', 'notifications:view'],
  ADMIN: ['menu.admin', 'workspace:view', 'admin:ops', 'notifications:view'],
}

const permissionAliases: Record<string, string[]> = {
  'menu.patient': ['patient:portal'],
  'menu.doctor': ['workspace:view', 'outpatient:visit', 'notifications:view'],
  'menu.medical-tech': ['medical-tech:task'],
  'menu.treatment': ['treatment:task'],
  'menu.pharmacy': ['pharmacy:dispense'],
  'menu.cashier': ['billing:cashier'],
  'menu.admin': ['workspace:view', 'admin:ops', 'notifications:view'],
}

function expandPermissions(permissions: string[], roles: Role[]) {
  const expanded = new Set(permissions)
  permissions.forEach((permission) => {
    permissionAliases[permission]?.forEach((alias) => expanded.add(alias))
  })
  roles.forEach((role) => {
    if (expanded.has(`menu.${role.toLowerCase().replace('_', '-')}`)) {
      permissionFallbackByRole[role].forEach((permission) => expanded.add(permission))
    }
  })
  if (roles.includes('EXAM_DOCTOR') || roles.includes('LAB_DOCTOR')) {
    if (expanded.has('menu.medical-tech') || expanded.has('medical-tech:task')) {
      permissionFallbackByRole.MEDICAL_TECH.forEach((permission) => expanded.add(permission))
    }
  }
  return Array.from(expanded)
}

function acceptedRoles(role: Role) {
  return compatibleRoles[role] || [role]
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
      return acceptedRoles(role).some((acceptedRole) => this.roles.includes(acceptedRole))
    },
    isActiveRoleAllowed(role?: Role | 'ALL') {
      if (!role || role === 'ALL') return true
      return Boolean(this.activeRole && acceptedRoles(role).includes(this.activeRole))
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
    async hydratePermissions() {
      if (!this.session) return
      try {
        const result = await apiRequest<{ activeRole?: Role; permissions?: string[] }>({ method: 'get', url: apiPaths.permissions })
        this.session.permissions = expandPermissions((result.permissions || []).map(String), this.session.roles)
        if (result.activeRole && this.session.roles.includes(result.activeRole)) this.activeRole = result.activeRole
      } catch {
        this.session.permissions = expandPermissions(this.session.permissions, this.session.roles)
        if (!this.session.permissions.length && this.activeRole) {
          this.session.permissions = [...permissionFallbackByRole[this.activeRole]]
        }
      }
    },
    async hydrateCurrentUser() {
      if (!this.session) return
      try {
        const result = await apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.me })
        const session = normalizeSession({
          ...result,
          accessToken: this.session.accessToken,
          refreshToken: this.session.refreshToken,
          permissions: this.session.permissions,
        })
        this.session.user = session.user
        this.session.department = session.department
        this.session.tenant = session.tenant
        this.session.roles = session.roles.length ? session.roles : this.session.roles
        this.activeRole = session.activeRole || this.activeRole
      } catch {
        // Login already succeeded; context hydration can be retried by restoreSession.
      }
    },
    async login(credentials: LoginCredentials) {
      this.loginSubmitting = true
      this.error = ''
      try {
        const path = credentials.loginType === 'PATIENT' ? apiPaths.patientLogin : apiPaths.staffLogin
        const payload = credentials.loginType === 'PATIENT'
          ? { username: credentials.account, password: credentials.password, captcha: credentials.captcha, tenant: credentials.tenantId }
          : { username: credentials.account, password: credentials.password, captcha: credentials.captcha, tenant: credentials.tenantId, loginType: credentials.loginType }
        const result = await apiRequest<Record<string, unknown>>({ method: 'post', url: path, data: payload })
        this.applySession(normalizeSession(result), credentials.remember)
        await this.hydrateCurrentUser()
        await this.hydratePermissions()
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
        await this.hydratePermissions()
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
      const result = await apiRequest<Partial<AuthSession>>({ method: 'post', url: apiPaths.switchRole, data: { targetRole: role } })
      if (result.accessToken && this.session) {
        this.session.accessToken = result.accessToken
        tokenStorage.writeTokens({ accessToken: result.accessToken, refreshToken: this.session.refreshToken }, Boolean(localStorage.getItem('cloudclinic.refreshToken')))
      }
      if (result.permissions && this.session) this.session.permissions = result.permissions
      if (result.department && this.session) this.session.department = result.department
      if (result.tenant && this.session) this.session.tenant = result.tenant
      this.activeRole = role
      await this.hydratePermissions()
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
