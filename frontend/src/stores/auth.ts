import { defineStore } from 'pinia'
import { authApi, patientCompatApi } from '@/api/modules'
import type { AuthMeResponse, LoginResponse, PermissionResponse, RoleCode } from '@/api/types'

interface AuthState {
  profile?: LoginResponse
  restored: boolean
}

const DEFAULT_ROLES: RoleCode[] = [
  'PATIENT',
  'DOCTOR',
  'EXAM_DOCTOR',
  'LAB_DOCTOR',
  'MEDICAL_TECH',
  'TREATMENT',
  'PHARMACY',
  'CASHIER',
  'ADMIN',
]

function stringify(value?: string | number) {
  return value === undefined || value === null ? undefined : String(value)
}

export const useAuthStore = defineStore('auth', {
  state: (): AuthState => ({ restored: false }),
  getters: {
    isAuthenticated: (state) => Boolean(state.profile?.accessToken),
    activeRole: (state): RoleCode => state.profile?.activeRole ?? 'PATIENT',
    roles: (state): RoleCode[] => state.profile?.roles ?? DEFAULT_ROLES,
    displayName: (state) => state.profile?.displayName ?? localStorage.getItem('clinic.displayName') ?? '演示账号',
  },
  actions: {
    async restore() {
      if (this.restored) return
      const token = localStorage.getItem('clinic.accessToken')
      if (!token) {
        this.clearLocalSession()
        this.restored = true
        return
      }
      try {
        const refreshToken = localStorage.getItem('clinic.refreshToken') ?? undefined
        await this.persistAndHydrate({
          accessToken: token,
          refreshToken,
          activeRole: (localStorage.getItem('clinic.role') as RoleCode | null) ?? 'PATIENT',
          roles: DEFAULT_ROLES,
        })
      } catch {
        this.clearLocalSession()
      } finally {
        this.restored = true
      }
    },
    persist(profile: LoginResponse) {
      this.profile = profile
      localStorage.setItem('clinic.accessToken', profile.accessToken)
      if (profile.refreshToken) {
        localStorage.setItem('clinic.refreshToken', profile.refreshToken)
      }
      localStorage.setItem('clinic.role', profile.activeRole)
      if (profile.accountId) {
        localStorage.setItem('clinic.accountId', profile.accountId)
      }
      if (profile.displayName) {
        localStorage.setItem('clinic.displayName', profile.displayName)
      }
    },
    async login(role: RoleCode, username: string, password: string) {
      const tokenResponse = role === 'PATIENT'
        ? await patientCompatApi.login(username, password)
        : await authApi.login({ username, password, loginType: 'STAFF', activeRole: role })
      await this.persistAndHydrate(tokenResponse)
    },
    async switchRole(role: RoleCode) {
      const tokenResponse = await authApi.switchRole(role)
      await this.persistAndHydrate({
        ...tokenResponse,
        refreshToken: tokenResponse.refreshToken ?? this.profile?.refreshToken ?? localStorage.getItem('clinic.refreshToken') ?? undefined,
      })
    },
    async logout() {
      try {
        if (this.profile?.accessToken || localStorage.getItem('clinic.accessToken')) {
          await authApi.logout()
        }
      } catch {
        // Local logout must complete even if backend refresh-token revocation is unavailable.
      } finally {
        this.clearLocalSession()
      }
    },
    clearLocalSession() {
      this.profile = undefined
      localStorage.removeItem('clinic.accessToken')
      localStorage.removeItem('clinic.refreshToken')
      localStorage.removeItem('clinic.role')
      localStorage.removeItem('clinic.accountId')
      localStorage.removeItem('clinic.displayName')
    },
    async persistAndHydrate(tokenResponse: LoginResponse) {
      this.persist({
        ...tokenResponse,
        accountId: tokenResponse.accountId ?? localStorage.getItem('clinic.accountId') ?? undefined,
        displayName: tokenResponse.displayName ?? localStorage.getItem('clinic.displayName') ?? undefined,
      })
      const [me, permissionResponse] = await Promise.all([
        authApi.me(),
        authApi.permissions(),
      ])
      this.persist(this.buildProfile(tokenResponse, me, permissionResponse))
    },
    buildProfile(tokenResponse: LoginResponse, me: AuthMeResponse, permissions: PermissionResponse): LoginResponse {
      return {
        ...tokenResponse,
        activeRole: me.activeRole,
        roles: me.roles.length ? me.roles : tokenResponse.roles,
        accountId: String(me.accountId),
        username: me.username,
        displayName: me.username,
        patientId: stringify(me.patientId),
        staffId: stringify(me.staffId),
        departmentId: stringify(me.departmentId),
        profileId: stringify(me.profileId),
        tenant: me.tenant,
        accountStatus: me.accountStatus,
        permissions: permissions.permissions,
        permissionsVersion: permissions.permissionsVersion ?? me.permissionsVersion,
        tokenVersion: me.tokenVersion,
      }
    },
  },
})
