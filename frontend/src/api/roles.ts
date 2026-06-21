import type { RoleCode } from './types'

export const roleOptions: Array<{ code: RoleCode; label: string; account: string }> = [
  { code: 'PATIENT', label: '患者端', account: 'patient_demo' },
  { code: 'DOCTOR', label: '医生端', account: 'doctor_demo' },
  { code: 'EXAM_DOCTOR', label: '检查医生端', account: 'exam_doctor_demo' },
  { code: 'LAB_DOCTOR', label: '检验医生端', account: 'lab_doctor_demo' },
  { code: 'MEDICAL_TECH', label: '医技管理端', account: 'tech_demo' },
  { code: 'TREATMENT', label: '处置端', account: 'treatment_demo' },
  { code: 'PHARMACY', label: '药房端', account: 'pharmacy_demo' },
  { code: 'CASHIER', label: '收费员端', account: 'cashier_demo' },
  { code: 'ADMIN', label: '管理端', account: 'admin_demo' },
]
