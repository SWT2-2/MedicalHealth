import axios, { type AxiosError, type AxiosRequestConfig } from 'axios'

export interface ApiEnvelope<T> {
  code: string
  message: string
  data: T
  traceId?: string
  timestamp?: string
}

const baseURL = import.meta.env.VITE_API_BASE_URL || ''
const demoMode = import.meta.env.VITE_DEMO_MODE !== 'false'

export const http = axios.create({
  baseURL,
  timeout: 12000,
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('cloudclinic.token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  config.headers['X-Trace-Id'] = localStorage.getItem('cloudclinic.traceId') || `FE-${Date.now()}`
  if (['post', 'put', 'patch', 'delete'].includes(String(config.method))) {
    config.headers['Idempotency-Key'] = config.headers['Idempotency-Key'] || crypto.randomUUID()
  }
  return config
})

export async function apiRequest<T>(config: AxiosRequestConfig, fallback: T): Promise<T> {
  if (demoMode) {
    await new Promise((resolve) => window.setTimeout(resolve, 80))
    return fallback
  }
  try {
    const response = await http.request<ApiEnvelope<T> | T>(config)
    const payload = response.data as ApiEnvelope<T>
    if (payload && typeof payload === 'object' && 'data' in payload) {
      return payload.data
    }
    return response.data as T
  } catch (error) {
    const axiosError = error as AxiosError<ApiEnvelope<unknown>>
    console.info('[demo-fallback]', config.method || 'GET', config.url, axiosError.response?.data?.code || axiosError.message)
    return fallback
  }
}

export const apiPaths = {
  staffLogin: '/api/auth/login',
  patientLogin: '/api/patient/login',
  patientInfo: '/api/patient/info',
  triage: '/api/triage/consult',
  doctors: '/api/doctor/list',
  registrationCreate: '/api/registration/create',
  registrationList: '/api/registration/list',
  queue: '/api/registrations/queue',
  callNext: '/api/registrations/queue/call-next',
  doctorVisitOverviews: '/api/outpatient/doctor/visit-overviews',
  aiSuggestions: '/api/outpatient/visit-cases/{visitCaseId}/ai-suggestions',
  confirmOrders: '/api/outpatient/visit-cases/{visitCaseId}/medical-orders/confirm',
  prescriptionCreate: '/api/prescription/create',
  prescriptionCheck: '/api/prescription/check',
  chargeBills: '/api/billing/charge-bills',
  medicalTechTasks: '/api/medical-tech/tasks',
  treatmentTasks: '/api/treatment/tasks',
  pharmacyQueue: '/api/pharmacy/queue',
  recordGenerate: '/api/medical-record/generate',
  archiveCheck: '/api/case-archives/check',
  aiScenes: '/api/ai/scenes/invoke',
  streamSessions: '/api/ai/stream-sessions',
  promptTemplates: '/api/ai/prompt-templates',
  ragQuery: '/api/ai/knowledge/rag/query',
  notifications: '/api/notifications',
  notificationWs: '/ws/notifications',
  opsTargets: '/api/ops/targets',
}
