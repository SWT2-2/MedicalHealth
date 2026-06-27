import { defineStore } from "pinia";
import { authApi, patientApi } from "../api/services";
import { apiBaseUrl } from "../api/http";
import { roleOptions, visibleMenus } from "../config/menu";
import type { AuthPermissionDefinition, AuthRoleDefinition, RoleCode } from "../types";

interface AuthState {
  token: string;
  role: RoleCode;
  username: string;
  displayName: string;
  apiBaseUrl: string;
}

function loadState(): AuthState {
  try {
    const saved = localStorage.getItem("cloudclinic.auth");
    if (saved) return JSON.parse(saved);
  } catch {
    // Ignore invalid local storage.
  }
  return {
    token: "",
    role: "PATIENT",
    username: "",
    displayName: "未登录",
    apiBaseUrl
  };
}

export const useAuthStore = defineStore("auth", {
  state: (): AuthState => loadState(),
  getters: {
    loggedIn: (state) => Boolean(state.token),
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
        this.role = role;
        this.username = username || option.username;
        this.displayName = option.label;
        this.persist();
        return data;
      }
      const activeRole = role === "ROOT" ? "ADMIN" : role;
      const data = await authApi.login(username || option.username, password || option.password, activeRole, captchaId, captcha);
      this.token = data.accessToken;
      this.role = role;
      this.username = username || option.username;
      this.displayName = option.label;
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
      this.username = username;
      this.displayName = displayName || roleOptions.find((item) => item.code === role)?.label || role;
      this.persist();
    },
    nextLanding() {
      const role = this.role === "ROOT" ? "ADMIN" : this.role;
      return visibleMenus(role).find((item) => item.role === role || (role === "ADMIN" && item.role === "ADMIN"))?.path || "/app/patient-portal";
    },
    logout() {
      this.token = "";
      this.username = "";
      this.displayName = "未登录";
      this.persist();
    }
  }
});
