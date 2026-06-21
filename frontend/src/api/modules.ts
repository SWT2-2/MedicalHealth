import { gatewayUrl, request } from './client'
import { mockLogin, notifications, workItems } from './mock'
import type {
  AuthMeResponse,
  AiScenario,
  AiStreamCreatePayload,
  AiStreamSession,
  LoginResponse,
  NotificationItem,
  AiReviewResult,
  AiSuggestionDraft,
  ArchiveResult,
  AiPreliminaryReport,
  FinalResult,
  ImageAiAnalysis,
  DoctorSummary,
  MedicalOrder,
  MedicalRecordItem,
  MedicalTechTask,
  DispenseOrder,
  ChargeBill,
  InvoiceRecord,
  PatientRegisterResponse,
  PaymentRecord,
  PermissionResponse,
  PatientLoginResponse,
  PatientInfoResponse,
  PreConsultationSession,
  Prescription,
  PrescriptionTemplateDetail,
  PrescriptionTemplateSummary,
  PharmacyReturn,
  RefundRecord,
  QueueTicket,
  RegistrationRecord,
  RoleCode,
  ScheduleSnapshot,
  SettlementRecord,
  TreatmentExecutionRecord,
  TreatmentManualReview,
  TreatmentTask,
  TriageResult,
  VisitCase,
  VisitOverview,
  WorkItem,
} from './types'

interface NotificationResponse {
  notificationId: number | string
  cursor: number | string
  title: string
  content: string
  status: 'UNREAD' | 'READ' | string
  primaryTopic?: string
  topics?: string[]
  readAt?: string | null
  createdAt: string
}

interface CursorPullResponse {
  nextCursor?: number | string
  hasMore: boolean
  notifications: NotificationResponse[]
}

function toNotificationItem(item: NotificationResponse): NotificationItem {
  return {
    id: String(item.notificationId),
    title: item.title,
    content: item.content,
    topic: item.primaryTopic ?? item.topics?.[0] ?? '',
    read: item.status === 'READ' || Boolean(item.readAt),
    cursor: String(item.cursor),
    createdAt: item.createdAt,
  }
}

function mockNotificationResponse(item: NotificationItem): NotificationResponse {
  return {
    notificationId: item.id,
    cursor: item.cursor,
    title: item.title,
    content: item.content,
    status: item.read ? 'READ' : 'UNREAD',
    primaryTopic: item.topic,
    readAt: item.read ? item.createdAt : null,
    createdAt: item.createdAt,
  }
}

function mockRoleFromStorage(): RoleCode {
  const role = localStorage.getItem('clinic.role') as RoleCode | null
  return role ?? 'DOCTOR'
}

export const authApi = {
  login(payload: { username: string; password: string; loginType?: 'STAFF' | 'PATIENT'; activeRole?: RoleCode }) {
    return request<LoginResponse>(
      {
        url: '/api/auth/login',
        method: 'post',
        data: payload,
      },
      () => mockLogin(payload.activeRole ?? 'DOCTOR'),
    )
  },
  switchRole(role: RoleCode) {
    return request<LoginResponse>({ url: '/api/auth/switch-role', method: 'post', data: { activeRole: role } }, () => mockLogin(role))
  },
  me() {
    return request<AuthMeResponse>({ url: '/api/auth/me', method: 'get' }, () => {
      const session = mockLogin(mockRoleFromStorage())
      return {
        accountId: session.accountId ?? 'local-account',
        username: session.username ?? 'demo',
        activeRole: session.activeRole,
        roles: session.roles,
        patientId: session.patientId,
        staffId: session.staffId,
        departmentId: session.departmentId,
        profileId: session.profileId,
        tenant: session.tenant,
        accountStatus: session.accountStatus,
        permissionsVersion: session.permissionsVersion ?? 1,
        tokenVersion: session.tokenVersion ?? 0,
      }
    })
  },
  permissions() {
    return request<PermissionResponse>({ url: '/api/auth/permissions', method: 'get' }, () => {
      const session = mockLogin(mockRoleFromStorage())
      return {
        activeRole: session.activeRole,
        permissions: session.permissions ?? ['auth.me', 'auth.permissions'],
        permissionsVersion: session.permissionsVersion ?? 1,
      }
    })
  },
  logout() {
    return request<void>({ url: '/api/auth/logout', method: 'post' })
  },
}

export const catalogJourneyApi = {
  listMedicines() {
    return request<Record<string, unknown>>(
      { url: '/api/catalog/medicines', method: 'get' },
      () => pageRecords([{ id: 2, drugName: 'Ibuprofen Tablet', status: 'ENABLED' }]),
    ).then(normalizeList)
  },
  listMedicalItems() {
    return request<Record<string, unknown>>(
      { url: '/api/catalog/medical-items', method: 'get' },
      () => pageRecords([{ id: 1, itemName: 'Chest CT', itemType: 'EXAMINATION', status: 'ENABLED' }]),
    ).then(normalizeList)
  },
  listPrescriptionTemplates() {
    return request<PrescriptionTemplateSummary[]>(
      { url: '/api/catalog/prescription-templates', method: 'get' },
      () => [{ id: 1, name: 'URI Template', status: 'ENABLED' }],
    ).then(normalizeList)
  },
  getPrescriptionTemplate(templateId: string | number) {
    return request<PrescriptionTemplateDetail>(
      { url: `/api/catalog/prescription-templates/${templateId}`, method: 'get' },
      () => ({
        id: templateId,
        name: 'URI Template',
        status: 'ENABLED',
        items: [{
          medicineId: 2,
          medicineName: 'Ibuprofen Tablet',
          dosage: '0.2g',
          frequency: 'tid',
          usageMethod: 'oral',
          days: 3,
          quantity: 1,
        }],
      }),
    )
  },
  createPrescriptionTemplate(payload: Record<string, unknown>) {
    return request<PrescriptionTemplateDetail>(
      { url: '/api/catalog/prescription-templates', method: 'post', data: payload },
      () => ({
        id: `tpl-${Date.now()}`,
        templateCode: String(payload.templateCode ?? `TPL${Date.now()}`),
        name: String(payload.name ?? 'Personal Template'),
        scope: String(payload.scope ?? 'PERSONAL'),
        status: 'ENABLED',
        items: (payload.items as PrescriptionTemplateDetail['items']) ?? [],
      }),
    )
  },
  disablePrescriptionTemplate(templateId: string | number) {
    return request<PrescriptionTemplateDetail>(
      { url: `/api/catalog/prescription-templates/${templateId}/disable`, method: 'post' },
      () => ({ id: templateId, name: `Template ${templateId}`, status: 'DISABLED', items: [] }),
    )
  },
}

export const patientCompatApi = {
  login(username: string, password: string) {
    return request<PatientLoginResponse>(
      { url: '/api/patient/login', method: 'post', data: { username, password } },
      () => ({
        ...mockLogin('PATIENT'),
        patientId: 'P20260617001',
        profileStatus: 'COMPLETE',
        profileCompletionHints: [],
      }),
    )
  },
  info() {
    return request<PatientInfoResponse>({ url: '/api/patient/info', method: 'get' })
  },
}

export const workspaceApi = {
  list(role: RoleCode): Promise<WorkItem[]> {
    const endpoint: Record<RoleCode, string> = {
      PATIENT: '/api/registration/list',
      DOCTOR: '/api/outpatient/doctor/visit-overviews',
      MEDICAL_TECH: '/api/medical-tech/tasks',
      EXAM_DOCTOR: '/api/medical-tech/tasks?taskType=EXAMINATION',
      LAB_DOCTOR: '/api/medical-tech/tasks?taskType=LAB_TEST',
      TREATMENT: '/api/treatment/tasks',
      PHARMACY: '/api/pharmacy/dispense-orders',
      CASHIER: '/api/billing/charge-bills',
      ADMIN: '/api/ops/events/dead-letters',
    }
    return request<WorkItem[]>({ url: endpoint[role], method: 'get' }, () => workItems[role])
  },
  runAction(role: RoleCode, itemId: string, action: string) {
    const endpoints: Record<RoleCode, string> = {
      PATIENT: action === 'pay' ? `/api/billing/charge-bills/${itemId}/pay` : '/api/triage/consult',
      DOCTOR: action === 'ai' ? `/api/outpatient/visit-cases/${itemId}/ai-suggestions` : `/api/outpatient/visit-cases/${itemId}/medical-orders/confirm`,
      MEDICAL_TECH: action === 'ai' ? `/api/medical-tech/tasks/${itemId}/ai-preliminary-reports/generate` : `/api/medical-tech/tasks/${itemId}/final-result`,
      EXAM_DOCTOR: action === 'ai' ? `/api/medical-tech/tasks/${itemId}/ai-preliminary-reports/generate` : `/api/medical-tech/tasks/${itemId}/final-result`,
      LAB_DOCTOR: action === 'ai' ? `/api/medical-tech/tasks/${itemId}/ai-preliminary-reports/generate` : `/api/medical-tech/tasks/${itemId}/final-result`,
      TREATMENT: action === 'complete' ? `/api/treatment/tasks/${itemId}/complete` : `/api/treatment/tasks/${itemId}/execution-records`,
      PHARMACY: action === 'return' ? `/api/pharmacy/dispense-orders/${itemId}/returns` : `/api/pharmacy/dispense-orders/${itemId}/dispense`,
      CASHIER: action === 'invoice' ? `/api/billing/charge-bills/${itemId}/invoices` : `/api/billing/charge-bills/${itemId}/pay`,
      ADMIN: action === 'schedule' ? '/api/catalog/schedule-suggestions' : '/api/ai/knowledge/rag/query',
    }
    const tomorrow = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString().slice(0, 10)
    const payloadByRole: Record<RoleCode, Record<string, unknown>> = {
      PATIENT: action === 'pay'
        ? { paymentMethod: 'SIMULATED', operatorSource: 'PATIENT_PORTAL' }
        : {
            chiefComplaint: '发热咳嗽三天',
            symptomDescription: '伴咽痛和乏力',
            medicalHistory: '无特殊既往史',
            visitPurpose: '希望推荐科室和医生',
          },
      DOCTOR: action === 'ai'
        ? {
            suggestionType: 'DIAGNOSIS',
            contentJson: '{"chiefComplaint":"发热咳嗽","reviewRequired":true}',
            source: 'WORKSPACE',
          }
        : {
            orderType: 'EXAMINATION',
            itemId: 1,
            itemName: 'Chest CT',
            quantity: 1,
            instructions: '医生工作台快速确认',
          },
      MEDICAL_TECH: action === 'ai'
        ? { forceDegraded: true, extraInput: { source: 'workspace', taskId: itemId } }
        : {
            resultContent: '工作台快速录入最终检查/检验结果，已由医技人员确认。',
            conclusion: '未见明显急性异常',
          },
      EXAM_DOCTOR: action === 'ai'
        ? { forceDegraded: true, extraInput: { source: 'workspace', taskId: itemId, taskType: 'EXAMINATION' } }
        : {
            resultContent: '检查医生已完成人工复核并录入最终检查结果。',
            conclusion: '未见明显急性异常',
          },
      LAB_DOCTOR: action === 'ai'
        ? { forceDegraded: true, extraInput: { source: 'workspace', taskId: itemId, taskType: 'LAB_TEST' } }
        : {
            resultContent: '检验医生已完成人工复核并录入最终检验结果。',
            conclusion: '指标未见明显异常',
          },
      TREATMENT: action === 'complete'
        ? { executionSummary: '处置已在通用工作台确认完成', materialsUsed: '工作台快速闭合' }
        : { executionContent: '处置执行记录由通用工作台快速录入', materialsUsed: '工作台快速记录' },
      PHARMACY: action === 'return'
        ? { reason: '患者申请退药，药房工作台快速受理' }
        : { remarks: '药房工作台快速确认发药' },
      CASHIER: action === 'invoice'
        ? { operatorId: 'cashier' }
        : { paymentMethod: 'SIMULATED', operatorSource: 'CASHIER_DESK' },
      ADMIN: action === 'schedule'
        ? {
            departmentId: 1,
            startDate: tomorrow,
            endDate: tomorrow,
            doctorProfileIds: [1],
            constraints: { source: 'workspace' },
            stream: false,
          }
        : { scenario: 'TRIAGE', keyword: 'cough fever respiratory', topK: 3 },
    }
    return request<{ ok: boolean; action: string; itemId: string }>(
      { url: endpoints[role], method: 'post', data: payloadByRole[role] },
      () => ({ ok: true, action, itemId }),
    )
  },
}

export const notificationApi = {
  pull(cursor?: string) {
    return request<CursorPullResponse>(
      { url: '/api/notifications/pull', method: 'get', params: { afterCursor: cursor } },
      () => ({
        nextCursor: notifications[0]?.cursor,
        hasMore: false,
        notifications: notifications.map(mockNotificationResponse),
      }),
    )
      .then((response) => ({
        nextCursor: response.nextCursor,
        hasMore: response.hasMore,
        notifications: response.notifications.map(toNotificationItem),
      }))
  },
  markRead(ids: string[]) {
    const notificationIds = ids.map((id) => Number(id))
    return request<NotificationResponse[]>(
      { url: '/api/notifications/read', method: 'patch', data: { notificationIds } },
      () => notifications.filter((item) => ids.includes(item.id)).map((item) => ({
        ...mockNotificationResponse(item),
        status: 'READ',
        readAt: new Date().toISOString(),
      })),
    ).then((items) => items.map(toNotificationItem))
  },
}

export const aiApi = {
  createStream(payload: AiStreamCreatePayload) {
    return request<AiStreamSession>(
      { url: '/api/ai/stream-sessions', method: 'post', data: payload },
      () => ({
        streamSessionNo: `mock-${Date.now()}`,
        status: 'OPEN',
        sseUrl: gatewayUrl('/api/ai/stream-sessions/mock/events'),
        streamAccessToken: 'mock-stream-token',
      }),
    )
  },
  createBusinessStream(payload: AiStreamCreatePayload) {
    const endpoints: Partial<Record<AiScenario, string>> = {
      TRIAGE: '/api/triage/consult/stream',
      PRE_CONSULTATION_CHAT: '/api/triage/consult/stream',
      DIAGNOSTIC_ASSIST: '/api/outpatient/ai-suggestions/stream',
      ORDER_SUGGESTION: '/api/outpatient/ai-suggestions/stream',
      PRESCRIPTION_REVIEW: '/api/prescription/check/stream',
      MEDICAL_RECORD_DRAFT: '/api/medical-record/generate/stream',
      EXAMINATION_REPORT_ASSIST: '/api/medical-tech/ai-preliminary-reports/stream',
      LAB_REPORT_ASSIST: '/api/medical-tech/ai-preliminary-reports/stream',
      IMAGE_ANALYSIS: '/api/medical-tech/ai-preliminary-reports/stream',
    }
    return request<AiStreamSession>(
      { url: endpoints[payload.scenario] ?? '/api/ai/stream-sessions', method: 'post', data: payload },
      () => ({
        streamSessionNo: `mock-${Date.now()}`,
        status: 'OPEN',
        sseUrl: gatewayUrl('/api/ai/stream-sessions/mock/events'),
        streamAccessToken: 'mock-stream-token',
      }),
    )
  },
  streamStatus(sessionNo: string) {
    return request<AiStreamSession>(
      { url: `/api/ai/stream-sessions/${sessionNo}`, method: 'get' },
      () => ({
        streamSessionNo: sessionNo,
        status: 'COMPLETED',
        sseUrl: gatewayUrl(`/api/ai/stream-sessions/${sessionNo}/events`),
        streamAccessToken: 'mock-stream-token',
        finalResult: 'mock stream final result',
        chunks: [{ sequenceNo: 1, content: 'mock stream final result', finalChunk: true }],
      }),
    )
  },
}

export const roleAiScenario: Record<RoleCode, AiScenario> = {
  PATIENT: 'TRIAGE',
  DOCTOR: 'DIAGNOSTIC_ASSIST',
  MEDICAL_TECH: 'EXAMINATION_REPORT_ASSIST',
  EXAM_DOCTOR: 'EXAMINATION_REPORT_ASSIST',
  LAB_DOCTOR: 'LAB_REPORT_ASSIST',
  TREATMENT: 'ORDER_SUGGESTION',
  PHARMACY: 'PRESCRIPTION_REVIEW',
  CASHIER: 'MEDICAL_RECORD_DRAFT',
  ADMIN: 'SCHEDULE_SUGGESTION',
}

const clinicalFallback = {
  patientId: '1001',
  sessionId: '6201',
  registrationId: '7301',
  registrationBillId: '8401',
  queueTicketId: '9501',
  visitCaseId: '10601',
  prescriptionId: '11701',
  prescriptionBillId: '12801',
  aiReviewId: '13901',
  medicalOrderId: '14001',
  medicalOrderBillId: '15101',
  medicalRecordId: '16201',
  draftId: '17301',
}

function firstSchedule(): ScheduleSnapshot {
  return {
    scheduleId: '5101',
    doctorProfileId: '1',
    staffId: '301',
    doctorName: '李医生',
    departmentId: '1',
    departmentName: '呼吸内科',
    scheduleDate: '2026-06-21',
    timeSlot: 'MORNING',
    remainingQuota: 12,
    registrationFee: 25,
    status: 'OPEN',
  }
}

function normalizeList<T>(value: T[] | { records?: T[]; content?: T[]; list?: T[] }): T[] {
  if (Array.isArray(value)) return value
  return value.records ?? value.content ?? value.list ?? []
}

export const patientJourneyApi = {
  register(payload: Record<string, unknown>) {
    return request<PatientRegisterResponse>(
      { url: '/api/patient/register', method: 'post', data: payload },
      () => ({
        patientId: clinicalFallback.patientId,
        patientNo: 'P20260620001',
        profileStatus: 'COMPLETE',
        accountBindingStatus: 'BOUND',
      }),
    )
  },
  info() {
    return request<PatientInfoResponse>(
      { url: '/api/patient/info', method: 'get' },
      () => ({
        patientId: clinicalFallback.patientId,
        patientNo: 'P20260620001',
        realName: '陈晓',
        phone: '13800000000',
        status: 'ACTIVE',
        profileStatus: 'COMPLETE',
        accountBindingStatus: 'BOUND',
      }),
    )
  },
  createPreConsultation(payload: Record<string, unknown>) {
    return request<PreConsultationSession>(
      { url: '/api/patient/pre-consultations', method: 'post', data: payload },
      () => ({
        sessionId: clinicalFallback.sessionId,
        sessionNo: 'PRE20260620001',
        patientId: clinicalFallback.patientId,
        status: 'CREATED',
        chiefComplaint: String(payload.chiefComplaint ?? ''),
        symptomDescription: String(payload.symptomDescription ?? ''),
      }),
    )
  },
  appendPreConsultationMessage(sessionId: string | number, content: string) {
    return request<PreConsultationSession>(
      { url: `/api/patient/pre-consultations/${sessionId}/messages`, method: 'post', data: { content } },
      () => ({
        sessionId,
        patientId: clinicalFallback.patientId,
        status: 'IN_PROGRESS',
        conversationSummary: content,
      }),
    )
  },
  triage(sessionId: string | number) {
    return request<TriageResult>(
      { url: `/api/patient/pre-consultations/${sessionId}/triage`, method: 'post', data: {} },
      () => ({
        sessionId,
        departmentId: '1',
        departmentName: '呼吸内科',
        recommendedDoctors: [{
          doctorProfileId: '1',
          staffId: '301',
          doctorName: '李医生',
          title: '主任医师',
          specialty: '呼吸道感染',
          registrationFee: 25,
          canRegister: true,
        }],
        reason: '持续咳嗽伴低热，建议呼吸内科优先就诊。',
        urgency: 'NORMAL',
        suggestedVisitType: 'OUTPATIENT',
        summary: 'AI 预问诊已完成，推荐呼吸内科。',
        aiRecordId: 'AI-TRIAGE-001',
        aiCallStatus: 'SUCCEEDED',
        promptVersion: 'triage-v1',
        ragHitSummary: '命中呼吸道感染知识片段。',
      }),
    )
  },
  listDoctors(departmentId?: string | number) {
    return request<DoctorSummary[]>(
      { url: '/api/doctor/list', method: 'get', params: { departmentId } },
      () => [{
        doctorId: '1',
        doctorProfileId: '1',
        staffId: '301',
        doctorName: '李医生',
        departmentId: departmentId ?? '1',
        departmentName: '呼吸内科',
        title: '主任医师',
        specialty: '呼吸道感染',
        registrationFee: 25,
        canRegister: true,
        availableSchedules: [firstSchedule()],
      }],
    ).then((items) => normalizeList(items).map((item) => ({
      ...item,
      doctorProfileId: item.doctorProfileId ?? item.doctorId,
    })))
  },
  listSchedules(doctorProfileId?: string | number) {
    return request<ScheduleSnapshot[]>(
      { url: '/api/catalog/schedules/available', method: 'get', params: { doctorProfileId } },
      () => [firstSchedule()],
    ).then(normalizeList)
  },
  createRegistration(payload: Record<string, unknown>) {
    return request<RegistrationRecord>(
      { url: '/api/registration/create', method: 'post', data: payload },
      () => ({
        id: clinicalFallback.registrationId,
        registrationNo: 'REG20260620001',
        patientId: clinicalFallback.patientId,
        preConsultationSessionId: clinicalFallback.sessionId,
        scheduleId: firstSchedule().scheduleId,
        departmentId: firstSchedule().departmentId,
        departmentName: firstSchedule().departmentName,
        doctorProfileId: firstSchedule().doctorProfileId,
        doctorStaffId: firstSchedule().staffId,
        doctorName: firstSchedule().doctorName,
        appointmentDate: firstSchedule().scheduleDate,
        timeSlot: firstSchedule().timeSlot,
        registrationFee: firstSchedule().registrationFee,
        status: 'CREATED',
        paymentStatus: 'UNPAID',
        chargeBillId: clinicalFallback.registrationBillId,
      }),
    )
  },
  payChargeBill(chargeBillId: string | number) {
    return request<Record<string, unknown>>(
      {
        url: `/api/billing/charge-bills/${chargeBillId}/pay`,
        method: 'post',
        data: { paymentMethod: 'MOCK', operatorSource: 'frontend', traceId: `frontend-${Date.now()}` },
      },
      () => ({ chargeBillId, status: 'PAID', paymentRecordId: `PAY-${chargeBillId}` }),
    )
  },
  listChargeBills() {
    return request<ChargeBill[]>(
      { url: '/api/billing/charge-bills', method: 'get' },
      () => [
        {
          id: clinicalFallback.registrationBillId,
          billNo: 'CB-REG-20260620001',
          businessType: 'REGISTRATION',
          businessId: clinicalFallback.registrationId,
          patientId: clinicalFallback.patientId,
          totalAmount: firstSchedule().registrationFee,
          paidAmount: firstSchedule().registrationFee,
          status: 'PAID',
          paidAt: new Date().toISOString(),
        },
        {
          id: clinicalFallback.prescriptionBillId,
          billNo: 'CB-RX-20260620001',
          businessType: 'PRESCRIPTION',
          businessId: clinicalFallback.prescriptionId,
          patientId: clinicalFallback.patientId,
          totalAmount: 128,
          paidAmount: 128,
          status: 'PAID',
          paidAt: new Date().toISOString(),
        },
      ],
    ).then(normalizeList)
  },
  listRegistrations() {
    return request<RegistrationRecord[]>(
      { url: '/api/registration/list', method: 'get' },
      () => [{
        id: clinicalFallback.registrationId,
        registrationNo: 'REG20260620001',
        patientId: clinicalFallback.patientId,
        scheduleId: firstSchedule().scheduleId,
        departmentId: firstSchedule().departmentId,
        departmentName: firstSchedule().departmentName,
        doctorProfileId: firstSchedule().doctorProfileId,
        doctorName: firstSchedule().doctorName,
        appointmentDate: firstSchedule().scheduleDate,
        paymentStatus: 'PAID',
        status: 'WAITING',
        chargeBillId: clinicalFallback.registrationBillId,
        queueTicketId: clinicalFallback.queueTicketId,
      }],
    ).then(normalizeList)
  },
  cancelRegistration(registrationId: string | number, reason = 'patient cancelled from portal') {
    return request<RegistrationRecord>(
      {
        url: '/api/registration/cancel',
        method: 'post',
        params: { registrationId },
        data: { reason },
        headers: { 'Idempotency-Key': `frontend-registration-cancel-${registrationId}-${Date.now()}` },
      },
      () => ({
        id: registrationId,
        status: 'CANCELLED',
        paymentStatus: 'CANCELLED',
        chargeBillId: clinicalFallback.registrationBillId,
        queueTicketId: clinicalFallback.queueTicketId,
      }),
    )
  },
  listPrescriptions() {
    return request<Prescription[]>(
      { url: '/api/prescription/list', method: 'get' },
      () => [{
        id: clinicalFallback.prescriptionId,
        prescriptionId: clinicalFallback.prescriptionId,
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        status: 'CONFIRMED',
        chargeBillId: clinicalFallback.prescriptionBillId,
      }],
    ).then(normalizeList)
  },
  listMedicalRecords() {
    return request<MedicalRecordItem[]>(
      { url: '/api/medical-record/list', method: 'get' },
      () => [{
        id: clinicalFallback.medicalRecordId,
        recordId: clinicalFallback.medicalRecordId,
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        status: 'SAVED',
        archiveStatus: 'ARCHIVED',
      }],
    ).then(normalizeList)
  },
  getMedicalRecord(recordId: string | number) {
    return request<MedicalRecordItem>(
      { url: '/api/medical-record/detail', method: 'get', params: { recordId } },
      () => ({
        id: recordId,
        recordId,
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        patientName: '陈晓',
        status: 'CONFIRMED',
        archiveStatus: 'ARCHIVED',
        chiefComplaint: '咳嗽三天伴低热',
        presentIllness: '咳嗽三天，体温 37.8C，咽痛，无胸痛',
        pastHistory: '无特殊病史',
        physicalExam: '咽部充血，双肺未闻及明显干湿啰音',
        auxiliaryExamSummary: '血常规未见明显异常',
        treatmentSummary: '已完成雾化处置和对症用药审核',
        diagnosis: '急性上呼吸道感染',
        treatmentAdvice: '按医嘱用药，症状加重及时复诊',
      }),
    )
  },
  listTreatmentRecords() {
    return request<Record<string, unknown>[]>(
      { url: '/api/treatment/tasks/mine', method: 'get' },
      () => [{
        id: 'TRT-1001',
        itemName: '雾化处置',
        status: 'COMPLETED',
        visitCaseId: clinicalFallback.visitCaseId,
        executionSummary: '已完成雾化处置并记录材料使用',
      }],
    ).then(normalizeList)
  },
  listDispenseOrders() {
    return request<Record<string, unknown>[]>(
      { url: '/api/pharmacy/dispense-orders/mine', method: 'get' },
      () => [{
        id: 'DP-1001',
        prescriptionId: clinicalFallback.prescriptionId,
        status: 'DISPENSED',
        returnStatus: 'NONE',
        items: [{ drugName: 'Ibuprofen Tablet', quantity: 1 }],
      }],
    ).then(normalizeList)
  },
}

export const doctorJourneyApi = {
  listQueue(doctorProfileId: string | number, appointmentDate?: string) {
    return request<QueueTicket[]>(
      { url: '/api/registrations/queue', method: 'get', params: { doctorProfileId, appointmentDate } },
      () => [{
        id: clinicalFallback.queueTicketId,
        registrationId: clinicalFallback.registrationId,
        patientId: clinicalFallback.patientId,
        departmentId: firstSchedule().departmentId,
        doctorProfileId,
        appointmentDate: appointmentDate ?? firstSchedule().scheduleDate,
        queueNo: 3,
        status: 'WAITING',
      }],
    ).then(normalizeList)
  },
  callNext(doctorProfileId: string | number, appointmentDate?: string) {
    return request<QueueTicket>(
      { url: '/api/registrations/queue/call-next', method: 'post', params: { doctorProfileId, appointmentDate } },
      () => ({
        id: clinicalFallback.queueTicketId,
        registrationId: clinicalFallback.registrationId,
        patientId: clinicalFallback.patientId,
        doctorProfileId,
        appointmentDate: appointmentDate ?? firstSchedule().scheduleDate,
        queueNo: 3,
        status: 'CALLED',
      }),
    )
  },
  acceptQueue(ticketId: string | number) {
    return request<QueueTicket>(
      { url: `/api/registrations/queue/${ticketId}/accept`, method: 'post' },
      () => ({
        id: ticketId,
        registrationId: clinicalFallback.registrationId,
        patientId: clinicalFallback.patientId,
        doctorProfileId: firstSchedule().doctorProfileId,
        appointmentDate: firstSchedule().scheduleDate,
        queueNo: 3,
        status: 'ACCEPTED',
      }),
    )
  },
  listVisitOverviews() {
    return request<VisitOverview[]>(
      { url: '/api/outpatient/doctor/visit-overviews', method: 'get' },
      () => [{
        visitCaseId: clinicalFallback.visitCaseId,
        id: clinicalFallback.visitCaseId,
        registrationId: clinicalFallback.registrationId,
        patientId: clinicalFallback.patientId,
        patientName: '陈晓',
        queueTicketId: clinicalFallback.queueTicketId,
        status: 'ACCEPTED',
        chiefComplaint: '咳嗽三天伴低热',
        triageSummary: 'AI 建议呼吸内科，优先排查上呼吸道感染。',
        updatedAt: '2026-06-20 11:40',
      }],
    ).then(normalizeList)
  },
  getVisitByRegistration(registrationId: string | number) {
    return request<VisitCase>(
      { url: '/api/outpatient/visit-cases/by-registration', method: 'get', params: { registrationId } },
      () => ({
        id: clinicalFallback.visitCaseId,
        registrationId,
        patientId: clinicalFallback.patientId,
        patientName: '陈晓',
        status: 'ACCEPTED',
        chiefComplaint: '咳嗽三天伴低热',
      }),
    )
  },
  saveInitial(visitCaseId: string | number, payload: Record<string, unknown>) {
    return request<Record<string, unknown>>(
      { url: `/api/outpatient/visit-cases/${visitCaseId}/initial-consultation`, method: 'put', data: payload },
      () => ({ visitCaseId, status: 'INITIAL_RECORDED', ...payload }),
    )
  },
  saveDiagnosis(visitCaseId: string | number, payload: Record<string, unknown>) {
    return request<Record<string, unknown>>(
      { url: `/api/outpatient/visit-cases/${visitCaseId}/diagnoses`, method: 'post', data: payload },
      () => ({ visitCaseId, diagnosisId: 'DX-1', ...payload }),
    )
  },
  createAiSuggestion(visitCaseId: string | number, payload: Record<string, unknown>) {
    return request<AiSuggestionDraft>(
      {
        url: `/api/outpatient/visit-cases/${visitCaseId}/ai-suggestions`,
        method: 'post',
        data: {
          suggestionType: payload.suggestionType ?? 'MEDICAL_ORDER',
          contentJson: JSON.stringify(payload),
        },
      },
      () => ({
        aiSuggestionId: 'AS-1',
        aiRecordId: 'AI-DIAG-001',
        visitCaseId,
        diagnosisSuggestions: ['急性上呼吸道感染'],
        examinationSuggestions: ['血常规', '胸部影像'],
        treatmentSuggestions: ['雾化处置'],
        prescriptionSuggestions: ['布洛芬片'],
        summary: '结合预问诊和体征，建议检查后对症治疗。',
      }),
    )
  },
  confirmMedicalOrder(visitCaseId: string | number, payload: Record<string, unknown>) {
    return request<MedicalOrder>(
      {
        url: `/api/outpatient/visit-cases/${visitCaseId}/medical-orders/confirm`,
        method: 'post',
        data: payload,
        headers: { 'Idempotency-Key': `frontend-order-${visitCaseId}-${Date.now()}` },
      },
      () => ({
        id: clinicalFallback.medicalOrderId,
        medicalOrderId: clinicalFallback.medicalOrderId,
        visitCaseId,
        orderType: String(payload.orderType ?? 'EXAMINATION'),
        itemName: String(payload.itemName ?? '血常规'),
        status: 'CONFIRMED',
        chargeBillId: clinicalFallback.medicalOrderBillId,
      }),
    )
  },
  createPrescription(payload: Record<string, unknown>) {
    return request<Prescription>(
      { url: '/api/prescriptions', method: 'post', data: payload },
      () => ({
        id: clinicalFallback.prescriptionId,
        prescriptionId: clinicalFallback.prescriptionId,
        visitCaseId: payload.visitCaseId as string | number,
        patientId: payload.patientId as string | number,
        status: 'DRAFT',
      }),
    )
  },
  aiReviewPrescription(prescriptionId: string | number, payload: Record<string, unknown>) {
    return request<AiReviewResult>(
      { url: `/api/prescriptions/${prescriptionId}/ai-review`, method: 'post', data: payload },
      () => ({
        id: clinicalFallback.aiReviewId,
        aiReviewId: clinicalFallback.aiReviewId,
        aiRecordId: 'AI-RX-001',
        riskLevel: 'LOW',
        status: 'PASSED',
      }),
    )
  },
  confirmPrescription(prescriptionId: string | number, aiReviewRecordId?: string | number) {
    return request<Prescription>(
      { url: `/api/prescriptions/${prescriptionId}/confirm`, method: 'post', data: { aiReviewRecordId } },
      () => ({
        id: prescriptionId,
        prescriptionId,
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        status: 'CONFIRMED',
        aiReviewId: aiReviewRecordId,
        chargeBillId: clinicalFallback.prescriptionBillId,
        confirmedAiReviewId: aiReviewRecordId,
        aiReview: {
          id: aiReviewRecordId,
          aiReviewId: aiReviewRecordId,
          riskLevel: 'LOW',
          reviewStatus: 'CONFIRMED_BOUND',
          medicationSuggestions: 'AI审核通过，可由医生确认后使用。',
          interactionWarnings: '未发现明确药物相互作用风险。',
        },
      }),
    )
  },
  listPrescriptions(params?: Record<string, unknown>) {
    return request<Prescription[]>(
      { url: '/api/prescriptions/doctor/history', method: 'get', params },
      () => [{
        id: clinicalFallback.prescriptionId,
        prescriptionId: clinicalFallback.prescriptionId,
        prescriptionNo: 'RX20260620001',
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        status: 'CONFIRMED',
        confirmedAiReviewId: clinicalFallback.aiReviewId,
        chargeBillId: clinicalFallback.prescriptionBillId,
        diagnosisSummary: '急性上呼吸道感染',
        aiReview: {
          id: clinicalFallback.aiReviewId,
          aiReviewId: clinicalFallback.aiReviewId,
          riskLevel: 'LOW',
          reviewStatus: 'CONFIRMED_BOUND',
          medicationSuggestions: '可短期对症用药。',
          interactionWarnings: '未发现明确药物相互作用风险。',
        },
      }],
    ).then(normalizeList)
  },
  listMedicalTechResults(visitCaseId: string | number) {
    return request<MedicalTechTask[]>(
      { url: '/api/medical-tech/visit-results', method: 'get', params: { visitCaseId } },
      () => [{
        ...mockMedicalTechTask('EXAMINATION', 'FINAL_RESULT_CONFIRMED'),
        id: medicalTechFallback.examinationTaskId,
        visitCaseId,
        finalResult: {
          id: medicalTechFallback.finalResultId,
          taskId: medicalTechFallback.examinationTaskId,
          resultContent: '检查执行完成，未见明显急性异常。',
          conclusion: '未见明显急性异常',
          confirmedByStaffId: '301',
          confirmedAt: new Date().toISOString(),
        },
      }],
    ).then(normalizeList)
  },
  generateMedicalRecordDraft(payload: Record<string, unknown>) {
    return request<MedicalRecordItem>(
      { url: '/api/medical-records/drafts/generate', method: 'post', data: payload },
      () => ({
        draftId: clinicalFallback.draftId,
        visitCaseId: payload.visitCaseId as string | number,
        patientId: payload.patientId as string | number,
        status: 'DRAFT_GENERATED',
        ...(payload.content as Record<string, unknown>),
      }),
    ).then((record) => ({ ...record, draftId: record.draftId ?? record.id }))
  },
  saveMedicalRecord(payload: Record<string, unknown>) {
    return request<MedicalRecordItem>(
      { url: '/api/medical-records', method: 'post', data: payload },
      () => ({
        id: clinicalFallback.medicalRecordId,
        recordId: clinicalFallback.medicalRecordId,
        visitCaseId: payload.visitCaseId as string | number,
        patientId: payload.patientId as string | number,
        status: 'SAVED',
      }),
    )
  },
  listMedicalRecords(params?: Record<string, unknown>) {
    return request<MedicalRecordItem[]>(
      { url: '/api/medical-records', method: 'get', params },
      () => [{
        id: clinicalFallback.medicalRecordId,
        recordId: clinicalFallback.medicalRecordId,
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        patientName: '陈晓',
        status: 'SAVED',
        archiveStatus: 'ARCHIVED',
        chiefComplaint: '咳嗽三天伴低热',
        diagnosis: '急性上呼吸道感染',
      }],
    ).then(normalizeList)
  },
  getMedicalRecord(recordId: string | number) {
    return request<MedicalRecordItem>(
      { url: `/api/medical-records/${recordId}`, method: 'get' },
      () => ({
        id: recordId,
        recordId,
        visitCaseId: clinicalFallback.visitCaseId,
        patientId: clinicalFallback.patientId,
        patientName: '陈晓',
        status: 'CONFIRMED',
        archiveStatus: 'ARCHIVED',
        chiefComplaint: '咳嗽三天伴低热',
        presentIllness: '咳嗽三天，体温 37.8C，咽痛，无胸痛',
        pastHistory: '无特殊病史',
        physicalExam: '咽部充血，双肺未闻及明显干湿啰音',
        auxiliaryExamSummary: '检查/检验结果由医生复核后归档',
        treatmentSummary: '已完成门诊处置和用药审核',
        diagnosis: '急性上呼吸道感染',
        treatmentAdvice: '对症治疗，必要时复诊',
      }),
    )
  },
  archiveVisit(visitCaseId: string | number) {
    const checklist = {
      paymentCompleted: true,
      refundInProgress: false,
      medicalTechResultCompleted: true,
      treatmentCompleted: true,
      dispenseCompleted: true,
      notificationFailed: false,
      aiDegraded: true,
      ragMissed: false,
    }
    return request<ArchiveResult>(
      { url: '/api/case-archives/archive', method: 'post', data: { visitCaseId, checklist } },
      () => ({
        archiveId: `ARCH-${visitCaseId}`,
        visitCaseId,
        status: 'ARCHIVED',
        archiveStatus: 'ARCHIVED',
      }),
    )
  },
}

const medicalTechFallback = {
  examinationTaskId: '21001',
  labTaskId: '21002',
  aiReportId: '22001',
  imageAnalysisId: '23001',
  finalResultId: '24001',
}

function mockMedicalTechTask(taskType: 'EXAMINATION' | 'LAB_TEST', status = 'CREATED'): MedicalTechTask {
  const isExam = taskType === 'EXAMINATION'
  return {
    id: isExam ? medicalTechFallback.examinationTaskId : medicalTechFallback.labTaskId,
    taskNo: isExam ? 'MT-EXAM-20260620001' : 'MT-LAB-20260620001',
    taskType,
    status,
    medicalOrderId: isExam ? '14001' : '14002',
    visitCaseId: clinicalFallback.visitCaseId,
    registrationId: clinicalFallback.registrationId,
    patientId: clinicalFallback.patientId,
    chargeBillId: isExam ? clinicalFallback.medicalOrderBillId : '15102',
    paymentRecordId: isExam ? `PAY-${clinicalFallback.medicalOrderBillId}` : 'PAY-15102',
    itemId: isExam ? '1' : '2',
    itemName: isExam ? 'Chest CT' : 'Blood Routine',
    executionSummary: status === 'COMPLETED' || status === 'FINAL_RESULT_CONFIRMED'
      ? 'Image captured and ready for AI review'
      : undefined,
  }
}

function mockMedicalTechTaskById(taskId: string | number, status = 'CREATED'): MedicalTechTask {
  const taskType = String(taskId) === medicalTechFallback.labTaskId || String(taskId).startsWith('LAB')
    ? 'LAB_TEST'
    : 'EXAMINATION'
  return { ...mockMedicalTechTask(taskType, status), id: taskId }
}

export const medicalTechJourneyApi = {
  listByType(taskType: 'EXAMINATION' | 'LAB_TEST') {
    return request<MedicalTechTask[]>(
      { url: '/api/medical-tech/tasks', method: 'get', params: { taskType } },
      () => [mockMedicalTechTask(taskType)],
    ).then(normalizeList)
  },
  listMine() {
    return request<MedicalTechTask[]>(
      { url: '/api/medical-tech/tasks/mine', method: 'get' },
      () => [mockMedicalTechTask('EXAMINATION'), mockMedicalTechTask('LAB_TEST')],
    ).then(normalizeList)
  },
  getTask(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}`, method: 'get' },
      () => mockMedicalTechTaskById(taskId),
    )
  },
  collectSample(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/sample-collect`, method: 'post' },
      () => ({ ...mockMedicalTechTaskById(taskId, 'SAMPLE_COLLECTED'), sampleCollectedAt: new Date().toISOString() }),
    )
  },
  accept(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/accept`, method: 'post' },
      () => ({ ...mockMedicalTechTaskById(taskId, 'ACCEPTED'), acceptedAt: new Date().toISOString() }),
    )
  },
  start(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/start`, method: 'post' },
      () => ({ ...mockMedicalTechTaskById(taskId, 'IN_PROGRESS'), startedAt: new Date().toISOString() }),
    )
  },
  complete(taskId: string | number, executionSummary: string) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/complete`, method: 'post', data: { executionSummary } },
      () => ({ ...mockMedicalTechTaskById(taskId, 'COMPLETED'), executionSummary, completedAt: new Date().toISOString() }),
    )
  },
  createAiReport(taskId: string | number, reportContent: string) {
    return request<AiPreliminaryReport>(
      { url: `/api/medical-tech/tasks/${taskId}/ai-preliminary-reports`, method: 'post', data: { reportContent, source: 'frontend' } },
      () => ({
        id: medicalTechFallback.aiReportId,
        taskId,
        reportContent,
        source: 'frontend',
        status: 'READY_FOR_REVIEW',
        aiRecordId: 'AI-MT-REPORT-001',
        aiScenario: 'MEDICAL_TECH_REPORT',
      }),
    )
  },
  generateAiReport(taskId: string | number) {
    return request<AiPreliminaryReport>(
      {
        url: `/api/medical-tech/tasks/${taskId}/ai-preliminary-reports/generate`,
        method: 'post',
        data: { forceDegraded: true, extraInput: { imageId: `img-${taskId}`, source: 'frontend' } },
      },
      () => ({
        id: medicalTechFallback.aiReportId,
        taskId,
        reportContent: 'AI preliminary report: no obvious acute abnormality.',
        source: 'SPRING_AI',
        status: 'READY_FOR_REVIEW',
        aiRecordId: 'AI-MT-REPORT-001',
        aiRecordNo: 'AI-REPORT-20260620001',
        aiScenario: 'MEDICAL_TECH_REPORT',
        structuredResultJson: '{"riskLevel":"LOW"}',
      }),
    )
  },
  reviewAiReport(
    reportId: string | number,
    payload: {
      action?: 'ADOPT' | 'MODIFY' | 'REJECT'
      approved?: boolean
      modifiedReportContent?: string
      reviewComment: string
      version?: number
    },
  ) {
    return request<AiPreliminaryReport>(
      {
        url: `/api/medical-tech/ai-preliminary-reports/${reportId}/review`,
        method: 'post',
        data: payload,
      },
      () => ({
        id: reportId,
        taskId: medicalTechFallback.examinationTaskId,
        reportContent: payload.modifiedReportContent || 'AI preliminary report adopted.',
        status: payload.action === 'REJECT' ? 'REJECTED' : payload.action === 'MODIFY' ? 'MODIFIED_ADOPTED' : 'ADOPTED',
        aiRecordId: 'AI-MT-REPORT-001',
        reviewComment: payload.reviewComment,
      }),
    )
  },
  requestImageAnalysis(taskId: string | number) {
    return request<ImageAiAnalysis>(
      {
        url: `/api/medical-tech/tasks/${taskId}/image-analysis`,
        method: 'post',
        data: { forceDegraded: true, extraInput: { imageId: `img-${taskId}`, imageWidth: 1024, imageHeight: 768 } },
      },
      () => ({
        id: medicalTechFallback.imageAnalysisId,
        taskId,
        imageId: `img-${taskId}`,
        findingText: 'No obvious acute lesion detected.',
        riskLevel: 'LOW',
        confidence: '0.92',
        overlayJson: '{"checksum":"frontend","boxes":[{"x":120,"y":96,"w":240,"h":180}]}',
        source: 'SPRING_AI',
        reviewStatus: 'READY_FOR_REVIEW',
        aiRecordId: 'AI-IMAGE-001',
        aiRecordNo: 'AI-IMAGE-20260620001',
      }),
    )
  },
  reviewImageAnalysis(
    analysisId: string | number,
    payload: {
      action: 'ADOPT' | 'MODIFY' | 'REJECT'
      modifiedFindingText?: string
      modifiedOverlayJson?: string
      reviewComment: string
      version?: number
    },
  ) {
    return request<ImageAiAnalysis>(
      {
        url: `/api/medical-tech/image-analysis/${analysisId}/review`,
        method: 'post',
        data: payload,
      },
      () => ({
        id: analysisId,
        taskId: medicalTechFallback.examinationTaskId,
        imageId: `img-${medicalTechFallback.examinationTaskId}`,
        findingText: payload.modifiedFindingText || 'Medical tech reviewed finding: no obvious acute lesion',
        riskLevel: 'LOW',
        confidence: '0.92',
        overlayJson: payload.modifiedOverlayJson || '{"checksum":"frontend-reviewed","boxes":[{"x":120,"y":96,"w":240,"h":180}]}',
        reviewStatus: payload.action === 'REJECT' ? 'REJECTED' : payload.action === 'MODIFY' ? 'MODIFIED_ADOPTED' : 'ADOPTED',
        aiRecordId: 'AI-IMAGE-001',
        reviewComment: payload.reviewComment,
      }),
    )
  },
  confirmFinalResult(taskId: string | number, payload: { resultContent: string; conclusion?: string }) {
    return request<FinalResult>(
      {
        url: `/api/medical-tech/tasks/${taskId}/final-result`,
        method: 'post',
        data: payload,
      },
      () => ({
        id: medicalTechFallback.finalResultId,
        taskId,
        resultContent: payload.resultContent,
        conclusion: payload.conclusion,
        confirmedByStaffId: '301',
        confirmedAt: new Date().toISOString(),
      }),
    )
  },
}

const treatmentFallback = {
  taskId: '41001',
  recordId: '42001',
  correctionRecordId: '42002',
  manualReviewId: '43001',
}

function mockTreatmentTask(status = 'CREATED'): TreatmentTask {
  return {
    id: treatmentFallback.taskId,
    taskNo: 'TRT-20260620001',
    taskType: 'TREATMENT',
    status,
    medicalOrderId: '14003',
    visitCaseId: clinicalFallback.visitCaseId,
    registrationId: clinicalFallback.registrationId,
    patientId: clinicalFallback.patientId,
    chargeBillId: '15103',
    paymentRecordId: 'PAY-15103',
    itemId: '3',
    itemName: 'Nebulization Treatment',
    executionSummary: status === 'COMPLETED' ? 'Nebulization completed and materials recorded' : undefined,
  }
}

export const treatmentJourneyApi = {
  listByType(taskType: 'TREATMENT' = 'TREATMENT') {
    return request<TreatmentTask[]>(
      { url: '/api/treatment/tasks', method: 'get', params: { taskType } },
      () => [mockTreatmentTask()],
    ).then(normalizeList)
  },
  listMine() {
    return request<TreatmentTask[]>(
      { url: '/api/treatment/tasks/mine', method: 'get' },
      () => [mockTreatmentTask('ACCEPTED')],
    ).then(normalizeList)
  },
  getTask(taskId: string | number) {
    return request<TreatmentTask>(
      { url: `/api/treatment/tasks/${taskId}`, method: 'get' },
      () => ({ ...mockTreatmentTask(), id: taskId }),
    )
  },
  accept(taskId: string | number) {
    return request<TreatmentTask>(
      { url: `/api/treatment/tasks/${taskId}/accept`, method: 'post' },
      () => ({ ...mockTreatmentTask('ACCEPTED'), id: taskId, acceptedAt: new Date().toISOString() }),
    )
  },
  start(taskId: string | number) {
    return request<TreatmentTask>(
      { url: `/api/treatment/tasks/${taskId}/start`, method: 'post' },
      () => ({ ...mockTreatmentTask('IN_PROGRESS'), id: taskId, startedAt: new Date().toISOString() }),
    )
  },
  createExecutionRecord(taskId: string | number, payload: { executionContent: string; materialsUsed?: string }) {
    return request<TreatmentExecutionRecord>(
      { url: `/api/treatment/tasks/${taskId}/execution-records`, method: 'post', data: payload },
      () => ({
        id: treatmentFallback.recordId,
        taskId,
        executionContent: payload.executionContent,
        materialsUsed: payload.materialsUsed,
        operatorStaffId: '302',
        recordStatus: 'CONFIRMED',
        recordedAt: new Date().toISOString(),
      }),
    )
  },
  listExecutionRecords(taskId: string | number) {
    return request<TreatmentExecutionRecord[]>(
      { url: `/api/treatment/tasks/${taskId}/execution-records`, method: 'get' },
      () => [],
    ).then(normalizeList)
  },
  complete(taskId: string | number, payload: { executionSummary: string; materialsUsed?: string }) {
    return request<TreatmentTask>(
      { url: `/api/treatment/tasks/${taskId}/complete`, method: 'post', data: payload },
      () => ({
        ...mockTreatmentTask('COMPLETED'),
        id: taskId,
        completedAt: new Date().toISOString(),
        executionSummary: payload.executionSummary,
      }),
    )
  },
  correctExecutionRecord(recordId: string | number, payload: {
    executionContent: string
    materialsUsed?: string
    reason: string
  }) {
    return request<TreatmentExecutionRecord>(
      { url: `/api/treatment/execution-records/${recordId}/correct`, method: 'post', data: payload },
      () => ({
        id: treatmentFallback.correctionRecordId,
        taskId: treatmentFallback.taskId,
        executionContent: payload.executionContent,
        materialsUsed: payload.materialsUsed,
        recordStatus: 'CONFIRMED',
        correctedByRecordId: recordId,
        correctionReason: payload.reason,
        recordedAt: new Date().toISOString(),
      }),
    )
  },
  resolveManualReview(taskId: string | number, payload: {
    resolution: string
    reason: string
    financialReference?: string
    allowArchive: boolean
  }) {
    return request<TreatmentManualReview>(
      { url: `/api/treatment/tasks/${taskId}/manual-reviews/resolve`, method: 'post', data: payload },
      () => ({
        id: treatmentFallback.manualReviewId,
        taskId,
        ...payload,
        resolvedByStaffId: '302',
        resolvedAt: new Date().toISOString(),
      }),
    )
  },
  listManualReviews(taskId: string | number) {
    return request<TreatmentManualReview[]>(
      { url: `/api/treatment/tasks/${taskId}/manual-reviews`, method: 'get' },
      () => [],
    ).then(normalizeList)
  },
}

const pharmacyFallback = {
  dispenseOrderId: '31001',
  returnId: '32001',
  refundRecordId: '33001',
}

function mockDispenseOrder(status = 'WAITING', returnStatus = 'NONE'): DispenseOrder {
  return {
    id: pharmacyFallback.dispenseOrderId,
    dispenseNo: 'DSP-20260620001',
    status,
    returnStatus,
    prescriptionId: clinicalFallback.prescriptionId,
    prescriptionNo: 'RX-20260620001',
    visitCaseId: clinicalFallback.visitCaseId,
    registrationId: clinicalFallback.registrationId,
    patientId: clinicalFallback.patientId,
    doctorStaffId: '301',
    departmentId: '1',
    chargeBillId: clinicalFallback.prescriptionBillId,
    paymentRecordId: `PAY-${clinicalFallback.prescriptionBillId}`,
    paidAmount: 12,
    paidAt: '2026-06-20T11:56:00Z',
    preparedByStaffId: status === 'PREPARED' || status === 'DISPENSED' ? '501' : undefined,
    preparedAt: status === 'PREPARED' || status === 'DISPENSED' ? new Date().toISOString() : undefined,
    dispensedByStaffId: status === 'DISPENSED' ? '501' : undefined,
    dispensedAt: status === 'DISPENSED' ? new Date().toISOString() : undefined,
    remarks: status === 'DISPENSED' ? 'frontend dispensed' : undefined,
    items: [{
      id: '1',
      drugId: '2',
      drugName: 'Ibuprofen Tablet',
      dosage: '0.2g',
      usageMethod: 'oral',
      frequency: 'three times daily',
      durationDays: 3,
      quantity: 1,
      unitPrice: 12,
      amount: 12,
      remarks: 'use when fever occurs',
    }],
  }
}

function mockPharmacyReturn(status = 'RETURN_REQUESTED'): PharmacyReturn {
  return {
    id: pharmacyFallback.returnId,
    returnNo: 'RET-20260620001',
    dispenseOrderId: pharmacyFallback.dispenseOrderId,
    prescriptionId: clinicalFallback.prescriptionId,
    patientId: clinicalFallback.patientId,
    chargeBillId: clinicalFallback.prescriptionBillId,
    paymentRecordId: `PAY-${clinicalFallback.prescriptionBillId}`,
    refundRecordId: pharmacyFallback.refundRecordId,
    reason: 'frontend return request',
    status,
    requestedAt: '2026-06-20T11:58:00Z',
    completedAt: status === 'RETURNED' ? new Date().toISOString() : undefined,
  }
}

export const pharmacyJourneyApi = {
  inventory(status = 'ACTIVE') {
    return request<Record<string, unknown>[]>(
      { url: '/api/pharmacy/inventory', method: 'get', params: { status } },
      () => [
        { id: 'inv-1', drugId: 2, drugName: 'Ibuprofen Tablet', stockQuantity: 420, lockedQuantity: 0, availableQuantity: 420, unit: '盒', autoDispenseEnabled: true, status },
        { id: 'inv-2', drugId: 3, drugName: 'Amoxicillin Capsule', stockQuantity: 280, lockedQuantity: 0, availableQuantity: 280, unit: '盒', autoDispenseEnabled: true, status },
      ],
    ).then(normalizeList)
  },
  createInventory(payload: Record<string, unknown>) {
    return request<Record<string, unknown>>(
      { url: '/api/pharmacy/inventory', method: 'post', data: payload },
      () => ({ id: `inv-${Date.now()}`, ...payload, availableQuantity: Number(payload.stockQuantity ?? 0) - Number(payload.lockedQuantity ?? 0) }),
    )
  },
  updateInventory(inventoryId: string | number, payload: Record<string, unknown>) {
    return request<Record<string, unknown>>(
      { url: `/api/pharmacy/inventory/${inventoryId}`, method: 'put', data: payload },
      () => ({ id: inventoryId, ...payload, availableQuantity: Number(payload.stockQuantity ?? 0) - Number(payload.lockedQuantity ?? 0) }),
    )
  },
  disableInventory(inventoryId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/pharmacy/inventory/${inventoryId}/disable`, method: 'post' },
      () => ({ id: inventoryId, status: 'DISABLED' }),
    )
  },
  queue(status?: string) {
    return request<DispenseOrder[]>(
      { url: '/api/pharmacy/dispense-orders', method: 'get', params: { status } },
      () => [mockDispenseOrder(status === 'WAITING' ? 'WAITING' : 'WAITING')],
    ).then(normalizeList)
  },
  queueAlias() {
    return request<DispenseOrder[]>(
      { url: '/api/pharmacy/queue', method: 'get' },
      () => [mockDispenseOrder('WAITING')],
    ).then(normalizeList)
  },
  getOrder(orderId: string | number) {
    return request<DispenseOrder>(
      { url: `/api/pharmacy/dispense-orders/${orderId}`, method: 'get' },
      () => ({ ...mockDispenseOrder('WAITING'), id: orderId }),
    )
  },
  listMine() {
    return request<DispenseOrder[]>(
      { url: '/api/pharmacy/dispense-orders/mine', method: 'get' },
      () => [mockDispenseOrder('DISPENSED')],
    ).then(normalizeList)
  },
  prepare(orderId: string | number) {
    return request<DispenseOrder>(
      { url: `/api/pharmacy/dispense-orders/${orderId}/prepare`, method: 'post', data: { remarks: 'frontend prepared' } },
      () => ({ ...mockDispenseOrder('PREPARED'), id: orderId }),
    )
  },
  dispense(orderId: string | number) {
    return request<DispenseOrder>(
      { url: `/api/pharmacy/dispense-orders/${orderId}/dispense`, method: 'post', data: { remarks: 'frontend dispensed' } },
      () => ({ ...mockDispenseOrder('DISPENSED'), id: orderId }),
    )
  },
  requestReturn(orderId: string | number) {
    return request<PharmacyReturn>(
      {
        url: `/api/pharmacy/dispense-orders/${orderId}/returns`,
        method: 'post',
        data: { reason: 'frontend return request' },
      },
      () => ({ ...mockPharmacyReturn('RETURN_REQUESTED'), dispenseOrderId: orderId }),
    )
  },
  listReturns(orderId: string | number) {
    return request<PharmacyReturn[]>(
      { url: `/api/pharmacy/dispense-orders/${orderId}/returns`, method: 'get' },
      () => [mockPharmacyReturn('RETURN_REQUESTED')],
    ).then(normalizeList)
  },
}

const billingFallback = {
  chargeBillId: '41001',
  paymentRecordId: '42001',
  refundId: '43001',
  failedRefundId: '43002',
  invoiceId: '44001',
  settlementId: '45001',
}

function mockChargeBill(status = 'UNPAID'): ChargeBill {
  return {
    id: billingFallback.chargeBillId,
    billNo: 'CB-20260620001',
    businessType: 'PRESCRIPTION',
    businessId: clinicalFallback.prescriptionId,
    patientId: clinicalFallback.patientId,
    totalAmount: 128,
    paidAmount: status === 'UNPAID' ? 0 : 128,
    status,
    paidAt: status === 'UNPAID' ? undefined : new Date().toISOString(),
  }
}

function mockRefund(id = billingFallback.refundId, status = 'APPLIED'): RefundRecord {
  return {
    id,
    refundNo: `RF-${id}`,
    chargeBillId: billingFallback.chargeBillId,
    paymentRecordId: billingFallback.paymentRecordId,
    businessType: 'PRESCRIPTION',
    businessId: clinicalFallback.prescriptionId,
    patientId: clinicalFallback.patientId,
    amount: 12,
    status,
    reason: 'frontend refund',
    rejectReason: status === 'REJECTED' ? 'frontend rejection' : undefined,
    manualCloseReason: status === 'MANUAL_CLOSED' ? 'frontend manual close' : undefined,
    allowArchive: status === 'MANUAL_CLOSED' ? true : undefined,
  }
}

function mockInvoice(printedCount = 0): InvoiceRecord {
  return {
    id: billingFallback.invoiceId,
    invoiceNo: 'INV-20260620001',
    chargeBillId: billingFallback.chargeBillId,
    status: 'ISSUED',
    issuedAt: new Date().toISOString(),
    printedCount,
    lastPrintedAt: printedCount > 0 ? new Date().toISOString() : undefined,
    invoiceAmount: 128,
  }
}

function mockSettlement(status = 'GENERATED', exportCount = 0): SettlementRecord {
  return {
    id: billingFallback.settlementId,
    settlementDate: new Date().toISOString().slice(0, 10),
    totalPaidAmount: 128,
    totalRefundedAmount: 12,
    totalInvoiceAmount: 128,
    adjustmentAmount: 0,
    paymentCount: 1,
    refundCount: 1,
    invoiceCount: 1,
    status,
    adjustmentReason: 'frontend adjustment balanced',
    exportFormat: exportCount > 0 ? 'CSV' : undefined,
    exportCount,
  }
}

export const billingJourneyApi = {
  listBills() {
    return request<ChargeBill[]>(
      { url: '/api/billing/charge-bills', method: 'get' },
      () => [mockChargeBill('UNPAID')],
    ).then(normalizeList)
  },
  listAvailableSchedules(doctorProfileId?: string | number) {
    return patientJourneyApi.listSchedules(doctorProfileId)
  },
  createOfflineRegistration(payload: Record<string, unknown>) {
    return patientJourneyApi.createRegistration(payload)
  },
  cancelOfflineRegistration(registrationId: string | number, reason = 'cashier offline cancel') {
    return patientJourneyApi.cancelRegistration(registrationId, reason)
  },
  getBill(chargeBillId: string | number) {
    return request<ChargeBill>(
      { url: `/api/billing/charge-bills/${chargeBillId}`, method: 'get' },
      () => ({ ...mockChargeBill('UNPAID'), id: chargeBillId }),
    )
  },
  pay(chargeBillId: string | number) {
    return request<PaymentRecord>(
      {
        url: `/api/billing/charge-bills/${chargeBillId}/pay`,
        method: 'post',
        data: { paymentMethod: 'MOCK', operatorSource: 'cashier-frontend', traceId: `cashier-${Date.now()}` },
      },
      () => ({
        paymentRecordId: billingFallback.paymentRecordId,
        paymentNo: 'PAY-20260620001',
        chargeBillId,
        amount: 128,
        status: 'SUCCEEDED',
        paidAt: new Date().toISOString(),
      }),
    )
  },
  applyRefund(chargeBillId: string | number, amount = 12) {
    return request<RefundRecord>(
      {
        url: `/api/billing/charge-bills/${chargeBillId}/refunds`,
        method: 'post',
        data: { amount, reason: 'frontend refund', operatorId: 'cashier', businessType: 'PRESCRIPTION', businessId: clinicalFallback.prescriptionId },
      },
      () => mockRefund(billingFallback.refundId, 'APPLIED'),
    )
  },
  listRefunds(chargeBillId: string | number) {
    return request<RefundRecord[]>(
      { url: `/api/billing/charge-bills/${chargeBillId}/refunds`, method: 'get' },
      () => [mockRefund(billingFallback.refundId, 'SUCCEEDED')],
    ).then(normalizeList)
  },
  approveRefund(refundId: string | number, simulateFailure = false) {
    return request<RefundRecord>(
      { url: `/api/billing/refunds/${refundId}/approve`, method: 'post', data: { operatorId: 'cashier', note: 'frontend approve', simulateFailure } },
      () => mockRefund(refundId, simulateFailure ? 'FAILED' : 'SUCCEEDED'),
    )
  },
  rejectRefund(refundId: string | number) {
    return request<RefundRecord>(
      { url: `/api/billing/refunds/${refundId}/reject`, method: 'post', data: { rejectReason: 'frontend rejection', operatorId: 'cashier' } },
      () => mockRefund(refundId, 'REJECTED'),
    )
  },
  manualCloseRefund(refundId: string | number) {
    return request<RefundRecord>(
      { url: `/api/billing/refunds/${refundId}/manual-close`, method: 'post', data: { reason: 'frontend manual close', operatorId: 'cashier', allowArchive: true } },
      () => mockRefund(refundId, 'MANUAL_CLOSED'),
    )
  },
  issueInvoice(chargeBillId: string | number) {
    return request<InvoiceRecord>(
      { url: `/api/billing/charge-bills/${chargeBillId}/invoices`, method: 'post', data: { operatorId: 'cashier' } },
      () => ({ ...mockInvoice(0), chargeBillId }),
    )
  },
  listInvoices(chargeBillId: string | number) {
    return request<InvoiceRecord[]>(
      { url: `/api/billing/charge-bills/${chargeBillId}/invoices`, method: 'get' },
      () => [{ ...mockInvoice(0), chargeBillId }],
    ).then(normalizeList)
  },
  reprintInvoice(invoiceId: string | number) {
    return request<InvoiceRecord>(
      { url: `/api/billing/invoices/${invoiceId}/reprint`, method: 'post' },
      () => ({ ...mockInvoice(1), id: invoiceId }),
    )
  },
  createSettlement(settlementDate: string) {
    return request<SettlementRecord>(
      { url: '/api/billing/settlements', method: 'post', data: { settlementDate } },
      () => mockSettlement('GENERATED'),
    )
  },
  getSettlement(settlementId: string | number) {
    return request<SettlementRecord>(
      { url: `/api/billing/settlements/${settlementId}`, method: 'get' },
      () => ({ ...mockSettlement('CONFIRMED', 1), id: settlementId }),
    )
  },
  listSettlements(params: { dateFrom?: string, dateTo?: string, status?: string } = {}) {
    return request<SettlementRecord[]>(
      { url: '/api/billing/settlements', method: 'get', params },
      () => [{ ...mockSettlement('CONFIRMED', 1), ...params }],
    ).then(normalizeList)
  },
  confirmSettlementAdjustment(settlementId: string | number) {
    return request<SettlementRecord>(
      {
        url: `/api/billing/settlements/${settlementId}/adjustments/confirm`,
        method: 'post',
        data: { adjustmentAmount: 0, reason: 'frontend adjustment balanced', operatorId: 'cashier' },
      },
      () => ({ ...mockSettlement('GENERATED'), id: settlementId, adjustmentReason: 'frontend adjustment balanced' }),
    )
  },
  confirmSettlement(settlementId: string | number) {
    return request<SettlementRecord>(
      { url: `/api/billing/settlements/${settlementId}/confirm`, method: 'post', data: { operatorId: 'cashier' } },
      () => ({ ...mockSettlement('CONFIRMED'), id: settlementId }),
    )
  },
  exportSettlement(settlementId: string | number) {
    return request<SettlementRecord>(
      { url: `/api/billing/settlements/${settlementId}/export`, method: 'post', data: { exportFormat: 'CSV', operatorId: 'cashier' } },
      () => ({ ...mockSettlement('CONFIRMED', 1), id: settlementId }),
    )
  },
}

const adminFallback = {
  departmentId: '61001',
  staffId: '62001',
  doctorProfileId: '63001',
  knowledgeDocumentId: '64001',
  embeddingJobNo: 'EMB-20260620001',
  indexVersion: 'idx-20260620001',
  scheduleDraftId: '65001',
  scheduleItemId: '65011',
  promptTemplateId: '66001',
}

function pageRecords<T>(records: T[]) {
  return {
    records,
    total: records.length,
    pageNo: 1,
    pageSize: 10,
  }
}

export const adminJourneyApi = {
  permissions() {
    return authApi.permissions()
  },
  listRoleDefinitions() {
    return request<Record<string, unknown>[]>(
      { url: '/api/auth/admin/roles', method: 'get' },
    ).then(normalizeList)
  },
  listPermissionDefinitions() {
    return request<Record<string, unknown>[]>(
      { url: '/api/auth/admin/permissions', method: 'get' },
    ).then(normalizeList)
  },
  bindAccountRoles(accountId: string | number, payload: Record<string, unknown>) {
    return request<Record<string, unknown>>(
      { url: `/api/auth/admin/accounts/${accountId}/roles`, method: 'put', data: payload },
    )
  },
  replaceRolePermissions(roleCode: string, permissionCodes: string[], reason: string) {
    return request<Record<string, unknown>>(
      {
        url: `/api/auth/admin/roles/${roleCode}/permissions`,
        method: 'put',
        data: { permissionCodes, reason },
      },
    )
  },
  listDepartments() {
    return request<Record<string, unknown>[]>(
      { url: '/api/catalog/departments', method: 'get' },
      () => [{ id: '1', code: 'RESP', name: '呼吸内科', status: 'ENABLED' }],
    ).then(normalizeList)
  },
  createDepartment(payload?: { name?: string; triageKeywords?: string }) {
    const code = `ADM${Date.now()}`
    const name = payload?.name?.trim() || `Admin Dept ${code}`
    return request<Record<string, unknown>>(
      {
        url: '/api/catalog/departments',
        method: 'post',
        data: {
          code,
          name,
          departmentType: 'CLINICAL',
          location: 'A1',
          triageEnabled: true,
          triageKeywords: payload?.triageKeywords?.trim() || 'cough',
          description: 'frontend admin',
          sortOrder: 9,
          status: 'ENABLED',
        },
      },
      () => ({ id: adminFallback.departmentId, code, name, status: 'ENABLED' }),
    )
  },
  updateDepartment(departmentId: string | number, payload?: { name?: string; triageKeywords?: string }) {
    return request<Record<string, unknown>>(
      {
        url: `/api/catalog/departments/${departmentId}`,
        method: 'put',
        data: {
          code: `ADM${departmentId}`,
          name: payload?.name?.trim() || `Admin Dept Updated ${departmentId}`,
          departmentType: 'CLINICAL',
          location: 'A2',
          triageEnabled: true,
          triageKeywords: payload?.triageKeywords?.trim() || 'fever',
          description: 'frontend admin updated',
          sortOrder: 10,
          status: 'ENABLED',
        },
      },
      () => ({ id: departmentId, code: `ADM${departmentId}`, name: payload?.name?.trim() || `Admin Dept Updated ${departmentId}`, status: 'ENABLED' }),
    )
  },
  listStaff() {
    return request<Record<string, unknown>>(
      { url: '/api/catalog/staff', method: 'get' },
      () => pageRecords([{ id: adminFallback.staffId, staffNo: 'ADMSTAFF', name: 'Admin Staff', staffRole: 'NURSE', status: 'ACTIVE' }]),
    )
  },
  createStaff(departmentId: string | number, payload?: { name?: string }) {
    const staffNo = `AST${Date.now()}`
    const name = payload?.name?.trim() || `Admin Staff ${staffNo}`
    return request<Record<string, unknown>>(
      {
        url: '/api/catalog/staff',
        method: 'post',
        data: {
          staffNo,
          name,
          staffRole: 'NURSE',
          departmentId,
          title: 'Nurse',
          phone: `139${String(Date.now()).slice(-8)}`,
          status: 'ACTIVE',
          tenant: 'default',
        },
      },
      () => ({ id: adminFallback.staffId, staffNo, name, staffRole: 'NURSE', status: 'ACTIVE' }),
    )
  },
  disableStaff(staffId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/catalog/staff/${staffId}/disable`, method: 'post', data: { reason: 'frontend admin disable' } },
      () => ({ id: staffId, status: 'DISABLED' }),
    )
  },
  createDoctor(departmentId: string | number, payload?: { name?: string; specialty?: string }) {
    const staffNo = `ADOC${Date.now()}`
    const name = payload?.name?.trim() || `Admin Doctor ${staffNo}`
    return request<Record<string, unknown>>(
      {
        url: '/api/catalog/staff/doctors',
        method: 'post',
        data: {
          staffNo,
          name,
          staffRole: 'DOCTOR',
          departmentId,
          title: 'Attending',
          phone: `137${String(Date.now()).slice(-8)}`,
          status: 'ACTIVE',
          tenant: 'default',
          specialty: payload?.specialty?.trim() || 'general',
          introduction: 'frontend admin',
          registrationFee: 18,
          consultationCapacity: 8,
          canRegister: true,
        },
      },
      () => ({ id: adminFallback.doctorProfileId, doctorProfileId: adminFallback.doctorProfileId, staffId: '63002', name, canRegister: true }),
    )
  },
  updateDoctor(doctorProfileId: string | number, departmentId: string | number) {
    return request<Record<string, unknown>>(
      {
        url: `/api/catalog/staff/doctors/${doctorProfileId}`,
        method: 'put',
        data: {
          staffNo: `ADOC${doctorProfileId}`,
          name: `Admin Doctor Updated ${doctorProfileId}`,
          staffRole: 'DOCTOR',
          departmentId,
          title: 'Chief',
          phone: '13600000000',
          status: 'ACTIVE',
          tenant: 'default',
          specialty: 'general',
          introduction: 'frontend admin updated',
          registrationFee: 19,
          consultationCapacity: 9,
          canRegister: true,
        },
      },
      () => ({ id: doctorProfileId, doctorProfileId, name: `Admin Doctor Updated ${doctorProfileId}`, canRegister: true }),
    )
  },
  listCatalogItems() {
    return Promise.all([
      request<Record<string, unknown>>({ url: '/api/catalog/medicines', method: 'get' }, () => pageRecords([{ id: 2, medicineCode: 'MED-IBU', genericName: 'Ibuprofen Tablet', tradeName: 'Ibuprofen', status: 'ENABLED' }])),
      request<Record<string, unknown>>({ url: '/api/catalog/medical-items', method: 'get' }, () => pageRecords([{ id: 1, itemCode: 'EXAM-CT', name: 'Chest CT', itemType: 'EXAMINATION', status: 'ENABLED' }])),
      request<Record<string, unknown>>({ url: '/api/catalog/prescription-templates', method: 'get' }, () => pageRecords([{ id: 1, templateName: 'URI Template', status: 'ENABLED' }])),
    ])
  },
  createMedicine(payload?: { genericName?: string; tradeName?: string; specification?: string; price?: number }) {
    const medicineCode = `AMED${Date.now()}`
    const genericName = payload?.genericName?.trim() || `Admin Medicine ${medicineCode}`
    return request<Record<string, unknown>>(
      {
        url: '/api/catalog/medicines',
        method: 'post',
        data: {
          medicineCode,
          genericName,
          tradeName: payload?.tradeName?.trim() || genericName,
          specification: payload?.specification?.trim() || '0.2g*12',
          dosageForm: 'TABLET',
          unit: '盒',
          price: payload?.price ?? 18,
          stockUnit: '盒',
          status: 'ENABLED',
        },
      },
      () => ({ id: 62002, medicineCode, genericName, tradeName: payload?.tradeName?.trim() || genericName, status: 'ENABLED' }),
    )
  },
  updateMedicine(medicineId: string | number, payload?: { genericName?: string; tradeName?: string; specification?: string; price?: number }) {
    const medicineCode = `AMED${medicineId}`
    const genericName = payload?.genericName?.trim() || `Admin Medicine Updated ${medicineId}`
    return request<Record<string, unknown>>(
      {
        url: `/api/catalog/medicines/${medicineId}`,
        method: 'put',
        data: {
          medicineCode,
          genericName,
          tradeName: payload?.tradeName?.trim() || genericName,
          specification: payload?.specification?.trim() || '0.2g*12',
          dosageForm: 'TABLET',
          unit: '盒',
          price: payload?.price ?? 19,
          stockUnit: '盒',
          status: 'ENABLED',
        },
      },
      () => ({ id: medicineId, medicineCode, genericName, tradeName: payload?.tradeName?.trim() || genericName, status: 'ENABLED' }),
    )
  },
  disableMedicine(medicineId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/catalog/medicines/${medicineId}/disable`, method: 'post' },
      () => ({ id: medicineId, status: 'DISABLED' }),
    )
  },
  createMedicalItem(payload?: { name?: string; itemType?: string; price?: number; departmentId?: string | number; departmentName?: string }) {
    const itemCode = `AITM${Date.now()}`
    const name = payload?.name?.trim() || `Admin Medical Item ${itemCode}`
    return request<Record<string, unknown>>(
      {
        url: '/api/catalog/medical-items',
        method: 'post',
        data: {
          itemCode,
          name,
          itemType: payload?.itemType ?? 'EXAMINATION',
          price: payload?.price ?? 45,
          executionDepartmentId: payload?.departmentId,
          executionDepartmentName: payload?.departmentName ?? '管理端执行科室',
          sampleRequirement: '按项目要求采样或检查',
          bodyPart: '胸部',
          treatmentInstruction: '由对应岗位复核执行',
          status: 'ENABLED',
        },
      },
      () => ({ id: 62003, itemCode, name, itemType: payload?.itemType ?? 'EXAMINATION', status: 'ENABLED' }),
    )
  },
  updateMedicalItem(itemId: string | number, payload?: { name?: string; itemType?: string; price?: number; departmentId?: string | number; departmentName?: string }) {
    const itemCode = `AITM${itemId}`
    const name = payload?.name?.trim() || `Admin Medical Item Updated ${itemId}`
    return request<Record<string, unknown>>(
      {
        url: `/api/catalog/medical-items/${itemId}`,
        method: 'put',
        data: {
          itemCode,
          name,
          itemType: payload?.itemType ?? 'EXAMINATION',
          price: payload?.price ?? 48,
          executionDepartmentId: payload?.departmentId,
          executionDepartmentName: payload?.departmentName ?? '管理端执行科室',
          sampleRequirement: '按项目要求采样或检查',
          bodyPart: '胸部',
          treatmentInstruction: '由对应岗位复核执行',
          status: 'ENABLED',
        },
      },
      () => ({ id: itemId, itemCode, name, itemType: payload?.itemType ?? 'EXAMINATION', status: 'ENABLED' }),
    )
  },
  disableMedicalItem(itemId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/catalog/medical-items/${itemId}/disable`, method: 'post' },
      () => ({ id: itemId, status: 'DISABLED' }),
    )
  },
  createPrescriptionTemplate(payload?: { scope?: string; doctorProfileId?: string | number; departmentId?: string | number; name?: string }) {
    const code = `ATPL${Date.now()}`
    return catalogJourneyApi.createPrescriptionTemplate({
      templateCode: code,
      name: payload?.name?.trim() || `Admin Template ${code}`,
      scope: payload?.scope ?? 'PUBLIC',
      departmentId: payload?.departmentId ?? 1,
      doctorProfileId: payload?.doctorProfileId,
      description: 'frontend admin prescription template',
      status: 'ENABLED',
      items: [{
        medicineId: 2,
        medicineCode: 'MED-IBU',
        medicineName: 'Ibuprofen Tablet',
        dosage: '0.2g',
        frequency: 'tid',
        usageMethod: 'oral',
        days: 3,
        quantity: 1,
        unitPrice: 12,
        unit: '盒',
      }],
    })
  },
  disablePrescriptionTemplate(templateId: string | number) {
    return catalogJourneyApi.disablePrescriptionTemplate(templateId)
  },
  listKnowledgeDocuments() {
    return request<Record<string, unknown>[]>(
      { url: '/api/ai/knowledge/documents', method: 'get' },
      () => [{
        id: adminFallback.knowledgeDocumentId,
        documentNo: 'KB-20260620001',
        title: 'Respiratory triage knowledge',
        scenario: 'TRIAGE',
        enabled: true,
        chunkCount: 2,
      }],
    ).then(normalizeList)
  },
  importKnowledge(payload?: { title?: string; scenario?: string; keywords?: string; content?: string }) {
    const sourceKey = `admin-rag-${Date.now()}`
    const title = payload?.title?.trim() || `Admin Knowledge ${sourceKey}`
    const keywords = payload?.keywords?.split(',').map((item) => item.trim()).filter(Boolean)
    return request<Record<string, unknown>>(
      {
        url: '/api/ai/knowledge/documents',
        method: 'post',
        data: {
          title,
          scenario: payload?.scenario || 'TRIAGE',
          sourceType: 'FRONTEND',
          sourceKey,
          versionLabel: 'v1',
          keywords: keywords?.length ? keywords : ['cough', 'admin'],
          content: payload?.content?.trim() || 'cough fever should prefer respiratory medicine and doctor review',
        },
      },
      () => ({ id: adminFallback.knowledgeDocumentId, documentNo: 'KB-20260620001', title, scenario: payload?.scenario || 'TRIAGE', enabled: true, chunkCount: 2 }),
    )
  },
  setKnowledgeEnabled(documentId: string | number, enabled: boolean) {
    return request<Record<string, unknown>>(
      { url: `/api/ai/knowledge/documents/${documentId}/enabled`, method: 'put', params: { enabled } },
      () => ({ id: documentId, enabled }),
    )
  },
  createEmbeddingJob(documentId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/ai/knowledge/documents/${documentId}/embedding-jobs`, method: 'post' },
      () => ({ id: '64011', jobNo: adminFallback.embeddingJobNo, documentId, status: 'CREATED', chunkCount: 2, indexVersion: adminFallback.indexVersion }),
    )
  },
  executeEmbeddingJob(jobNo: string) {
    return request<Record<string, unknown>>(
      { url: `/api/ai/knowledge/embedding-jobs/${jobNo}/execute`, method: 'post' },
      () => ({ jobNo, status: 'SUCCEEDED', chunkCount: 2, indexVersion: adminFallback.indexVersion }),
    )
  },
  vectorIndexes() {
    return request<Record<string, unknown>[]>(
      { url: '/api/ai/knowledge/vector-indexes', method: 'get' },
      () => [{ id: '64101', indexVersion: adminFallback.indexVersion, status: 'READY', chunkCount: 2, active: false, enabled: true }],
    ).then(normalizeList)
  },
  activateVectorIndex(indexVersion: string) {
    return request<Record<string, unknown>>(
      { url: `/api/ai/knowledge/vector-indexes/${indexVersion}/activate`, method: 'post' },
      () => ({ indexVersion, status: 'ACTIVE', chunkCount: 2, active: true, enabled: true }),
    )
  },
  ragQuery() {
    return request<Record<string, unknown>>(
      { url: '/api/ai/knowledge/rag/query', method: 'post', data: { scenario: 'TRIAGE', keyword: 'cough admin', topK: 3 } },
      () => ({ scenario: 'TRIAGE', keyword: 'cough admin', hit: true, hits: [{ chunkId: 'c1', score: 0.91 }] }),
    )
  },
  listPromptTemplates() {
    return request<Record<string, unknown>[]>(
      { url: '/api/ai/prompt-templates', method: 'get' },
      () => [{
        id: adminFallback.promptTemplateId,
        scenario: 'TRIAGE',
        title: 'Triage prompt',
        active: true,
        status: 'PUBLISHED',
        activeVersion: 'v1',
        latestVersion: 'v1',
      }],
    ).then(normalizeList)
  },
  createPromptTemplate(payload: {
    scene: string
    name: string
    variables: string[]
    outputSchema: Record<string, unknown>
    safetyRules: string[]
    content: string
    versionNote?: string
  }) {
    return request<Record<string, unknown>>(
      { url: '/api/ai/prompt-templates', method: 'post', data: payload },
      () => ({
        id: adminFallback.promptTemplateId,
        scenario: payload.scene,
        title: payload.name,
        active: false,
        status: 'DRAFT',
        latestVersion: 'v1',
        versionNote: payload.versionNote,
      }),
    )
  },
  publishPromptTemplate(templateId: string | number, version = 'v1') {
    return request<Record<string, unknown>>(
      {
        url: `/api/ai/prompt-templates/${templateId}/publish`,
        method: 'post',
        data: { version, publishNote: 'frontend admin publish', publishedBy: 'admin' },
      },
      () => ({ id: templateId, active: true, status: 'PUBLISHED', activeVersion: version, latestVersion: version }),
    )
  },
  listPromptTemplateVersions(templateId: string | number) {
    return request<Record<string, unknown>[]>(
      { url: `/api/ai/prompt-templates/${templateId}/versions`, method: 'get' },
      () => [{
        id: `${templateId}-v1`,
        version: 'v1',
        title: 'Triage prompt',
        status: 'PUBLISHED',
        content: '请基于患者主诉、症状和病史给出推荐科室、紧急程度和人工复核提示。',
        versionNote: 'frontend fallback version',
      }],
    ).then(normalizeList)
  },
  patchPromptTemplate(templateId: string | number, payload: Record<string, unknown>) {
    return request<Record<string, unknown>>(
      { url: `/api/ai/prompt-templates/${templateId}`, method: 'patch', data: payload },
      () => ({
        id: templateId,
        title: payload.name,
        status: 'DRAFT',
        latestVersion: `v${Date.now()}`,
        content: payload.content,
        versionNote: payload.editNote,
      }),
    )
  },
  rollbackPromptTemplate(templateId: string | number, targetVersion: string, reason: string) {
    return request<Record<string, unknown>>(
      {
        url: `/api/ai/prompt-templates/${templateId}/rollback`,
        method: 'post',
        data: { targetVersion, reason },
      },
      () => ({
        id: templateId,
        active: true,
        status: 'PUBLISHED',
        activeVersion: targetVersion,
        latestVersion: targetVersion,
        rollbackFrom: targetVersion,
      }),
    )
  },
  disablePromptTemplate(templateId: string | number) {
    return request<Record<string, unknown>>(
      {
        url: `/api/ai/prompt-templates/${templateId}/disable`,
        method: 'post',
        data: { reason: 'frontend admin disable' },
      },
      () => ({ id: templateId, active: false, status: 'DISABLED' }),
    )
  },
  createScheduleSuggestion(departmentId: string | number, doctorProfileId: string | number) {
    const today = new Date()
    today.setUTCDate(today.getUTCDate() + 1)
    const date = today.toISOString().slice(0, 10)
    return request<Record<string, unknown>>(
      {
        url: '/api/catalog/schedule-suggestions',
        method: 'post',
        data: {
          departmentId,
          startDate: date,
          endDate: date,
          doctorProfileIds: [doctorProfileId],
          constraints: { mode: 'frontend-admin' },
          stream: false,
        },
      },
      () => ({
        id: adminFallback.scheduleDraftId,
        draftNo: 'SCH-AI-20260620001',
        departmentId,
        status: 'DRAFT',
        aiRecordId: 'AI-SCH-001',
        items: [{ id: adminFallback.scheduleItemId, doctorProfileId, scheduleDate: date, timeSlot: 'MORNING', itemStatus: 'PENDING' }],
      }),
    )
  },
  checkScheduleConflicts(draftId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/catalog/schedule-suggestions/${draftId}/conflicts/check`, method: 'post' },
      () => ({ draftId, totalItemCount: 1, conflictCount: 0, applicableItemCount: 1, conflicts: [] }),
    )
  },
  updateScheduleSuggestionItem(draftId: string | number, itemId: string | number, payload: {
    doctorProfileId?: string | number
    scheduleDate?: string
    timeSlot?: string
    totalQuota?: number
    registrationFee?: number
    excluded?: boolean
    aiReason?: string
  }) {
    return request<Record<string, unknown>>(
      { url: `/api/catalog/schedule-suggestions/${draftId}/items/${itemId}`, method: 'patch', data: payload },
      () => ({
        id: draftId,
        status: 'DRAFT',
        items: [{ id: itemId, ...payload, itemStatus: payload.excluded ? 'EXCLUDED' : 'PENDING' }],
      }),
    )
  },
  applyScheduleSuggestion(draftId: string | number) {
    return request<Record<string, unknown>>(
      { url: `/api/catalog/schedule-suggestions/${draftId}/apply`, method: 'post', data: { applyReason: 'frontend admin apply', applyAll: true } },
      () => ({ id: draftId, status: 'APPLIED', appliedAt: new Date().toISOString() }),
    )
  },
  opsSummary() {
    return Promise.all([
      request<string[]>({ url: '/api/ops/targets', method: 'get' }, () => ['billing-service', 'ai-service', 'catalog-service']),
      request<Record<string, unknown>>({ url: '/api/ops/events/outbox', method: 'get' }, () => ({ stream: 'OUTBOX', degraded: false, services: [{ serviceName: 'billing-service', status: 'OK' }] })),
      request<Record<string, unknown>>({ url: '/api/ops/events/inbox', method: 'get' }, () => ({ stream: 'INBOX', degraded: false, services: [{ serviceName: 'ai-service', status: 'OK' }] })),
      request<Record<string, unknown>>({ url: '/api/ops/events/dead-letters', method: 'get' }, () => ({ stream: 'DEAD_LETTER', degraded: false, services: [] })),
    ])
  },
}
