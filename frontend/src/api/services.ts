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
  me() {
    return request<any>({ method: "GET", url: "/api/auth/me" });
  },
  adminRoles() {
    return request<AuthRoleDefinition[]>({ method: "GET", url: "/api/auth/admin/roles" });
  },
  adminPermissions() {
    return request<AuthPermissionDefinition[]>({ method: "GET", url: "/api/auth/admin/permissions" });
  },
  bindAccountRoles(accountId: number, data: any) {
    return request<any>({ method: "PUT", url: `/api/auth/admin/accounts/${accountId}/roles`, data });
  },
  replaceRolePermissions(roleCode: string, permissionCodes: string[], reason: string) {
    return request<any>({
      method: "PUT",
      url: `/api/auth/admin/roles/${roleCode}/permissions`,
      data: { permissionCodes, reason }
    });
  }
};

export const patientApi = {
  register(patient: PatientDraft, password = "password") {
    return request<{ patientId: number }>({
      method: "POST",
      url: "/api/patient/register",
      skipAuth: true,
      data: {
        realName: patient.realName,
        phone: patient.phone,
        gender: patient.gender,
        password,
        birthDate: patient.birthDate,
        idDocumentType: patient.idDocumentType,
        idDocumentNo: patient.idDocumentNo,
        address: patient.address,
        emergencyContactName: "家属",
        emergencyContactPhone: "13924000002"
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
  updateProfile(token: string | undefined, data: any) {
    return request<any>({
      method: "PUT",
      url: "/api/patient/profile",
      headers: withBearer(token),
      data
    });
  },
  triage(token: string, data: any) {
    return request<any>({
      method: "POST",
      url: "/api/triage/consult",
      headers: withBearer(token),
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
    return request<DepartmentCatalogItem>({ method: "POST", url: "/api/catalog/departments", data });
  },
  updateDepartment(id: number, data: any) {
    return request<DepartmentCatalogItem>({ method: "PUT", url: `/api/catalog/departments/${id}`, data });
  },
  staff(params: Record<string, any> = {}) {
    return request<PageResult<any>>({ method: "GET", url: "/api/catalog/staff", params: { size: 100, ...params } });
  },
  staffDetail(id: number) {
    return request<any>({ method: "GET", url: `/api/catalog/staff/${id}` });
  },
  createStaff(data: any) {
    return request<any>({ method: "POST", url: "/api/catalog/staff", data });
  },
  updateStaff(id: number, data: any) {
    return request<any>({ method: "PUT", url: `/api/catalog/staff/${id}`, data });
  },
  disableStaff(id: number, reason: string) {
    return request<any>({ method: "POST", url: `/api/catalog/staff/${id}/disable`, data: { reason } });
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
    return request<PrescriptionTemplateCatalogItem>({ method: "POST", url: "/api/catalog/prescription-templates", data });
  },
  updatePrescriptionTemplate(id: number, data: any) {
    return request<PrescriptionTemplateCatalogItem>({ method: "PUT", url: `/api/catalog/prescription-templates/${id}`, data });
  },
  disablePrescriptionTemplate(id: number) {
    return request<PrescriptionTemplateCatalogItem>({ method: "POST", url: `/api/catalog/prescription-templates/${id}/disable` });
  },
  createMedicine(data: any) {
    return request<MedicineCatalogItem>({ method: "POST", url: "/api/catalog/medicines", data });
  },
  updateMedicine(id: number, data: any) {
    return request<MedicineCatalogItem>({ method: "PUT", url: `/api/catalog/medicines/${id}`, data });
  },
  disableMedicine(id: number) {
    return request<MedicineCatalogItem>({ method: "POST", url: `/api/catalog/medicines/${id}/disable` });
  },
  createMedicalItem(data: any) {
    return request<MedicalCatalogItem>({ method: "POST", url: "/api/catalog/medical-items", data });
  },
  updateMedicalItem(id: number, data: any) {
    return request<MedicalCatalogItem>({ method: "PUT", url: `/api/catalog/medical-items/${id}`, data });
  },
  disableMedicalItem(id: number) {
    return request<MedicalCatalogItem>({ method: "POST", url: `/api/catalog/medical-items/${id}/disable` });
  },
  createScheduleSuggestion(data: any) {
    return request<ScheduleSuggestionDraft>({ method: "POST", url: "/api/catalog/schedule-suggestions", data });
  },
  scheduleSuggestions(params: Record<string, any> = {}) {
    return request<ScheduleSuggestionDraft[]>({ method: "GET", url: "/api/catalog/schedule-suggestions", params });
  },
  scheduleSuggestion(id: number) {
    return request<ScheduleSuggestionDraft>({ method: "GET", url: `/api/catalog/schedule-suggestions/${id}` });
  },
  checkScheduleConflicts(id: number) {
    return request<any>({ method: "POST", url: `/api/catalog/schedule-suggestions/${id}/conflicts/check` });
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
      data: { amount, reason, operatorId: "cashier_demo" }
    });
  },
  refunds(id: number) {
    return request<RefundRecord[]>({ method: "GET", url: `/api/billing/charge-bills/${id}/refunds` });
  },
  approveRefund(id: number) {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/approve`,
      headers: { "Idempotency-Key": idempotency("approve-refund") },
      data: { operatorId: "cashier_demo" }
    });
  },
  failRefund(id: number) {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/approve`,
      headers: { "Idempotency-Key": idempotency("fail-refund") },
      data: { operatorId: "cashier_demo", simulateFailure: true, note: "前端验证退费失败关闭分支" }
    });
  },
  rejectRefund(id: number, rejectReason = "收费员复核拒绝退费") {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/reject`,
      headers: { "Idempotency-Key": idempotency("reject-refund") },
      data: { operatorId: "cashier_demo", rejectReason }
    });
  },
  manualCloseRefund(id: number, reason = "退款失败后人工关闭", allowArchive = true) {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/manual-close`,
      headers: { "Idempotency-Key": idempotency("manual-close-refund") },
      data: { operatorId: "cashier_demo", reason, allowArchive }
    });
  },
  invoice(id: number) {
    return request<InvoiceRecord>({
      method: "POST",
      url: `/api/billing/charge-bills/${id}/invoices`,
      headers: { "Idempotency-Key": idempotency("invoice") },
      data: { operatorId: "cashier_demo" }
    });
  },
  invoices(id: number) {
    return request<InvoiceRecord[]>({ method: "GET", url: `/api/billing/charge-bills/${id}/invoices` });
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
      data: { operatorId: "cashier_demo" }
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
    return request<any>({ method: "PUT", url: `/api/outpatient/visit-cases/${visitCaseId}/initial-consultation`, data });
  },
  diagnosis(visitCaseId: number, data: any) {
    return request<any>({ method: "POST", url: `/api/outpatient/visit-cases/${visitCaseId}/diagnoses`, data });
  },
  aiSuggestion(visitCaseId: number, data: any) {
    return request<any>({ method: "POST", url: `/api/outpatient/visit-cases/${visitCaseId}/ai-suggestions`, data });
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
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/sample-collect` });
  },
  accept(id: number) {
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/accept` });
  },
  start(id: number) {
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/start` });
  },
  complete(id: number, executionSummary = "项目执行完成。") {
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/complete`, data: { executionSummary } });
  },
  generateAiReport(id: number, extraInput: any) {
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/ai-preliminary-reports/generate`, data: { extraInput } });
  },
  imageAnalysis(id: number, extraInput: any) {
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/image-analysis`, data: { extraInput } });
  },
  reviewReport(id: number, data: Record<string, any> = {}) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/ai-preliminary-reports/${id}/review`,
      data: { action: "ADOPT", reviewComment: "已复核采纳。", ...data }
    });
  },
  reviewImage(id: number, data: Record<string, any> = {}) {
    return request<any>({
      method: "POST",
      url: `/api/medical-tech/image-analysis/${id}/review`,
      data: { action: "ADOPT", reviewComment: "影像分析已复核。", ...data }
    });
  },
  finalResult(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/medical-tech/tasks/${id}/final-result`, data });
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
  accept(id: number) {
    return request<any>({ method: "POST", url: `/api/treatment/tasks/${id}/accept` });
  },
  start(id: number) {
    return request<any>({ method: "POST", url: `/api/treatment/tasks/${id}/start` });
  },
  record(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/treatment/tasks/${id}/execution-records`, data });
  },
  records(id: number) {
    return request<any[]>({ method: "GET", url: `/api/treatment/tasks/${id}/execution-records` });
  },
  correctRecord(recordId: number, data: any) {
    return request<any>({ method: "POST", url: `/api/treatment/execution-records/${recordId}/correct`, data });
  },
  complete(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/treatment/tasks/${id}/complete`, data });
  },
  manualReview(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/treatment/tasks/${id}/manual-reviews/resolve`, data });
  },
  manualReviews(id: number) {
    return request<any[]>({ method: "GET", url: `/api/treatment/tasks/${id}/manual-reviews` });
  }
};

export const prescriptionApi = {
  create(data: any) {
    return request<PrescriptionRecord>({ method: "POST", url: "/api/prescriptions", data });
  },
  detail(id: number) {
    return request<PrescriptionRecord>({ method: "GET", url: `/api/prescriptions/${id}` });
  },
  aiReview(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/prescriptions/${id}/ai-review`, data });
  },
  confirm(id: number, data: any) {
    return request<PrescriptionRecord>({ method: "POST", url: `/api/prescriptions/${id}/confirm`, data });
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
    return request<PharmacyInventory>({ method: "POST", url: "/api/pharmacy/inventory", data });
  },
  updateInventory(id: number, data: PharmacyInventoryDraft) {
    return request<PharmacyInventory>({ method: "PUT", url: `/api/pharmacy/inventory/${id}`, data });
  },
  disableInventory(id: number) {
    return request<PharmacyInventory>({ method: "POST", url: `/api/pharmacy/inventory/${id}/disable` });
  },
  prepare(id: number) {
    return request<DispenseOrder>({ method: "POST", url: `/api/pharmacy/dispense-orders/${id}/prepare`, data: { remarks: "备药完成。" } });
  },
  dispense(id: number) {
    return request<DispenseOrder>({ method: "POST", url: `/api/pharmacy/dispense-orders/${id}/dispense`, data: { remarks: "发药完成。" } });
  },
  returnOrder(id: number, reason = "窗口退药") {
    return request<PharmacyReturn>({ method: "POST", url: `/api/pharmacy/dispense-orders/${id}/returns`, data: { reason } });
  },
  listReturns(id: number) {
    return request<PharmacyReturn[]>({ method: "GET", url: `/api/pharmacy/dispense-orders/${id}/returns` });
  },
  completeReturn(id: number, data: Record<string, any> = {}) {
    return request<PharmacyReturn>({ method: "POST", url: `/api/pharmacy/returns/${id}/complete`, data });
  }
};

export const medicalRecordApi = {
  generate(data: any) {
    return request<any>({ method: "POST", url: "/api/medical-record/generate", data });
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
    return request<any>({ method: "POST", url: "/api/case-archives/check", params: { visitCaseId }, data });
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
    return request<KnowledgeDocumentItem>({ method: "POST", url: "/api/ai/knowledge/documents", data });
  },
  setKnowledgeDocumentEnabled(id: number, enabled: boolean) {
    return request<KnowledgeDocumentItem>({ method: "PUT", url: `/api/ai/knowledge/documents/${id}/enabled`, params: { enabled } });
  },
  knowledgeChunks(id: number) {
    return request<KnowledgeChunkItem[]>({ method: "GET", url: `/api/ai/knowledge/documents/${id}/chunks` });
  },
  createEmbeddingJob(documentId: number) {
    return request<EmbeddingJobItem>({ method: "POST", url: `/api/ai/knowledge/documents/${documentId}/embedding-jobs` });
  },
  executeEmbeddingJob(jobNo: string) {
    return request<EmbeddingJobItem>({ method: "POST", url: `/api/ai/knowledge/embedding-jobs/${jobNo}/execute` });
  },
  vectorIndexes() {
    return request<VectorIndexItem[]>({ method: "GET", url: "/api/ai/knowledge/vector-indexes" });
  },
  activateVectorIndex(indexVersion: string) {
    return request<VectorIndexItem>({ method: "POST", url: `/api/ai/knowledge/vector-indexes/${indexVersion}/activate` });
  },
  setVectorIndexEnabled(indexVersion: string, enabled: boolean) {
    return request<VectorIndexItem>({ method: "PUT", url: `/api/ai/knowledge/vector-indexes/${indexVersion}/enabled`, params: { enabled } });
  },
  rag(data: any) {
    return request<RagQueryResult>({ method: "POST", url: "/api/ai/knowledge/rag/query", data });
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
  streamStatus(sessionNo: string) {
    return request<any>({ method: "GET", url: `/api/ai/stream-sessions/${sessionNo}` });
  },
  streamChunks(sessionNo: string, afterSequence?: number) {
    return request<any[]>({
      method: "GET",
      url: `/api/ai/stream-sessions/${sessionNo}/chunks`,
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
