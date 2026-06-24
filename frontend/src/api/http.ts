import axios, { type AxiosRequestConfig } from "axios";
import { ElMessage } from "element-plus";
import type { ApiResult } from "../types";

const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || "").replace(/\/$/, "");

export const http = axios.create({
  baseURL: API_BASE_URL,
  timeout: 30000
});

function readAuthToken() {
  try {
    const raw = localStorage.getItem("cloudclinic.auth");
    return raw ? JSON.parse(raw).token as string | undefined : undefined;
  } catch {
    return undefined;
  }
}

http.interceptors.request.use((config) => {
  const token = config.headers?.Authorization ? undefined : readAuthToken();
  if (token) config.headers.Authorization = `Bearer ${token}`;
  config.headers["X-Trace-Id"] = `web-${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return config;
});

export function idempotency(prefix: string) {
  return `${prefix}-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

export async function request<T>(config: AxiosRequestConfig) {
  try {
    const response = await http.request<ApiResult<T>>(config);
    const body = response.data;
    if (body.code !== "SUCCESS") {
      throw new Error(body.message || "接口返回失败");
    }
    return body.data;
  } catch (error: any) {
    const message = error?.response?.data?.message || error?.message || "请求失败";
    ElMessage.error(message);
    throw error;
  }
}

export function withBearer(token?: string, headers: Record<string, string> = {}) {
  return token ? { ...headers, Authorization: `Bearer ${token}` } : headers;
}

export const apiBaseUrl = API_BASE_URL || "same-origin /api";
