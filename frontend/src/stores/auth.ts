import { defineStore } from "pinia";
import { authApi, patientApi } from "../api/services";
import { apiBaseUrl } from "../api/http";
import { roleOptions, visibleMenus } from "../config/menu";
import type { AuthPermissionDefinition, AuthRoleDefinition, LoginResponse, RoleCode } from "../types";

interface AuthState {
  token: string;
  role: RoleCode;
  roles: RoleCode[];
  username: string;
  displayName: string;
  apiBaseUrl: string;
  expiresAt?: number;
  lastSyncedAt?: number;
}

function defaultState(): AuthState {
  return {
    token: "",
    role: "PATIENT",
    roles: [],
    username: "",
    displayName: "未登录",
    apiBaseUrl
  };
}

const knownRoleCodes = new Set<RoleCode>(roleOptions.map((item) => item.code));
let sessionSync: Promise<void> | undefined;

function normalizeRole(value: unknown, fallback: RoleCode): RoleCode {
  return typeof value === "string" && knownRoleCodes.has(value as RoleCode) ? value as RoleCode : fallback;
}

function normalizeRoles(value: unknown, fallback: RoleCode): RoleCode[] {
  if (!Array.isArray(value)) return [fallback];
  const roles = value
    .map((item) => normalizeRole(item, fallback))
    .filter((item, index, array) => array.indexOf(item) === index);
  return roles.length ? roles : [fallback];
}

function isExpired(state: AuthState) {
  return Boolean(state.expiresAt && Date.now() >= state.expiresAt);
}

function loadState(): AuthState {
  try {
    const saved = localStorage.getItem("cloudclinic.auth");
    if (saved) {
      const parsed = JSON.parse(saved) as Partial<AuthState>;
      const role = normalizeRole(parsed.role, "PATIENT");
      const token = typeof parsed.token === "string" ? parsed.token : "";
      const state = {
        ...defaultState(),
        ...parsed,
        token,
        role,
        roles: normalizeRoles(parsed.roles, role),
        username: typeof parsed.username === "string" ? parsed.username : "",
        displayName: typeof parsed.displayName === "string" ? parsed.displayName : defaultState().displayName,
        apiBaseUrl,
        lastSyncedAt: undefined
      };
      return isExpired(state) ? defaultState() : state;
    }
  } catch {
    // Ignore invalid local storage.
  }
  return defaultState();
}

function expiresAt(data: LoginResponse) {
  return data.expiresIn && data.expiresIn > 0 ? Date.now() + data.expiresIn * 1000 : undefined;
}

function sessionRole(requestedRole: RoleCode, data: LoginResponse): RoleCode {
  const fallback = requestedRole === "ROOT" ? "ADMIN" : requestedRole;
  const activeRole = normalizeRole(data.activeRole, fallback);
  return requestedRole === "ROOT" && activeRole === "ADMIN" ? "ROOT" : activeRole;
}

export const useAuthStore = defineStore("auth", {
  state: (): AuthState => loadState(),
  getters: {
    loggedIn: (state) => Boolean(state.token) && !isExpired(state),
    roleLabel: (state) => roleOptions.find((item) => item.code === state.role)?.label || state.role
  },
  actions: {
    persist() {
      localStorage.setItem("cloudclinic.auth", JSON.stringify(this.$state));
    },
    async login(role: RoleCode, username?: string, password?: string, captchaId?: string, captcha?: string) {
      const option = roleOptions.find((item) => item.code === role) || roleOptions[0];
      if (role === "PATIENT") {
        const data = await patientApi.login(username || option.username, password || option.password, captchaId, captcha);
        this.token = data.accessToken;
        this.role = sessionRole(role, data);
        this.roles = normalizeRoles(data.roles, this.role);
        this.username = data.username || username || option.username;
        this.displayName = option.label;
        this.expiresAt = expiresAt(data);
        this.persist();
        return data;
      }
      const activeRole = role === "ROOT" ? "ADMIN" : role;
      const data = await authApi.login(username || option.username, password || option.password, activeRole, captchaId, captcha);
      this.token = data.accessToken;
      this.role = sessionRole(role, data);
      this.roles = normalizeRoles(data.roles, this.role);
      this.username = data.username || username || option.username;
      this.displayName = roleOptions.find((item) => item.code === this.role)?.label || option.label;
      this.expiresAt = expiresAt(data);
      this.persist();
      return data;
    },
    async adminRoles(): Promise<AuthRoleDefinition[]> {
      return authApi.adminRoles();
    },
    async adminPermissions(): Promise<AuthPermissionDefinition[]> {
      return authApi.adminPermissions();
    },
    async bindAccountRoles(accountId: number, data: Record<string, any>) {
      return authApi.bindAccountRoles(accountId, data);
    },
    async replaceRolePermissions(roleCode: string, permissionCodes: string[], reason: string) {
      return authApi.replaceRolePermissions(roleCode, permissionCodes, reason);
    },
    setSession(role: RoleCode, token: string, username: string, displayName?: string) {
      this.token = token;
      this.role = role;
      this.roles = [role];
      this.username = username;
      this.displayName = displayName || roleOptions.find((item) => item.code === role)?.label || role;
      this.expiresAt = undefined;
      this.lastSyncedAt = undefined;
      this.persist();
    },
    async syncSession(force = false) {
      if (!this.loggedIn) return;
      if (!force && this.lastSyncedAt && Date.now() - this.lastSyncedAt < 30000) return;
      if (sessionSync) return sessionSync;
      sessionSync = authApi.me()
        .then((data) => {
          const activeRole = normalizeRole(data?.activeRole, this.role === "ROOT" ? "ADMIN" : this.role);
          this.role = activeRole;
          this.roles = normalizeRoles(data?.roles, activeRole);
          this.username = typeof data?.username === "string" ? data.username : this.username;
          this.displayName = roleOptions.find((item) => item.code === activeRole)?.label || activeRole;
          this.lastSyncedAt = Date.now();
          this.persist();
        })
        .finally(() => {
          sessionSync = undefined;
        });
      return sessionSync;
    },
    nextLanding() {
      const role = this.role === "ROOT" ? "ADMIN" : this.role;
      return visibleMenus(role).find((item) => item.role === role || (role === "ADMIN" && item.role === "ADMIN"))?.path || "/app/patient-portal";
    },
    canAccessPath(path: string) {
      if (this.role === "ROOT") return path.startsWith("/app/");
      if (path === "/app") return true;
      return visibleMenus(this.role).some((item) => item.path === path);
    },
    logout() {
      this.token = "";
      this.roles = [];
      this.username = "";
      this.displayName = "未登录";
      this.expiresAt = undefined;
      this.lastSyncedAt = undefined;
      this.persist();
    }
  }
});
