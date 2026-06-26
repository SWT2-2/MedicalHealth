import { idempotency, request, withBearer } from "./http";
import type {
  ChargeBill,
  CaptchaChallenge,
  DispenseOrder,
  InvoiceRecord,
  LoginResponse,
  MedicalItem,
  MedicalRecordHome,
  MedicalTask,
  MedicineItem,
  PageResult,
  PatientDraft,
  PharmacyInventory,
  PharmacyInventoryDraft,
  PharmacyReturn,
  PrescriptionRecord,
  QueueTicket,
  RegistrationRecord,
  RefundRecord,
  ScheduleItem,
  TreatmentTask,
  VisitCase
} from "../types";

export const authApi = {
  captcha() {
    return request<CaptchaChallenge>({
      method: "GET",
      url: "/api/auth/captcha"
    });
  },
  login(username: string, password: string, activeRole: string, captchaId?: string, captcha?: string) {
    return request<LoginResponse>({
      method: "POST",
      url: "/api/auth/login",
      data: { username, password, activeRole, captchaId, captcha }
    });
  },
  me() {
    return request<any>({ method: "GET", url: "/api/auth/me" });
  }
};

export const patientApi = {
  register(patient: PatientDraft, password = "password") {
    return request<{ patientId: number }>({
      method: "POST",
      url: "/api/patient/register",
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
  departments() {
    return request<any[]>({ method: "GET", url: "/api/catalog/departments" });
  },
  prescriptionTemplates(params: Record<string, any> = {}) {
    return request<PageResult<any>>({
      method: "GET",
      url: "/api/catalog/prescription-templates",
      params: { size: 50, status: "ENABLED", ...params }
    });
  },
  createScheduleSuggestion(data: any) {
    return request<any>({ method: "POST", url: "/api/catalog/schedule-suggestions", data });
  },
  checkScheduleConflicts(id: number) {
    return request<any>({ method: "POST", url: `/api/catalog/schedule-suggestions/${id}/conflicts/check` });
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
  cancel(id: number, reason = "窗口退号") {
    return request<RegistrationRecord>({
      method: "POST",
      url: `/api/registrations/${id}/cancel`,
      headers: { "Idempotency-Key": idempotency("cancel-registration") },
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
  accept(ticketId: number) {
    return request<QueueTicket>({
      method: "POST",
      url: `/api/registrations/queue/${ticketId}/accept`,
      headers: { "Idempotency-Key": idempotency("accept") }
    });
  }
};

export const billingApi = {
  bills(token?: string, params: Record<string, any> = {}) {
    return request<ChargeBill[]>({ method: "GET", url: "/api/billing/charge-bills", headers: withBearer(token), params });
  },
  pay(id: number, token?: string) {
    return request<any>({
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
      data: { amount, reason, operatorId: "cashier_demo" }
    });
  },
  approveRefund(id: number) {
    return request<RefundRecord>({
      method: "POST",
      url: `/api/billing/refunds/${id}/approve`,
      data: { operatorId: "cashier_demo" }
    });
  },
  invoice(id: number) {
    return request<InvoiceRecord>({
      method: "POST",
      url: `/api/billing/charge-bills/${id}/invoices`,
      data: { operatorId: "cashier_demo" }
    });
  },
  invoices(id: number) {
    return request<InvoiceRecord[]>({ method: "GET", url: `/api/billing/charge-bills/${id}/invoices` });
  },
  reprintInvoice(id: number) {
    return request<InvoiceRecord>({ method: "POST", url: `/api/billing/invoices/${id}/reprint` });
  },
  settlements(params: Record<string, any> = {}) {
    return request<any[]>({ method: "GET", url: "/api/billing/settlements", params });
  },
  createSettlement(settlementDate: string) {
    return request<any>({ method: "POST", url: "/api/billing/settlements", data: { settlementDate } });
  },
  confirmSettlement(id: number) {
    return request<any>({
      method: "POST",
      url: `/api/billing/settlements/${id}/confirm`,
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
  reviewReport(id: number) {
    return request<any>({ method: "POST", url: `/api/medical-tech/ai-preliminary-reports/${id}/review`, data: { action: "ADOPT", reviewComment: "已复核采纳。" } });
  },
  reviewImage(id: number) {
    return request<any>({ method: "POST", url: `/api/medical-tech/image-analysis/${id}/review`, data: { action: "ADOPT", reviewComment: "影像分析已复核。" } });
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
  complete(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/treatment/tasks/${id}/complete`, data });
  }
};

export const prescriptionApi = {
  create(data: any) {
    return request<PrescriptionRecord>({ method: "POST", url: "/api/prescriptions", data });
  },
  aiReview(id: number, data: any) {
    return request<any>({ method: "POST", url: `/api/prescriptions/${id}/ai-review`, data });
  },
  confirm(id: number, data: any) {
    return request<PrescriptionRecord>({ method: "POST", url: `/api/prescriptions/${id}/confirm`, data });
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
    return request<any[]>({ method: "GET", url: "/api/ai/prompt-templates" });
  },
  records(params: Record<string, any> = {}) {
    return request<any[]>({ method: "GET", url: "/api/ai/records", params: { size: 20, ...params } });
  },
  knowledgeDocs() {
    return request<any[]>({ method: "GET", url: "/api/ai/knowledge/documents" });
  },
  rag(data: any) {
    return request<any>({ method: "POST", url: "/api/ai/knowledge/rag/query", data });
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
  finalStream(sessionNo: string) {
    return request<any>({ method: "GET", url: `/api/ai/stream-sessions/${sessionNo}/final-result` });
  }
};

export const notificationApi = {
  list(params: Record<string, any> = {}) {
    return request<any[]>({ method: "GET", url: "/api/notifications", params: { size: 20, ...params } });
  }
};

export const opsApi = {
  targets() {
    return request<any[]>({ method: "GET", url: "/api/ops/targets" });
  },
  outbox() {
    return request<any[]>({ method: "GET", url: "/api/ops/events/outbox" });
  },
  inbox() {
    return request<any[]>({ method: "GET", url: "/api/ops/events/inbox" });
  }
};
