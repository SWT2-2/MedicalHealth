import axios, { type AxiosRequestConfig } from "axios";
import { ElMessage } from "element-plus";
import type { ApiResult } from "../types";

export type AppRequestConfig = AxiosRequestConfig & {
  skipAuth?: boolean;
  silent?: boolean;
  _retriedAfterRefresh?: boolean;
};

const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || "").replace(/\/$/, "");

export const http = axios.create({
  baseURL: API_BASE_URL,
  timeout: 30000
});

let lastErrorMessage = "";
let lastErrorAt = 0;
let authRefreshHandler: (() => Promise<string | undefined>) | undefined;

const AUTH_SESSION_EXPIRED_CODES = new Set([
  "TOKEN_EXPIRED",
  "TOKEN_REVOKED",
  "PERMISSION_VERSION_EXPIRED",
  "ROLE_SWITCH_REQUIRED"
]);

type StoredAuthState = {
  token?: string;
  refreshToken?: string;
  expiresAt?: number;
};

function readAuthState(): StoredAuthState | undefined {
  try {
    const raw = localStorage.getItem("cloudclinic.auth");
    if (!raw) return undefined;
    return JSON.parse(raw) as StoredAuthState;
  } catch {
    return undefined;
  }
}

function usableToken(state?: StoredAuthState) {
  if (!state?.token) return undefined;
  if (state.expiresAt && Date.now() >= state.expiresAt) return undefined;
  return state.token;
}

function needsRefresh(state?: StoredAuthState) {
  return Boolean(state?.refreshToken) && (!state?.token || Boolean(state.expiresAt && Date.now() + 120000 >= state.expiresAt));
}

export function setAuthRefreshHandler(handler: (() => Promise<string | undefined>) | undefined) {
  authRefreshHandler = handler;
}

function clearStoredAuth() {
  try {
    const raw = localStorage.getItem("cloudclinic.auth");
    if (raw) {
      const state = JSON.parse(raw);
      localStorage.setItem("cloudclinic.auth", JSON.stringify({ ...state, token: "", expiresAt: undefined }));
    }
  } catch {
    localStorage.removeItem("cloudclinic.auth");
  }
  if (typeof window !== "undefined") {
    window.dispatchEvent(new CustomEvent("cloudclinic:auth-expired"));
  }
}

function showError(message: string) {
  const now = Date.now();
  if (message === lastErrorMessage && now - lastErrorAt < 3500) return;
  lastErrorMessage = message;
  lastErrorAt = now;
  ElMessage.error({ message, grouping: true });
}

function errorMessage(error: any) {
  const status = error?.response?.status;
  const code = error?.response?.data?.code;
  const message = error?.response?.data?.message || error?.message || "请求失败";
  if (status === 403 || code === "FORBIDDEN") {
    return message && message !== "无权访问" ? `权限不足：${message}` : "权限不足，当前角色不能执行该操作";
  }
  return message;
}

function shouldClearAuth(error: any) {
  if (error?.response?.status !== 401) return false;
  const code = error?.response?.data?.code;
  if (AUTH_SESSION_EXPIRED_CODES.has(code)) return true;
  const url = String(error?.config?.url || "");
  return code === "AUTH_REQUIRED" && url.startsWith("/api/auth/me");
}

http.interceptors.request.use(async (config) => {
  config.headers = config.headers || {};
  if ((config as AppRequestConfig).skipAuth) {
    delete config.headers.Authorization;
  } else {
    const hasAuthorization = Boolean(config.headers.Authorization || config.headers.authorization);
    if (!hasAuthorization) {
      const state = readAuthState();
      const refreshedToken = needsRefresh(state) && authRefreshHandler
        ? await authRefreshHandler().catch(() => undefined)
        : undefined;
      const token = refreshedToken || usableToken(readAuthState()) || usableToken(state);
      if (token) config.headers.Authorization = `Bearer ${token}`;
    }
  }
  config.headers["X-Trace-Id"] = `web-${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return config;
});

export function idempotency(prefix: string) {
  return `${prefix}-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

export async function request<T>(config: AppRequestConfig) {
  try {
    const response = await http.request<ApiResult<T>>(config);
    const body = response.data;
    if (body.code !== "SUCCESS") {
      throw new Error(body.message || "接口返回失败");
    }
    return body.data;
  } catch (error: any) {
    if (shouldClearAuth(error) && !config.skipAuth && !config._retriedAfterRefresh && authRefreshHandler) {
      const token = await authRefreshHandler().catch(() => undefined);
      if (token && error?.config) {
        const retryConfig = {
          ...error.config,
          headers: {
            ...(error.config.headers || {}),
            Authorization: `Bearer ${token}`
          },
          _retriedAfterRefresh: true
        } as AppRequestConfig;
        return request<T>(retryConfig);
      }
    }
    if (shouldClearAuth(error) && !config.skipAuth) {
      clearStoredAuth();
    }
    const friendlyMessage = errorMessage(error);
    if (friendlyMessage && error instanceof Error) {
      error.message = friendlyMessage;
    }
    if (!config.silent) showError(friendlyMessage);
    throw error;
  }
}

export function withBearer(token?: string, headers: Record<string, string> = {}) {
  return token ? { ...headers, Authorization: `Bearer ${token}` } : headers;
}

export const apiBaseUrl = API_BASE_URL || "same-origin /api";
