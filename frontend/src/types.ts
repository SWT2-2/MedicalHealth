export type Role =
  | 'PATIENT'
  | 'DOCTOR'
  | 'MEDICAL_TECH'
  | 'EXAM_DOCTOR'
  | 'LAB_DOCTOR'
  | 'TREATMENT'
  | 'PHARMACY'
  | 'CASHIER'
  | 'ADMIN'

export interface TenantInfo {
  id: string
  name: string
}

export interface DepartmentInfo {
  id: string
  name: string
}

export interface AuthUser {
  id: string
  account: string
  name: string
  phone?: string
  avatar?: string
  patientId?: string
  staffId?: string
  departmentId?: string
  profileId?: string
}

export interface LoginCredentials {
  loginType: 'STAFF' | 'PATIENT'
  account: string
  password: string
  captcha: string
  remember: boolean
  tenantId: string
}

export interface AuthSession {
  accessToken: string
  refreshToken?: string
  user: AuthUser
  roles: Role[]
  permissions: string[]
  department?: DepartmentInfo | null
  tenant?: TenantInfo | null
}

export interface ApiErrorState {
  status?: number
  code?: string
  message: string
}

export interface FlowStep {
  key: string
  label: string
  status: 'wait' | 'process' | 'finish' | 'warning'
}

export interface PatientProfile {
  id: string
  name: string
  gender: string
  age: number
  phone: string
  allergy: string
}

export interface TriageResult {
  recordId: string
  sessionId: string
  departmentId: string
  department: string
  urgency: '' | 'LOW' | 'MEDIUM' | 'HIGH'
  reason: string
  recommendedDoctor: string
  recommendedDoctors: string[]
  ragHits: string[]
  aiStatus: string
}

export interface QueueTicket {
  id: string
  no: string
  patient: string
  department: string
  status: string
  eta: string
}

export interface MedicalOrder {
  id: string
  type: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT'
  name: string
  payment: 'UNPAID' | 'PAID'
  status: string
}

export interface PrescriptionItem {
  name: string
  dose: string
  frequency: string
  days: number
}

export interface NotificationItem {
  id: string
  cursor?: number
  type: string
  title: string
  content: string
  role: string
  time: string
  unread: boolean
  severity: 'info' | 'success' | 'warning' | 'danger'
}

export interface AiRecordItem {
  id: string
  scene: string
  businessObjectType: string
  businessObjectId: string
  promptVersion: string
  mode: string
  status: string
  ragHit: boolean
  completedAt: string
  streamSessionNo?: string
}

export interface PromptTemplateItem {
  id: string
  scenario: string
  templateVersion: string
  title: string
  active: boolean
  status: string
  activeVersion: string
  latestVersion: string
  owner: string
  updatedAt: string
  versionNote: string
}

export interface AiStreamFragment {
  sequenceNo: number
  eventType: string
  content: string
  finalChunk: boolean
  checksum?: string
}

export interface OpsServiceEventResult {
  serviceName: string
  stream: string
  status: 'OK' | 'DEGRADED' | 'DISABLED'
  message: string
  data?: unknown
}

export interface OpsAggregate {
  stream: string
  degraded: boolean
  services: OpsServiceEventResult[]
}
