import axios, { AxiosError, type AxiosRequestConfig } from 'axios'

const DEFAULT_API_BASE_URL = 'http://localhost:8080'
const configuredApiBaseUrl = import.meta.env.VITE_API_BASE_URL || DEFAULT_API_BASE_URL

const api = axios.create({
  baseURL: configuredApiBaseUrl,
  timeout: 8000,
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('clinic.accessToken')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  config.headers['X-Trace-Id'] = crypto.randomUUID()
  if (config.method && ['post', 'put', 'patch', 'delete'].includes(config.method)) {
    config.headers['Idempotency-Key'] = crypto.randomUUID()
  }
  return config
})

export function apiBaseUrl() {
  return configuredApiBaseUrl
}

export function gatewayUrl(pathOrUrl: string) {
  return new URL(pathOrUrl, configuredApiBaseUrl).toString()
}

export function gatewayWebSocketUrl(path: string) {
  const url = new URL(path, configuredApiBaseUrl)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.toString()
}

export async function request<T>(config: AxiosRequestConfig): Promise<T> {
  try {
    const response = await api.request(config)
    const body = response.data
    return body?.data ?? body
  } catch (error) {
    throw error as AxiosError
  }
}
