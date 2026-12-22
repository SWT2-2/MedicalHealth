import { idempotency, request, withBearer } from "./http";
import type {
  ChargeBill,
  CaptchaChallenge,
  AuthPermissionDefinition,
  AuthRoleDefinition,
  DepartmentCatalogItem,
  DispenseOrder,
  EmbeddingJobItem,
  InvoiceRecord,
  KnowledgeChunkItem,
  KnowledgeDocumentItem,
  LoginResponse,
  MedicalCatalogItem,
  MedicalItem,
  MedicalRecordHome,
  MedicalTask,
  MedicineCatalogItem,
  MedicineItem,
  OpsAggregate,
  PageResult,
  PatientDraft,
  PaymentRecord,
  PharmacyInventory,
  PharmacyInventoryDraft,
  PrescriptionTemplateCatalogItem,
  PromptTemplateItem,
  PromptTemplateVersionItem,
  RagQueryResult,
  PharmacyReturn,
  PrescriptionRecord,
  QueueTicket,
  RegistrationRecord,
  RefundRecord,
  ScheduleSuggestionDraft,
  ScheduleItem,
  SettlementRecord,
  TreatmentTask,
  VectorIndexItem,
  VisitCase,
  NotificationItem,
  NotificationPullResponse
} from "../types";

export const authApi = {
  captcha() {
    return request<CaptchaChallenge>({
      method: "GET",
      url: "/api/auth/captcha",
      skipAuth: true
    });
  },
  login(username: string, password: string, activeRole: string, captchaId?: string, captcha?: string) {
    return request<LoginResponse>({
      method: "POST",
      url: "/api/auth/login",
      skipAuth: true,
      data: { username, password, activeRole, captchaId, captcha }
    });
  },
  refresh(refreshToken: string) {
    return request<LoginResponse>({
      method: "POST",
      url: "/api/auth/refresh",
      skipAuth: true,
      silent: true,
      data: { refreshToken }
    });
  },
  me() {
    return request<any>({ method: "GET", url: "/api/auth/me" });
  },
  logout() {
    // Revokes the access token server-side by bumping tokenVersion.
    return request<void>({ method: "POST", url: "/api/auth/logout", silent: true });
  },
  permissions(token?: string) {
    return request<{ activeRole: string; permissions: string[]; permissionsVersion: number }>({
      method: "GET",
      url: "/api/auth/permissions",
      headers: withBearer(token)
    });
  },
  adminRoles() {
    return request<AuthRoleDefinition[]>({ method: "GET", url: "/api/auth/admin/roles" });
  },
  adminPermissions() {
    return request<AuthPermissionDefinition[]>({ method: "GET", url: "/api/auth/admin/permissions" });
  },
  bindAccountRoles(accountId: number, data: any) {
    return request<any>({
      method: "PUT",
      url: `/api/auth/admin/accounts/${accountId}/roles`,
      headers: { "Idempotency-Key": idempotency("bind-roles") },
      data
    });
  },
  replaceRolePermissions(roleCode: string, permissionCodes: string[], reason: string) {
    return request<any>({
      method: "PUT",
      url: `/api/auth/admin/roles/${roleCode}/permissions`,
      headers: { "Idempotency-Key": idempotency("role-permissions") },
      data: { permissionCodes, reason }
    });
  }
};

export const patientApi = {
  register(patient: PatientDraft, password: string, captchaId: string, captcha: string) {
    return request<{ patientId: number }>({
      method: "POST",
      url: "/api/patient/register",
      skipAuth: true,
      headers: { "Idempotency-Key": idempotency("patient-register") },
      data: {
        realName: patient.realName,
        phone: patient.phone,
        gender: patient.gender,
        password,
        birthDate: patient.birthDate,
        idDocumentType: patient.idDocumentType,
        idDocumentNo: patient.idDocumentNo,
        address: patient.address,
        emergencyContactName: patient.emergencyContactName?.trim() || undefined,
        emergencyContactPhone: patient.emergencyContactPhone?.trim() || undefined,
        captchaId,
        captcha
      }
    });
  },
  login(phone: string, password = "password", captchaId?: string, captcha?: string) {
    return request<LoginResponse>({
      method: "POST",
      url: "/api/patient/login",
      skipAuth: true,
      data: { username: phone, password, captchaId, captcha }
    });
  },
  info(token?: string) {
    return request<any>({
      method: "GET",
      url: "/api/patient/info",
      headers: withBearer(token)
    });
  },
  profile(token?: string) {
    return request<any>({
      method: "GET",
      url: "/api/patient/profile",
      headers: withBearer(token)
    });
  },
  getMaskedProfile(token?: string) {
    return request<import("../types").PatientMaskedProfile>({
      method: "GET",
      url: "/api/patient/profile/masked",
      headers: withBearer(token)
    });
  },
  search(keyword: string) {
    return request<any[]>({
      method: "GET",
      url: "/api/patient/profile/search",
      params: { keyword }
    });
  },
  createWindowProfile(patient: PatientDraft) {
    return request<any>({
      method: "POST",
      url: "/api/patient/profile/window",
      headers: { "Idempotency-Key": idempotency("patient-window-profile") },
      data: {
        realName: patient.realName,
        phone: patient.phone,
        gender: patient.gender,
        birthDate: patient.birthDate,
        idDocumentType: patient.idDocumentType,
        idDocumentNo: patient.idDocumentNo,
        address: patient.address,
        emergencyContactName: patient.emergencyContactName?.trim() || undefined,
        emergencyContactPhone: patient.emergencyContactPhone?.trim() || undefined
      }
    });
  },
  updateProfile(token: string | undefined, data: any) {
    return request<any>({
      method: "PUT",
      url: "/api/patient/profile",
      headers: withBearer(token, { "Idempotency-Key": idempotency("patient-profile") }),
      data
    });
  },
  triage(token: string, data: any) {
    return request<any>({
      method: "POST",
      url: "/api/triage/consult",
      headers: withBearer(token, { "Idempotency-Key": idempotency("patient-triage") }),
      data
    });
  },
  preConsultation(sessionId: number | string, token?: string) {
    return request<any>({
      method: "GET",
      url: `/api/patient/pre-consultations/${sessionId}`,
      headers: withBearer(token)
    });
  }
};

export const catalogApi = {
  schedules(params: Record<string, any>) {
    return request<ScheduleItem[]>({ method: "GET", url: "/api/catalog/schedules/available", params });
  },
  doctors(params: Record<string, any> = {}) {
    return request<any[]>({ method: "GET", url: "/api/catalog/doctors", params });
  },
  createSchedule(data: any) {
    return request<ScheduleItem>({
      method: "POST",
      url: "/api/catalog/schedules",
      headers: { "Idempotency-Key": idempotency("schedule-create") },
      data
    });
  },
  updateSchedule(id: number, data: any) {
    return request<ScheduleItem>({
      method: "PUT",
      url: `/api/catalog/schedules/${id}`,
      headers: { "Idempotency-Key": idempotency("schedule-update") },
      data
    });
  },
  medicalItems(params: Record<string, any> = {}) {
    return request<PageResult<MedicalItem>>({
      method: "GET",
      url: "/api/catalog/medical-items",
      params: { status: "ENABLED", size: 100, ...params }
    });
  },
  medicines(params: Record<string, any> = {}) {
    return request<PageResult<MedicineItem>>({
      method: "GET",
      url: "/api/catalog/medicines",
      params: { status: "ENABLED", size: 50, ...params }
    });
  },
  departments(params: Record<string, any> = {}) {
    return request<DepartmentCatalogItem[]>({ method: "GET", url: "/api/catalog/departments", params });
  },
  createDepartment(data: any) {
    return request<DepartmentCatalogItem>({
      method: "POST",
      url: "/api/catalog/departments",
      headers: { "Idempotency-Key": idempotency("department-create") },
      data
    });
  },
  updateDepartment(id: number, data: any) {
    return request<DepartmentCatalogItem>({
      method: "PUT",
      url: `/api/catalog/departments/${id}`,
      headers: { "Idempotency-Key": idempotency("department-update") },
      data
    });
  },
  staff(params: Record<string, any> = {}) {
    return request<PageResult<any>>({ method: "GET", url: "/api/catalog/staff", params: { size: 100, ...params } });
  },
  staffDetail(id: number) {
    return request<any>({ method: "GET", url: `/api/catalog/staff/${id}` });
  },
  createStaff(data: any) {
    return request<any>({
      method: "POST",
      url: "/api/catalog/staff",
      headers: { "Idempotency-Key": idempotency("staff-create") },
      data
    });
  },
  updateStaff(id: number, data: any) {
    return request<any>({
      method: "PUT",
      url: `/api/catalog/staff/${id}`,
      headers: { "Idempotency-Key": idempotency("staff-update") },
      data
    });
  },
  disableStaff(id: number, reason: string) {
    return request<any>({
      method: "POST",
      url: `/api/catalog/staff/${id}/disable`,
      headers: { "Idempotency-Key": idempotency("staff-disable") },
      data: { reason }
    });
  },
  prescriptionTemplates(params: Record<string, any> = {}) {
    return request<PageResult<PrescriptionTemplateCatalogItem>>({
      method: "GET",
      url: "/api/catalog/prescription-templates",
      params: { size: 50, ...params }
    });
  },
  prescriptionTemplateDetail(id: number) {
    return request<PrescriptionTemplateCatalogItem>({ method: "GET", url: `/api/catalog/prescription-templates/${id}` });
  },
  createPrescriptionTemplate(data: any) {
    return request<PrescriptionTemplateCatalogItem>({
      method: "POST",
      url: "/api/catalog/prescription-templates",
      headers: { "Idempotency-Key": idempotency("template-create") },
      data
    });
  },
  updatePrescriptionTemplate(id: number, data: any) {
    return request<PrescriptionTemplateCatalogItem>({
      method: "PUT",
      url: `/api/catalog/prescription-templates/${id}`,
      headers: { "Idempotency-Key": idempotency("template-update") },
      data
    });
  },
  disablePrescriptionTemplate(id: number) {
    return request<PrescriptionTemplateCatalogItem>({
      method: "POST",
      url: `/api/catalog/prescription-templates/${id}/disable`,
      headers: { "Idempotency-Key": idempotency("template-disable") }
    });
  },
  createMedicine(data: any) {
    return request<MedicineCatalogItem>({
      method: "POST",
      url: "/api/catalog/medicines",
      headers: { "Idempotency-Key": idempotency("medicine-create") },
      data
    });
  },
  updateMedicine(id: number, data: any) {
    return request<MedicineCatalogItem>({
      method: "PUT",
      url: `/api/catalog/medicines/${id}`,
      headers: { "Idempotency-Key": idempotency("medicine-update") },
      data
    });
  },
  disableMedicine(id: number) {
    return request<MedicineCatalogItem>({
      method: "POST",
      url: `/api/catalog/medicines/${id}/disable`,
      headers: { "Idempotency-Key": idempotency("medicine-disable") }
    });
  },
  createMedicalItem(data: any) {
    return request<MedicalCatalogItem>({
      method: "POST",
      url: "/api/catalog/medical-items",
      headers: { "Idempotency-Key": idempotency("medical-item-create") },
      data
    });
  },
  updateMedicalItem(id: number, data: any) {
    return request<MedicalCatalogItem>({
      method: "PUT",
      url: `/api/catalog/medical-items/${id}`,
      headers: { "Idempotency-Key": idempotency("medical-item-update") },
      data
    });
  },
  disableMedicalItem(id: number) {
    return request<MedicalCatalogItem>({
      method: "POST",
      url: `/api/catalog/medical-items/${id}/disable`,
      headers: { "Idempotency-Key": idempotency("medical-item-disable") }
    });
  },
  createScheduleSuggestion(data: any) {
    return request<ScheduleSuggestionDraft>({
      method: "POST",
      url: "/api/catalog/schedule-suggestions",
      headers: { "Idempotency-Key": idempotency("schedule-draft") },
      data
    });
  },
  scheduleSuggestions(params: Record<string, any> = {}) {
    return request<ScheduleSuggestionDraft[]>({ method: "GET", url: "/api/catalog/schedule-suggestions", params });
  },
  scheduleSuggestion(id: number) {
    return request<ScheduleSuggestionDraft>({ method: "GET", url: `/api/catalog/schedule-suggestions/${id}` });
  },
  checkScheduleConflicts(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/catalog/schedule-suggestions/${id}/conflicts/check`,
      headers: { "Idempotency-Key": idempotency("schedule-conflict") }
    });
  },
  applyScheduleSuggestion(id: number, data: any) {
    return request<ScheduleSuggestionDraft>({
      method: "POST",
      url: `/api/catalog/schedule-suggestions/${id}/apply`,
      headers: { "Idempotency-Key": idempotency("schedule-apply") },
      data
    });
  }
};

export const registrationApi = {
  createAsPatient(token: string, data: any) {
    return request<RegistrationRecord>({
      method: "POST",
      url: "/api/registrations",
      headers: withBearer(token, { "Idempotency-Key": idempotency("registration") }),
      data
    });
  },
  create(data: any) {
    return request<RegistrationRecord>({
      method: "POST",
      url: "/api/registrations",
      headers: { "Idempotency-Key": idempotency("registration") },
      data
    });
  },
  list(token?: string) {
    return request<RegistrationRecord[]>({
      method: "GET",
      url: "/api/registrations",
      headers: withBearer(token)
    });
  },
  cancel(id: number, reason = "窗口退号", token?: string) {
    return request<RegistrationRecord>({
      method: "POST",
      url: `/api/registrations/${id}/cancel`,
      headers: withBearer(token, { "Idempotency-Key": idempotency("cancel-registration") }),
      data: { reason }
    });
  },
  queue(params: Record<string, any> = {}) {
    return request<QueueTicket[]>({ method: "GET", url: "/api/registrations/queue", params });
  },
  callNext(params: Record<string, any> = {}) {
    return request<QueueTicket>({
      method: "POST",
      url: "/api/registrations/queue/call-next",
      params,
      headers: { "Idempotency-Key": idempotency("call-next") }
    });
  },
  call(ticketId: number) {
    return request<QueueTicket>({
      method: "POST",
      url: `/api/registrations/queue/${ticketId}/call`,
      headers: { "Idempotency-Key": idempotency("queue-call") }
    });
  },
  skip(ticketId: number) {
    return request<QueueTicket>({
      method: "POST",
      url: `/api/registrations/queue/${ticketId}/skip`,
      headers: { "Idempotency-Key": idempotency("queue-skip") }
    });
  },
  recall(ticketId: number) {
    return request<QueueTicket>({
      method: "POST",
      url: `/api/registrations/queue/${ticketId}/recall`,
      headers: { "Idempotency-Key": idempotency("queue-recall") }
    });
  },
  accept(ticketId: number) {
    return request<QueueTicket>({
      method: "POST",
      url: `/api/registrations/queue/${ticketId}/accept`,
      headers: { "Idempotency-Key": idempotency("accept") }
    });
  },
  complete(ticketId: number) {
    return request<QueueTicket>({
      method: "POST",
      url: `/api/registrations/queue/${ticketId}/complete`,
      headers: { "Idempotency-Key": idempotency("queue-complete") }
    });
  }
};

export const billingApi = {
  bills(token?: string, params: Record<string, any> = {}) {
    return request<ChargeBill[]>({ method: "GET", url: "/api/billing/charge-bills", headers: withBearer(token), params });
  },
  pay(id: number, token?: string) {
    return request<PaymentRecord>({
      method: "POST",
      url: `/api/billing/charge-bills/${id}/pay`,
      headers: withBearer(token, { "Idempotency-Key": idempotency("pay") }),
      data: { paymentMethod: "MOCK_PAY", operatorSource: token ? "PATIENT_PORTAL" : "CASHIER_WINDOW", traceId: idempotency("trace") }
    });
  },
  refund(id: number, amount: number, reason = "窗口退费") {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/charge-bills/${id}/refunds`,
      headers: { "Idempotency-Key": idempotency("refund") },
      data: { amount, reason }
    });
  },
  refunds(id: number) {
    return request<RefundRecord[]>({ method: "GET", url: `/api/billing/charge-bills/${id}/refunds` });
  },
  approveRefund(id: number, note = "收费员复核通过退费") {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/approve`,
      headers: { "Idempotency-Key": idempotency("approve-refund") },
      data: { note }
    });
  },
  failRefund(id: number) {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/approve`,
      headers: { "Idempotency-Key": idempotency("fail-refund") },
      data: { simulateFailure: true, note: "前端验证退费失败关闭分支" }
    });
  },
  rejectRefund(id: number, rejectReason = "收费员复核拒绝退费") {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/reject`,
      headers: { "Idempotency-Key": idempotency("reject-refund") },
      data: { rejectReason }
    });
  },
  manualCloseRefund(id: number, reason = "退款失败后人工关闭", allowArchive = true) {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/manual-close`,
      headers: { "Idempotency-Key": idempotency("manual-close-refund") },
      data: { reason, allowArchive }
    });
  },
  invoice(id: number) {
    return request<InvoiceRecord>({
      method: "POST",
      url: `/api/billing/charge-bills/${id}/invoices`,
      headers: { "Idempotency-Key": idempotency("invoice") },
      data: {}
    });
  },
  invoices(id: number, token?: string) {
    return request<InvoiceRecord[]>({
      method: "GET",
      url: `/api/billing/charge-bills/${id}/invoices`,
      headers: withBearer(token)
    });
  },
  reprintInvoice(id: number) {
    return request<InvoiceRecord>({
      method: "POST",
      url: `/api/billing/invoices/${id}/reprint`,
      headers: { "Idempotency-Key": idempotency("invoice-reprint") }
    });
  },
  settlements(params: Record<string, any> = {}) {
    return request<SettlementRecord[]>({ method: "GET", url: "/api/billing/settlements", params });
  },
  createSettlement(settlementDate: string) {
    return request<SettlementRecord>({
      method: "POST",
      url: "/api/billing/settlements",
      headers: { "Idempotency-Key": idempotency("settlement") },
      data: { settlementDate }
    });
  },
  confirmSettlement(id: number) {
    return request<SettlementRecord>({
      method: "POST",
      url: `/api/billing/settlements/${id}/confirm`,
      headers: { "Idempotency-Key": idempotency("settlement-confirm") },
      data: {}
    });
  }
};

export const outpatientApi = {
  visitCase(visitCaseId: number) {
    return request<VisitCase>({
      method: "GET",
      url: `/api/outpatient/visit-cases/${visitCaseId}`
    });
  },
  medicalRecordHome(visitCaseId: number) {
    return request<MedicalRecordHome>({
      method: "GET",
      url: `/api/outpatient/visit-cases/${visitCaseId}/medical-record-home`
    });
  },
  byRegistration(registrationId: number) {
    return request<VisitCase>({
      method: "GET",
      url: "/api/outpatient/visit-cases/by-registration",
      params: { registrationId }
    });
  },
  mine(token?: string) {
    return request<any[]>({
      method: "GET",
      url: "/api/outpatient/visit-overviews/mine",
      headers: withBearer(token)
    });
  },
  visitOverviews() {
    return request<any[]>({ method: "GET", url: "/api/outpatient/doctor/visit-overviews" });
  },
  initial(visitCaseId: number, data: any) {
    return request<any>({
      method: "PUT",
      url: `/api/outpatient/visit-cases/${visitCaseId}/initial-consultation`,
      headers: { "Idempotency-Key": idempotency("outpatient-initial") },
      data
    });
  },
  diagnosis(visitCaseId: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/outpatient/visit-cases/${visitCaseId}/diagnoses`,
      headers: { "Idempotency-Key": idempotency("outpatient-diagnosis") },
      data
    });
  },
  aiSuggestion(visitCaseId: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/outpatient/visit-cases/${visitCaseId}/ai-suggestions`,
      headers: { "Idempotency-Key": idempotency("outpatient-ai-suggestion") },
      data,
      timeout: 90000
    });
  },
  order(visitCaseId: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/outpatient/visit-cases/${visitCaseId}/medical-orders/confirm`,
      headers: { "Idempotency-Key": idempotency(`order-${data.orderType}`) },
      data
    });
  }
};

export const medicalTechApi = {
  tasks(taskType?: string) {
    return request<MedicalTask[]>({ method: "GET", url: "/api/medical-tech/tasks", params: taskType ? { taskType } : undefined });
  },
  mine(token?: string) {
    return request<MedicalTask[]>({
      method: "GET",
      url: "/api/medical-tech/tasks/mine",
      headers: withBearer(token)
    });
  },
  visitResults(visitCaseId: number) {
    return request<any[]>({ method: "GET", url: "/api/medical-tech/visit-results", params: { visitCaseId } });
  },
  sampleCollect(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/sample-collect`,
      headers: { "Idempotency-Key": idempotency("sample-collect") }
    });
  },
  accept(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/accept`,
      headers: { "Idempotency-Key": idempotency("medical-tech-accept") }
    });
  },
  start(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/start`,
      headers: { "Idempotency-Key": idempotency("medical-tech-start") }
    });
  },
  complete(id: number, executionSummary = "项目执行完成。") {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/complete`,
      headers: { "Idempotency-Key": idempotency("medical-tech-complete") },
      data: { executionSummary }
    });
  },
  generateAiReport(id: number, extraInput: any) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/ai-preliminary-reports/generate`,
      headers: { "Idempotency-Key": idempotency("medical-tech-ai-report") },
      data: { extraInput }
    });
  },
  aiReports(id: number) {
    return request<any[]>({
      method: "GET",
      url: `/api/medical-tech/tasks/${id}/ai-preliminary-reports`
    });
  },
  imageAnalysis(id: number, extraInput: any) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/image-analysis`,
      headers: { "Idempotency-Key": idempotency("medical-tech-image") },
      data: { extraInput }
    });
  },
  imageAnalyses(id: number) {
    return request<any[]>({
      method: "GET",
      url: `/api/medical-tech/tasks/${id}/image-analysis`
    });
  },
  reviewReport(id: number, data: Record<string, any> = {}) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/ai-preliminary-reports/${id}/review`,
      headers: { "Idempotency-Key": idempotency("medical-tech-report-review") },
      data: { action: "ADOPT", reviewComment: "已复核采纳。", ...data }
    });
  },
  reviewImage(id: number, data: Record<string, any> = {}) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/image-analysis/${id}/review`,
      headers: { "Idempotency-Key": idempotency("medical-tech-image-review") },
      data: { action: "ADOPT", reviewComment: "影像分析已复核。", ...data }
    });
  },
  finalResult(id: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/tasks/${id}/final-result`,
      headers: { "Idempotency-Key": idempotency("medical-tech-final") },
      data
    });
  }
};

export const treatmentApi = {
  tasks() {
    return request<TreatmentTask[]>({ method: "GET", url: "/api/treatment/tasks", params: { taskType: "TREATMENT" } });
  },
  mine(token?: string) {
    return request<TreatmentTask[]>({
      method: "GET",
      url: "/api/treatment/tasks/mine",
      headers: withBearer(token)
    });
  },
  visitResults(visitCaseId: number) {
    return request<TreatmentTask[]>({ method: "GET", url: "/api/treatment/visit-results", params: { visitCaseId } });
  },
  accept(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/treatment/tasks/${id}/accept`,
      headers: { "Idempotency-Key": idempotency("treatment-accept") }
    });
  },
  start(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/treatment/tasks/${id}/start`,
      headers: { "Idempotency-Key": idempotency("treatment-start") }
    });
  },
  record(id: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/treatment/tasks/${id}/execution-records`,
      headers: { "Idempotency-Key": idempotency("treatment-record") },
      data
    });
  },
  records(id: number) {
    return request<any[]>({ method: "GET", url: `/api/treatment/tasks/${id}/execution-records` });
  },
  correctRecord(recordId: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/treatment/execution-records/${recordId}/correct`,
      headers: { "Idempotency-Key": idempotency("treatment-correct") },
      data
    });
  },
  complete(id: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/treatment/tasks/${id}/complete`,
      headers: { "Idempotency-Key": idempotency("treatment-complete") },
      data
    });
  },
  manualReview(id: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/treatment/tasks/${id}/manual-reviews/resolve`,
      headers: { "Idempotency-Key": idempotency("treatment-manual-review") },
      data
    });
  },
  manualReviews(id: number) {
    return request<any[]>({ method: "GET", url: `/api/treatment/tasks/${id}/manual-reviews` });
  }
};

export const prescriptionApi = {
  create(data: any) {
    return request<PrescriptionRecord>({
      method: "POST",
      url: "/api/prescriptions",
      headers: { "Idempotency-Key": idempotency("prescription-create") },
      data
    });
  },
  detail(id: number) {
    return request<PrescriptionRecord>({ method: "GET", url: `/api/prescriptions/${id}` });
  },
  aiReview(id: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/prescriptions/${id}/ai-review`,
      headers: { "Idempotency-Key": idempotency("prescription-ai-review") },
      data
    });
  },
  confirm(id: number, data: any) {
    return request<PrescriptionRecord>({
      method: "POST",
      url: `/api/prescriptions/${id}/confirm`,
      headers: { "Idempotency-Key": idempotency("prescription-confirm") },
      data
    });
  },
  withdraw(id: number, reason = "医生撤回未支付处方") {
    return request<PrescriptionRecord>({
      method: "POST",
      url: `/api/prescriptions/${id}/withdraw`,
      headers: { "Idempotency-Key": idempotency("prescription-withdraw") },
      data: { reason }
    });
  },
  doctorHistory(params: Record<string, any> = {}) {
    return request<PrescriptionRecord[]>({ method: "GET", url: "/api/prescriptions/doctor/history", params });
  },
  mine(token?: string) {
    return request<PrescriptionRecord[]>({ method: "GET", url: "/api/prescriptions/mine", headers: withBearer(token) });
  },
  previewCdss(data: any) {
    return request<any>({ method: "POST", url: "/api/prescriptions/cdss/preview", data });
  },
  getCdss(prescriptionId: number) {
    return request<any>({ method: "GET", url: `/api/prescriptions/${prescriptionId}/cdss` });
  }
};

export const pharmacyApi = {
  orders() {
    return request<DispenseOrder[]>({ method: "GET", url: "/api/pharmacy/dispense-orders" });
  },
  ordersByStatus(status: string) {
    return request<DispenseOrder[]>({ method: "GET", url: "/api/pharmacy/dispense-orders", params: { status } });
  },
  detail(id: number) {
    return request<DispenseOrder>({ method: "GET", url: `/api/pharmacy/dispense-orders/${id}` });
  },
  mine(token?: string) {
    return request<DispenseOrder[]>({
      method: "GET",
      url: "/api/pharmacy/dispense-orders/mine",
      headers: withBearer(token)
    });
  },
  inventory() {
    return request<PharmacyInventory[]>({ method: "GET", url: "/api/pharmacy/inventory" });
  },
  createInventory(data: PharmacyInventoryDraft) {
    return request<PharmacyInventory>({
      method: "POST",
      url: "/api/pharmacy/inventory",
      headers: { "Idempotency-Key": idempotency("inventory-create") },
      data
    });
  },
  updateInventory(id: number, data: PharmacyInventoryDraft) {
    return request<PharmacyInventory>({
      method: "PUT",
      url: `/api/pharmacy/inventory/${id}`,
      headers: { "Idempotency-Key": idempotency("inventory-update") },
      data
    });
  },
  disableInventory(id: number) {
    return request<PharmacyInventory>({
      method: "POST",
      url: `/api/pharmacy/inventory/${id}/disable`,
      headers: { "Idempotency-Key": idempotency("inventory-disable") }
    });
  },
  prepare(id: number, remarks = "备药完成。") {
    return request<DispenseOrder>({
      method: "POST",
      url: `/api/pharmacy/dispense-orders/${id}/prepare`,
      headers: { "Idempotency-Key": idempotency("pharmacy-prepare") },
      data: { remarks }
    });
  },
  dispense(id: number, remarks = "发药完成。") {
    return request<DispenseOrder>({
      method: "POST",
      url: `/api/pharmacy/dispense-orders/${id}/dispense`,
      headers: { "Idempotency-Key": idempotency("pharmacy-dispense") },
      data: { remarks }
    });
  },
  returnOrder(id: number, reason = "窗口退药") {
    return request<PharmacyReturn>({
      method: "POST",
      url: `/api/pharmacy/dispense-orders/${id}/returns`,
      headers: { "Idempotency-Key": idempotency("pharmacy-return") },
      data: { reason }
    });
  },
  listReturns(id: number) {
    return request<PharmacyReturn[]>({ method: "GET", url: `/api/pharmacy/dispense-orders/${id}/returns` });
  },
  completeReturn(id: number, data: Record<string, any> = {}) {
    return request<PharmacyReturn>({
      method: "POST",
      url: `/api/pharmacy/returns/${id}/complete`,
      headers: { "Idempotency-Key": idempotency("pharmacy-return-complete") },
      data
    });
  }
};

export interface ClinicalGraphSummary {
  nodeCount: number
  edgeCount: number
  icdCandidateCount: number
  conflictCount: number | null
  warningCount: number | null
  consistencyLevel: string | null
  consistencyScore: number | null
}

export interface ClinicalGraphNode {
  id: string
  name: string
  shortLabel: string
  type: string
  sourceField: string
  evidenceSnippet: string
  negated: boolean
  uncertain: boolean
}

export interface ClinicalGraphEdge {
  source: string
  target: string
  type: string
  label: string
  conflict: boolean
}

export interface ClinicalIcdCandidate {
  code: string
  name: string
  category: string
  primary: boolean
  uncertain: boolean
  confidence: string
  score: number
  matchedTerms: string[]
  sourceFields: string[]
  differentialDiagnoses?: string[] | null
}

export interface ClinicalGraphConflict {
  code: string
  severity: string
  title: string
  detail: string
  involvedFields: string[]
}

export interface MedicalRecordClinicalGraph {
  source: string
  recordId: number | null
  recordNo: string | null
  engine: string
  catalogVersion: string
  generatedAt: string
  summary: ClinicalGraphSummary
  missingFields: string[]
  icdCandidates: ClinicalIcdCandidate[]
  nodes: ClinicalGraphNode[]
  edges: ClinicalGraphEdge[]
  conflicts: ClinicalGraphConflict[]
}

export interface ClinicalGraphPreviewPayload {
  chiefComplaint?: string | null
  presentIllness?: string | null
  pastHistory?: string | null
  physicalExam?: string | null
  auxiliaryExamSummary?: string | null
  treatmentSummary?: string | null
  diagnosis?: string | null
  treatmentAdvice?: string | null
}

export const medicalRecordApi = {
  archiveStatus(visitCaseId: number) {
    return request<import("../types").MedicalRecordArchiveStatus>({
      method: "GET",
      url: `/api/medical-records/visit-cases/${visitCaseId}/archive-status`,
      silent: true
    });
  },
  getIntegrity(recordId: number) {
    return request<import("../types").MedicalRecordIntegrity>({
      method: "GET",
      url: `/api/medical-records/${recordId}/integrity`
    });
  },
  getMedicalRecordClinicalGraph(recordId: number) {
    return request<MedicalRecordClinicalGraph>({
      method: "GET",
      url: `/api/medical-records/${recordId}/clinical-graph`,
      silent: true
    });
  },
  previewMedicalRecordClinicalGraph(payload: ClinicalGraphPreviewPayload) {
    return request<MedicalRecordClinicalGraph>({
      method: "POST",
      url: "/api/medical-records/clinical-graph/preview",
      silent: true,
      data: payload
    });
  },
  generate(data: any) {
    return request<any>({
      method: "POST",
      url: "/api/medical-record/generate",
      headers: { "Idempotency-Key": idempotency("medical-record-generate") },
      data
    });
  },
  saveDraft(data: any) {
    return request<any>({
      method: "POST",
      url: "/api/medical-record/draft/save",
      headers: { "Idempotency-Key": idempotency("medical-record-draft-save") },
      data
    });
  },
  currentDraft(visitCaseId: number) {
    return request<any>({
      method: "GET",
      url: "/api/medical-record/draft/current",
      params: { visitCaseId }
    });
  },
  save(data: any) {
    return request<any>({
      method: "POST",
      url: "/api/medical-record/save",
      headers: { "Idempotency-Key": idempotency("save-record") },
      data
    });
  },
  list(params: Record<string, any> = {}, token?: string) {
    return request<any[]>({
      method: "GET",
      url: "/api/medical-record/list",
      params,
      headers: withBearer(token)
    });
  },
  detail(recordId: number, token?: string) {
    return request<any>({
      method: "GET",
      url: "/api/medical-record/detail",
      params: { recordId },
      headers: withBearer(token)
    });
  },
  check(visitCaseId: number, data: any) {
    return request<any>({
      method: "POST",
      url: "/api/case-archives/check",
      params: { visitCaseId },
      headers: { "Idempotency-Key": idempotency("archive-check") },
      data
    });
  },
  archive(visitCaseId: number, checklist: any) {
    return request<any>({
      method: "POST",
      url: "/api/case-archives/archive",
      headers: { "Idempotency-Key": idempotency("archive") },
      data: { visitCaseId, checklist }
    });
  }
};

export const aiApi = {
  promptTemplates() {
    return request<PromptTemplateItem[]>({ method: "GET", url: "/api/ai/prompt-templates" });
  },
  createPromptTemplate(data: any) {
    return request<PromptTemplateItem>({
      method: "POST",
      url: "/api/ai/prompt-templates",
      headers: { "Idempotency-Key": idempotency("prompt-create") },
      data
    });
  },
  patchPromptTemplate(id: number, data: any) {
    return request<PromptTemplateItem>({
      method: "PATCH",
      url: `/api/ai/prompt-templates/${id}`,
      headers: { "Idempotency-Key": idempotency("prompt-patch") },
      data
    });
  },
  promptTemplateVersions(id: number, params: Record<string, any> = {}) {
    return request<PromptTemplateVersionItem[]>({ method: "GET", url: `/api/ai/prompt-templates/${id}/versions`, params });
  },
  publishPromptTemplate(id: number, data: any) {
    return request<PromptTemplateItem>({
      method: "POST",
      url: `/api/ai/prompt-templates/${id}/publish`,
      headers: { "Idempotency-Key": idempotency("prompt-publish") },
      data
    });
  },
  rollbackPromptTemplate(id: number, data: any) {
    return request<PromptTemplateItem>({
      method: "POST",
      url: `/api/ai/prompt-templates/${id}/rollback`,
      headers: { "Idempotency-Key": idempotency("prompt-rollback") },
      data
    });
  },
  disablePromptTemplate(id: number, data: any) {
    return request<PromptTemplateItem>({
      method: "POST",
      url: `/api/ai/prompt-templates/${id}/disable`,
      headers: { "Idempotency-Key": idempotency("prompt-disable") },
      data
    });
  },
  records(params: Record<string, any> = {}) {
    return request<any[]>({ method: "GET", url: "/api/ai/records", params: { size: 20, ...params } });
  },
  knowledgeDocs(params: Record<string, any> = {}) {
    return request<KnowledgeDocumentItem[]>({ method: "GET", url: "/api/ai/knowledge/documents", params });
  },
  importKnowledgeDocument(data: any) {
    return request<KnowledgeDocumentItem>({
      method: "POST",
      url: "/api/ai/knowledge/documents",
      headers: { "Idempotency-Key": idempotency("knowledge-import") },
      data
    });
  },
  setKnowledgeDocumentEnabled(id: number, enabled: boolean, reason?: string) {
    return request<KnowledgeDocumentItem>({
      method: "PUT",
      url: `/api/ai/knowledge/documents/${id}/enabled`,
      params: { enabled },
      headers: { "Idempotency-Key": idempotency("knowledge-enabled") },
      data: reason ? { reason } : undefined
    });
  },
  knowledgeChunks(id: number) {
    return request<KnowledgeChunkItem[]>({ method: "GET", url: `/api/ai/knowledge/documents/${id}/chunks` });
  },
  createEmbeddingJob(documentId: number, reason?: string) {
    return request<EmbeddingJobItem>({
      method: "POST",
      url: `/api/ai/knowledge/documents/${documentId}/embedding-jobs`,
      headers: { "Idempotency-Key": idempotency("embedding-job") },
      data: reason ? { reason } : undefined
    });
  },
  executeEmbeddingJob(jobNo: string, reason?: string) {
    return request<EmbeddingJobItem>({
      method: "POST",
      url: `/api/ai/knowledge/embedding-jobs/${jobNo}/execute`,
      headers: { "Idempotency-Key": idempotency("embedding-execute") },
      data: reason ? { reason } : undefined
    });
  },
  vectorIndexes() {
    return request<VectorIndexItem[]>({ method: "GET", url: "/api/ai/knowledge/vector-indexes" });
  },
  activateVectorIndex(indexVersion: string, reason?: string) {
    return request<VectorIndexItem>({
      method: "POST",
      url: `/api/ai/knowledge/vector-indexes/${indexVersion}/activate`,
      headers: { "Idempotency-Key": idempotency("vector-activate") },
      data: reason ? { reason } : undefined
    });
  },
  setVectorIndexEnabled(indexVersion: string, enabled: boolean, reason?: string) {
    return request<VectorIndexItem>({
      method: "PUT",
      url: `/api/ai/knowledge/vector-indexes/${indexVersion}/enabled`,
      params: { enabled },
      headers: { "Idempotency-Key": idempotency("vector-enabled") },
      data: reason ? { reason } : undefined
    });
  },
  rag(data: any) {
    return request<RagQueryResult>({ method: "POST", url: "/api/ai/knowledge/rag/query", data });
  },
  createTriageStream(data: any, token?: string) {
    return request<any>({
      method: "POST",
      url: "/api/triage/consult/stream",
      headers: withBearer(token, { "Idempotency-Key": idempotency("triage-stream") }),
      data: { scenario: "TRIAGE", ...data }
    });
  },
  createStream(data: any) {
    return request<any>({
      method: "POST",
      url: "/api/ai/stream-sessions",
      headers: { "Idempotency-Key": idempotency("stream") },
      data
    });
  },
  appendStream(sessionNo: string, content: string, finalChunk: boolean) {
    return request<any>({
      method: "POST",
      url: `/api/ai/stream-sessions/${sessionNo}/chunks`,
      headers: { "Idempotency-Key": idempotency("stream-chunk") },
      data: { content, finalChunk }
    });
  },
  streamStatus(sessionNo: string, token?: string) {
    return request<any>({
      method: "GET",
      url: `/api/ai/stream-sessions/${sessionNo}`,
      headers: withBearer(token)
    });
  },
  streamChunks(sessionNo: string, afterSequence?: number, token?: string) {
    return request<any[]>({
      method: "GET",
      url: `/api/ai/stream-sessions/${sessionNo}/chunks`,
      headers: withBearer(token),
      params: afterSequence == null ? undefined : { afterSequence }
    });
  },
  cancelStream(sessionNo: string, reason = "用户取消流式生成", lastReceivedSequence?: number) {
    return request<any>({
      method: "POST",
      url: `/api/ai/stream-sessions/${sessionNo}/cancel`,
      headers: { "Idempotency-Key": idempotency("stream-cancel") },
      data: { reason, lastReceivedSequence }
    });
  },
  finalStream(sessionNo: string) {
    return request<any>({ method: "GET", url: `/api/ai/stream-sessions/${sessionNo}/final-result` });
  }
};

export const aiAgentApi = {
  triageChat(data: import("../types").TriageChatRequest, token?: string) {
    return request<import("../types").AiAgentResponse>({
      method: "POST",
      url: "/api/ai/agent/triage/chat",
      headers: withBearer(token),
      data
    });
  },
  triageConfirm(data: import("../types").TriageConfirmRequest, token?: string) {
    return request<import("../types").AiAgentResponse>({
      method: "POST",
      url: "/api/ai/agent/triage/confirm",
      headers: withBearer(token, { "Idempotency-Key": idempotency("agent-triage-confirm") }),
      data
    });
  },
  prescriptionAssist(data: import("../types").PrescriptionAssistRequest) {
    return request<import("../types").AiAgentResponse>({
      method: "POST",
      url: "/api/ai/agent/prescription/assist",
      data
    });
  },
  prescriptionConfirm(data: import("../types").PrescriptionConfirmRequest) {
    return request<import("../types").AiAgentResponse>({
      method: "POST",
      url: "/api/ai/agent/prescription/confirm",
      headers: { "Idempotency-Key": idempotency("agent-rx-confirm") },
      data
    });
  },
  medicalRecordRules() {
    return request<import("../types").MedicalRecordRule[]>({
      method: "GET", url: "/api/ai/agent/medical-record/rules", silent: true
    });
  },
  medicalRecordAssist(data: import("../types").MedicalRecordAssistRequest) {
    return request<import("../types").MedicalRecordAssistResponse>({
      method: "POST",
      url: "/api/ai/agent/medical-record/assist",
      silent: true,
      data
    });
  },
  medicalRecordConfirm(data: import("../types").MedicalRecordConfirmRequest) {
    return request<import("../types").MedicalRecordConfirmResponse>({
      method: "POST",
      url: "/api/ai/agent/medical-record/confirm",
      silent: true,
      headers: { "Idempotency-Key": idempotency("agent-emr-confirm") },
      data
    });
  }
};

export const notificationApi = {
  list(params: Record<string, any> = {}, token?: string) {
    return request<NotificationItem[]>({
      method: "GET",
      url: "/api/notifications",
      params: { size: 20, ...params },
      headers: withBearer(token)
    });
  },
  pull(params: { afterCursor?: number; size?: number } = {}, token?: string) {
    return request<NotificationPullResponse>({
      method: "GET",
      url: "/api/notifications/pull",
      params: { afterCursor: 0, size: 50, ...params },
      headers: withBearer(token)
    });
  },
  markRead(notificationIds: number[], token?: string) {
    return request<NotificationItem[]>({
      method: "PATCH",
      url: "/api/notifications/read",
      headers: withBearer(token, { "Idempotency-Key": idempotency("notification-read") }),
      data: { notificationIds }
    });
  }
};

export const opsApi = {
  targets() {
    return request<string[]>({ method: "GET", url: "/api/ops/targets" });
  },
  outbox() {
    return request<OpsAggregate>({ method: "GET", url: "/api/ops/events/outbox" });
  },
  inbox() {
    return request<OpsAggregate>({ method: "GET", url: "/api/ops/events/inbox" });
  },
  deadLetters() {
    return request<OpsAggregate>({ method: "GET", url: "/api/ops/events/dead-letters" });
  },
  replay(stream: string, eventId: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/ops/events/${stream}/${eventId}/replay`,
      headers: { "Idempotency-Key": idempotency("ops-replay") },
      data
    });
  },
  skip(stream: string, eventId: number, data: any) {
    return request<any>({
      method: "POST",
      url: `/api/ops/events/${stream}/${eventId}/skip`,
      headers: { "Idempotency-Key": idempotency("ops-skip") },
      data
    });
  }
};

export const aiOpsApi = {
  dashboard() {
    return request<import("../types").AiOpsDashboardResponse>({
      method: "GET",
      url: "/api/ai/ops/dashboard"
    });
  },
  getAnomalyDetection() {
    return request<import("../types").AiAnomalyDetectionResponse>({
      method: "GET",
      url: "/api/ai/ops/anomaly-detection"
    });
  },
  mcpTools() {
    return request<import("../types").AiMcpToolsMetaResponse>({
      method: "GET",
      url: "/api/ai/mcp/tools"
    });
  }
};

export const tcmRagApi = {
  monograph(medicineId: number, role: "DOCTOR" | "PHARMACIST" = "DOCTOR", sections?: string[]) {
    return request<import("../types").RagMonographResponse>({
      method: "GET",
      url: `/api/ai/rag/medicines/${medicineId}/monograph`,
      params: {
        role,
        ...(sections && sections.length ? { sections: sections.join(",") } : {})
      }
    });
  },
  status() {
    return request<import("../types").RagSidecarStatusResponse>({
      method: "GET",
      url: "/api/ai/rag/status"
    });
  }
};
