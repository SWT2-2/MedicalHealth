export type Role =
  | 'PATIENT'
  | 'DOCTOR'
  | 'MEDICAL_TECH'
  | 'TREATMENT'
  | 'PHARMACY'
  | 'CASHIER'
  | 'ADMIN'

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
  department: string
  urgency: 'LOW' | 'MEDIUM' | 'HIGH'
  reason: string
  recommendedDoctor: string
  ragHits: string[]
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
  type: string
  title: string
  content: string
  role: string
  time: string
  unread: boolean
  severity: 'info' | 'success' | 'warning' | 'danger'
}
