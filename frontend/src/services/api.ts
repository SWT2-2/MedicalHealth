import axios, { AxiosError, type AxiosRequestConfig } from 'axios'
import type { AuthSession } from '../types'
import { appBasePath } from './basePath'

export { resolveAppUrl } from './basePath'

export interface ApiEnvelope<T> {
  code: string
  message: string
  data: T
  traceId?: string
  timestamp?: string
}

export class ApiRequestError extends Error {
  status?: number
  code?: string

  constructor(message: string, status?: number, code?: string) {
    super(message)
    this.name = 'ApiRequestError'
    this.status = status
    this.code = code
  }
}

export interface ApiRequestConfig extends AxiosRequestConfig {
  skipAuth?: boolean
  skipAuthRefresh?: boolean
}

const baseURL = import.meta.env.VITE_API_BASE_URL || appBasePath
const ACCESS_TOKEN_KEY = 'cloudclinic.accessToken'
const REFRESH_TOKEN_KEY = 'cloudclinic.refreshToken'

export const http = axios.create({
  baseURL,
  timeout: 12000,
})

function readAccessToken() {
  return localStorage.getItem(ACCESS_TOKEN_KEY) || sessionStorage.getItem(ACCESS_TOKEN_KEY)
}

function readRefreshToken() {
  return localStorage.getItem(REFRESH_TOKEN_KEY) || sessionStorage.getItem(REFRESH_TOKEN_KEY)
}

function writeTokens(session: Pick<AuthSession, 'accessToken' | 'refreshToken'>, remember = true) {
  const durable = remember ? localStorage : sessionStorage
  const transient = remember ? sessionStorage : localStorage
  durable.setItem(ACCESS_TOKEN_KEY, session.accessToken)
  if (session.refreshToken) {
    durable.setItem(REFRESH_TOKEN_KEY, session.refreshToken)
  }
  transient.removeItem(ACCESS_TOKEN_KEY)
  transient.removeItem(REFRESH_TOKEN_KEY)
}

export function clearTokens() {
  localStorage.removeItem(ACCESS_TOKEN_KEY)
  localStorage.removeItem(REFRESH_TOKEN_KEY)
  sessionStorage.removeItem(ACCESS_TOKEN_KEY)
  sessionStorage.removeItem(REFRESH_TOKEN_KEY)
}

export const tokenStorage = {
  readAccessToken,
  readRefreshToken,
  writeTokens,
  clearTokens,
}

function createIdempotencyKey() {
  if (globalThis.crypto?.randomUUID) {
    return globalThis.crypto.randomUUID()
  }
  const random = globalThis.crypto?.getRandomValues
    ? Array.from(globalThis.crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, '0')).join('')
    : Math.random().toString(16).slice(2) + Math.random().toString(16).slice(2)
  return `FE-${Date.now().toString(36)}-${random}`
}

http.interceptors.request.use((config) => {
  const requestConfig = config as ApiRequestConfig
  const token = requestConfig.skipAuth ? '' : readAccessToken()
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  config.headers['X-Trace-Id'] = localStorage.getItem('cloudclinic.traceId') || `FE-${Date.now()}`
  if (['post', 'put', 'patch', 'delete'].includes(String(config.method))) {
    config.headers['Idempotency-Key'] = config.headers['Idempotency-Key'] || createIdempotencyKey()
  }
  return config
})

let refreshPromise: Promise<string | null> | null = null

async function refreshAccessToken() {
  const refreshToken = readRefreshToken()
  if (!refreshToken) return null
  if (!refreshPromise) {
    refreshPromise = http.post<ApiEnvelope<AuthSession> | AuthSession>('/api/auth/refresh', { refreshToken }, { skipAuth: true, skipAuthRefresh: true } as ApiRequestConfig)
      .then((response) => {
        const session = unwrap(response.data)
        const remember = Boolean(localStorage.getItem(REFRESH_TOKEN_KEY))
        writeTokens({ accessToken: session.accessToken, refreshToken: session.refreshToken || refreshToken }, remember)
        return session.accessToken
      })
      .catch(() => null)
      .finally(() => {
        refreshPromise = null
      })
  }
  return refreshPromise
}

http.interceptors.response.use(undefined, async (error: AxiosError<ApiEnvelope<unknown>>) => {
  const original = error.config as (ApiRequestConfig & { _retried?: boolean }) | undefined
  if (error.response?.status === 401 && original && !original._retried && !original.skipAuthRefresh) {
    original._retried = true
    const nextToken = await refreshAccessToken()
    if (nextToken) {
      const remember = Boolean(localStorage.getItem(REFRESH_TOKEN_KEY))
      writeTokens({ accessToken: nextToken, refreshToken: readRefreshToken() || undefined }, remember)
      original.headers = original.headers || {}
      original.headers.Authorization = `Bearer ${nextToken}`
      return http.request(original)
    }
    clearTokens()
    window.dispatchEvent(new CustomEvent('auth:expired'))
  }
  return Promise.reject(error)
})

function unwrap<T>(payload: ApiEnvelope<T> | T): T {
  if (payload && typeof payload === 'object' && 'data' in payload) {
    return (payload as ApiEnvelope<T>).data
  }
  return payload as T
}

function toApiError(error: unknown) {
  const axiosError = error as AxiosError<ApiEnvelope<unknown>>
  const status = axiosError.response?.status
  const code = axiosError.response?.data?.code
  const message = axiosError.response?.data?.message || axiosError.message || '请求处理失败'
  return new ApiRequestError(message, status, code)
}

export async function apiRequest<T>(config: ApiRequestConfig): Promise<T> {
  try {
    const response = await http.request<ApiEnvelope<T> | T>(config)
    return unwrap<T>(response.data)
  } catch (error) {
    throw toApiError(error)
  }
}

export const apiPaths = {
  staffLogin: '/api/auth/login',
  captcha: '/api/auth/captcha',
  patientLogin: '/api/patient/login',
  me: '/api/auth/me',
  permissions: '/api/auth/permissions',
  refresh: '/api/auth/refresh',
  logout: '/api/auth/logout',
  switchRole: '/api/auth/switch-role',
  patientRegister: '/api/patient/register',
  patientProfile: '/api/patient/profile',
  patientInfo: '/api/patient/info',
  triage: '/api/triage/consult',
  registrations: '/api/registrations',
  registration: '/api/registrations/{registrationId}',
  registrationCancel: '/api/registrations/{registrationId}/cancel',
  queue: '/api/registrations/queue',
  queueCall: '/api/registrations/queue/{ticketId}/call',
  queueAccept: '/api/registrations/queue/{ticketId}/accept',
  availableSchedules: '/api/catalog/schedules/available',
  doctorVisitOverviews: '/api/outpatient/doctor/visit-overviews',
  visitCase: '/api/outpatient/visit-cases/{visitCaseId}',
  initialConsultation: '/api/outpatient/visit-cases/{visitCaseId}/initial-consultation',
  diagnoses: '/api/outpatient/visit-cases/{visitCaseId}/diagnoses',
  aiSuggestions: '/api/outpatient/visit-cases/{visitCaseId}/ai-suggestions',
  confirmOrders: '/api/outpatient/visit-cases/{visitCaseId}/medical-orders/confirm',
  chargeBills: '/api/billing/charge-bills',
  chargeBill: '/api/billing/charge-bills/{chargeBillId}',
  payChargeBill: '/api/billing/charge-bills/{chargeBillId}/pay',
  refunds: '/api/billing/charge-bills/{chargeBillId}/refunds',
  refundApprove: '/api/billing/refunds/{refundId}/approve',
  refundReject: '/api/billing/refunds/{refundId}/reject',
  refundManualClose: '/api/billing/refunds/{refundId}/manual-close',
  invoices: '/api/billing/charge-bills/{chargeBillId}/invoices',
  invoiceReprint: '/api/billing/invoices/{invoiceId}/reprint',
  settlements: '/api/billing/settlements',
  settlement: '/api/billing/settlements/{settlementId}',
  settlementConfirm: '/api/billing/settlements/{settlementId}/confirm',
  settlementExport: '/api/billing/settlements/{settlementId}/export',
  medicalTechTasks: '/api/medical-tech/tasks',
  medicalTechMine: '/api/medical-tech/tasks/mine',
  medicalTechTask: '/api/medical-tech/tasks/{taskId}',
  medicalTechAccept: '/api/medical-tech/tasks/{taskId}/accept',
  medicalTechCollect: '/api/medical-tech/tasks/{taskId}/sample-collect',
  medicalTechStart: '/api/medical-tech/tasks/{taskId}/start',
  medicalTechComplete: '/api/medical-tech/tasks/{taskId}/complete',
  medicalTechAiReportGenerate: '/api/medical-tech/tasks/{taskId}/ai-preliminary-reports/generate',
  medicalTechImageAnalysis: '/api/medical-tech/tasks/{taskId}/image-analysis',
  medicalTechFinalResult: '/api/medical-tech/tasks/{taskId}/final-result',
  treatmentTasks: '/api/treatment/tasks',
  treatmentMine: '/api/treatment/tasks/mine',
  treatmentTask: '/api/treatment/tasks/{taskId}',
  treatmentAccept: '/api/treatment/tasks/{taskId}/accept',
  treatmentStart: '/api/treatment/tasks/{taskId}/start',
  treatmentComplete: '/api/treatment/tasks/{taskId}/complete',
  treatmentExecutionRecords: '/api/treatment/tasks/{taskId}/execution-records',
  treatmentExecutionRecordCorrect: '/api/treatment/execution-records/{recordId}/correct',
  treatmentManualReviews: '/api/treatment/tasks/{taskId}/manual-reviews',
  treatmentManualReviewResolve: '/api/treatment/tasks/{taskId}/manual-reviews/resolve',
  pharmacyQueue: '/api/pharmacy/queue',
  pharmacyOrder: '/api/pharmacy/dispense-orders/{orderId}',
  pharmacyPrepare: '/api/pharmacy/dispense-orders/{orderId}/prepare',
  pharmacyDispense: '/api/pharmacy/dispense-orders/{orderId}/dispense',
  pharmacyReturns: '/api/pharmacy/dispense-orders/{orderId}/returns',
  pharmacyReturnComplete: '/api/pharmacy/returns/{returnId}/complete',
  pharmacyInventory: '/api/pharmacy/inventory',
  pharmacyInventoryItem: '/api/pharmacy/inventory/{inventoryId}',
  medicalRecordGenerate: '/api/medical-record/generate',
  medicalRecordSave: '/api/medical-record/save',
  medicalRecordList: '/api/medical-record/list',
  archiveCheck: '/api/case-archives/check',
  archive: '/api/case-archives/archive',
  aiInvoke: '/api/ai/scenes/invoke',
  aiRecords: '/api/ai/records',
  streamSessions: '/api/ai/stream-sessions',
  streamSession: '/api/ai/stream-sessions/{sessionNo}',
  streamFragments: '/api/ai/stream-sessions/{sessionNo}/fragments',
  streamReadToken: '/api/ai/stream-sessions/{sessionNo}/read-token',
  promptTemplates: '/api/ai/prompt-templates',
  promptTemplate: '/api/ai/prompt-templates/{templateId}',
  promptTemplateVersions: '/api/ai/prompt-templates/{templateId}/versions',
  promptTemplatePublish: '/api/ai/prompt-templates/{templateId}/publish',
  knowledgeDocuments: '/api/ai/knowledge/documents',
  knowledgeDocument: '/api/ai/knowledge/documents/{documentId}',
  knowledgeChunks: '/api/ai/knowledge/documents/{documentId}/chunks',
  knowledgeEmbeddingJobs: '/api/ai/knowledge/documents/{documentId}/embedding-jobs',
  knowledgeEmbeddingJobExecute: '/api/ai/knowledge/embedding-jobs/{jobNo}/execute',
  vectorIndexes: '/api/ai/knowledge/vector-indexes',
  vectorIndexActivate: '/api/ai/knowledge/vector-indexes/{indexVersion}/activate',
  ragQuery: '/api/ai/knowledge/rag/query',
  departments: '/api/catalog/departments',
  department: '/api/catalog/departments/{id}',
  staff: '/api/catalog/staff',
  staffMember: '/api/catalog/staff/{id}',
  adminRoles: '/api/auth/admin/roles',
  adminPermissions: '/api/auth/admin/permissions',
  medicines: '/api/catalog/medicines',
  medicine: '/api/catalog/medicines/{id}',
  medicalItems: '/api/catalog/medical-items',
  medicalItem: '/api/catalog/medical-items/{id}',
  prescriptionTemplates: '/api/catalog/prescription-templates',
  prescriptionTemplate: '/api/catalog/prescription-templates/{id}',
  prescriptions: '/api/prescriptions',
  prescription: '/api/prescriptions/{prescriptionId}',
  prescriptionReview: '/api/prescriptions/{prescriptionId}/ai-review',
  prescriptionConfirm: '/api/prescriptions/{prescriptionId}/confirm',
  prescriptionHistory: '/api/prescriptions/doctor/history',
  scheduleSuggestions: '/api/catalog/schedule-suggestions',
  scheduleSuggestion: '/api/catalog/schedule-suggestions/{draftId}',
  scheduleSuggestionConflict: '/api/catalog/schedule-suggestions/{draftId}/conflicts/check',
  scheduleSuggestionApply: '/api/catalog/schedule-suggestions/{draftId}/apply',
  notifications: '/api/notifications',
  notificationPull: '/api/notifications/pull',
  notificationRead: '/api/notifications/read',
  notificationWs: '/ws/notifications',
  opsTargets: '/api/ops/targets',
  opsOutbox: '/api/ops/events/outbox',
  opsInbox: '/api/ops/events/inbox',
  opsDeadLetters: '/api/ops/events/dead-letters',
}
