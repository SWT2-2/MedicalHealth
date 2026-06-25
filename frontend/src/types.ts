import type { Component } from "vue";

export type RoleCode =
  | "ROOT"
  | "PATIENT"
  | "CASHIER"
  | "DOCTOR"
  | "EXAM_DOCTOR"
  | "LAB_DOCTOR"
  | "PHARMACY"
  | "TREATMENT"
  | "ADMIN";

export type PageKind =
  | "patient-portal"
  | "cashier-registration"
  | "cashier-billing"
  | "doctor-queue"
  | "doctor-record"
  | "doctor-order"
  | "doctor-results"
  | "doctor-prescription"
  | "tech-workspace"
  | "pharmacy-workspace"
  | "treatment-workspace"
  | "catalog-workspace"
  | "ai-workspace"
  | "ops-workspace";

export interface RoleOption {
  code: RoleCode;
  label: string;
  username: string;
  password: string;
}

export interface MenuItemConfig {
  key: string;
  title: string;
  path: string;
  role: RoleCode;
  group: string;
  icon: Component;
  kind: PageKind;
  prototypeImage?: string;
  serviceMode?: "EXAMINATION" | "LAB_TEST" | "TREATMENT" | "PHARMACY" | "CATALOG" | "AI" | "OPS";
  orderType?: "EXAMINATION" | "LAB_TEST" | "TREATMENT";
}

export interface ApiResult<T> {
  code: string;
  message?: string;
  data: T;
}

export interface PageResult<T> {
  items: T[];
  total?: number;
  page?: number;
  size?: number;
}

export interface PatientDraft {
  patientId?: number;
  realName: string;
  phone: string;
  gender: "MALE" | "FEMALE";
  birthDate: string;
  age: number;
  idDocumentNo: string;
  address: string;
  recordNo: string;
}

export interface LoginResponse {
  accessToken: string;
  refreshToken?: string;
  accountId?: number;
  username?: string;
  activeRole?: RoleCode;
  roles?: RoleCode[];
  patientId?: number;
}

export interface ScheduleItem {
  scheduleId: number;
  departmentId: number;
  departmentName: string;
  doctorProfileId: number;
  doctorStaffId: number;
  doctorName: string;
  doctorTitle: string;
  scheduleDate: string;
  timeSlot: string;
  registrationFee: number;
  remainingQuota: number;
  status: string;
}

export interface RegistrationRecord {
  id: number;
  registrationNo: string;
  patientId: number;
  preConsultationSessionId?: number;
  scheduleId: number;
  departmentId: number;
  departmentName: string;
  doctorProfileId: number;
  doctorStaffId: number;
  doctorName: string;
  doctorTitle: string;
  appointmentDate: string;
  timeSlot: string;
  registrationFee: number;
  status: string;
  paymentStatus: string;
  chargeBillId?: number;
  queueTicketId?: number;
}

export interface QueueTicket {
  id: number;
  ticketNo?: string;
  registrationId: number;
  patientId?: number;
  patientName?: string;
  doctorProfileId?: number;
  appointmentDate?: string;
  status: string;
}

export interface VisitCase {
  id: number;
  visitNo: string;
  registrationId: number;
  patientId: number;
  patientName?: string;
  departmentId: number;
  departmentName: string;
  doctorProfileId: number;
  doctorStaffId: number;
  doctorName: string;
  appointmentDate: string;
  chargeBillId?: number;
  status: string;
}

export interface MedicalItem {
  id: number;
  code?: string;
  name: string;
  itemType: "EXAMINATION" | "LAB_TEST" | "TREATMENT";
  specification?: string;
  price?: number;
  status?: string;
}

export interface MedicineItem {
  id: number;
  medicineCode?: string;
  genericName: string;
  specification?: string;
  manufacturer?: string;
  packageUnit?: string;
  dosageForm?: string;
  price: number;
  status?: string;
}

export interface ChargeBill {
  id: number;
  billNo?: string;
  patientId?: number;
  businessType: string;
  businessId?: number;
  amount?: number;
  totalAmount?: number;
  status: string;
  createdAt?: string;
}

export interface MedicalTask {
  id: number;
  visitCaseId: number;
  patientId?: number;
  patientName?: string;
  itemName: string;
  taskType?: "EXAMINATION" | "LAB_TEST";
  status: string;
}

export interface VisitOverview {
  visitCaseId: number;
  visitNo: string;
  registrationId: number;
  patientId: number;
  patientName?: string;
  departmentId: number;
  departmentName: string;
  doctorProfileId: number;
  doctorName: string;
  appointmentDate: string;
  status: string;
  hasInitialConsultation: boolean;
  diagnosisCount: number;
  orderCount: number;
}

export interface TreatmentTask {
  id: number;
  visitCaseId: number;
  patientId?: number;
  patientName?: string;
  itemName: string;
  taskType?: string;
  status: string;
}

export interface PrescriptionRecord {
  id: number;
  visitCaseId: number;
  patientId: number;
  status: string;
  chargeBillId?: number;
  totalAmount?: number;
}

export interface DispenseOrder {
  id: number;
  prescriptionId: number;
  patientId?: number;
  patientName?: string;
  status: string;
}
