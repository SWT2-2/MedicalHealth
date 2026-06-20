import { gatewayUrl, request } from './client'
import { mockLogin, notifications, workItems } from './mock'
import type {
  AuthMeResponse,
  AiStreamSession,
  LoginResponse,
  NotificationItem,
  AiReviewResult,
  AiSuggestionDraft,
  ArchiveResult,
  AiPreliminaryReport,
  FinalResult,
  ImageAiAnalysis,
  MedicalOrder,
  MedicalRecordItem,
  MedicalTechTask,
  DispenseOrder,
  PatientRegisterResponse,
  PermissionResponse,
  PatientLoginResponse,
  PatientInfoResponse,
  PreConsultationSession,
  Prescription,
  PharmacyReturn,
  QueueTicket,
  RegistrationRecord,
  RoleCode,
  ScheduleSnapshot,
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
      TREATMENT: action === 'complete' ? `/api/treatment/tasks/${itemId}/complete` : `/api/treatment/tasks/${itemId}/execution-records`,
      PHARMACY: action === 'return' ? `/api/pharmacy/dispense-orders/${itemId}/returns` : `/api/pharmacy/dispense-orders/${itemId}/dispense`,
      CASHIER: action === 'invoice' ? `/api/billing/charge-bills/${itemId}/invoices` : `/api/billing/charge-bills/${itemId}/pay`,
      ADMIN: action === 'schedule' ? '/api/catalog/schedule-suggestions' : '/api/ai/knowledge/rag/query',
    }
    return request<{ ok: boolean; action: string; itemId: string }>(
      { url: endpoints[role], method: 'post', data: { action, itemId, remark: 'frontend workspace action' } },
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
  createStream(scene: string, prompt: string) {
    return request<AiStreamSession>(
      { url: '/api/ai/stream-sessions', method: 'post', data: { scene, prompt } },
      () => ({
        streamSessionNo: `mock-${Date.now()}`,
        status: 'OPEN',
        sseUrl: gatewayUrl('/api/ai/stream-sessions/mock/events'),
        streamAccessToken: 'mock-stream-token',
      }),
    )
  },
  streamStatus(sessionNo: string) {
    return request<AiStreamSession>({ url: `/api/ai/stream-sessions/${sessionNo}`, method: 'get' })
  },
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
      { url: `/api/outpatient/visit-cases/${visitCaseId}/ai-suggestions`, method: 'post', data: payload },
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
      { url: `/api/outpatient/visit-cases/${visitCaseId}/medical-orders/confirm`, method: 'post', data: payload },
      () => ({
        id: clinicalFallback.medicalOrderId,
        medicalOrderId: clinicalFallback.medicalOrderId,
        visitCaseId,
        orderType: String(payload.orderType ?? 'EXAMINATION'),
        itemName: String(payload.itemName ?? 'Chest CT'),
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
      }),
    )
  },
  generateMedicalRecordDraft(payload: Record<string, unknown>) {
    return request<MedicalRecordItem>(
      { url: '/api/medical-records/drafts/generate', method: 'post', data: payload },
      () => ({
        draftId: clinicalFallback.draftId,
        visitCaseId: payload.visitCaseId as string | number,
        patientId: payload.patientId as string | number,
        status: 'DRAFT_GENERATED',
      }),
    )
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
      () => mockMedicalTechTask(String(taskId) === medicalTechFallback.labTaskId ? 'LAB_TEST' : 'EXAMINATION'),
    )
  },
  collectSample(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/sample-collect`, method: 'post' },
      () => ({ ...mockMedicalTechTask('LAB_TEST'), id: taskId, status: 'SAMPLE_COLLECTED', sampleCollectedAt: new Date().toISOString() }),
    )
  },
  accept(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/accept`, method: 'post' },
      () => ({ ...mockMedicalTechTask('EXAMINATION'), id: taskId, status: 'ACCEPTED', acceptedAt: new Date().toISOString() }),
    )
  },
  start(taskId: string | number) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/start`, method: 'post' },
      () => ({ ...mockMedicalTechTask('EXAMINATION'), id: taskId, status: 'IN_PROGRESS', startedAt: new Date().toISOString() }),
    )
  },
  complete(taskId: string | number, executionSummary: string) {
    return request<MedicalTechTask>(
      { url: `/api/medical-tech/tasks/${taskId}/complete`, method: 'post', data: { executionSummary } },
      () => ({ ...mockMedicalTechTask('EXAMINATION'), id: taskId, status: 'COMPLETED', executionSummary, completedAt: new Date().toISOString() }),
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
  reviewAiReport(reportId: string | number) {
    return request<AiPreliminaryReport>(
      {
        url: `/api/medical-tech/ai-preliminary-reports/${reportId}/review`,
        method: 'post',
        data: { action: 'ADOPT', approved: true, reviewComment: 'AI report adopted after medical tech review' },
      },
      () => ({
        id: reportId,
        taskId: medicalTechFallback.examinationTaskId,
        reportContent: 'AI preliminary report adopted.',
        status: 'ADOPTED',
        aiRecordId: 'AI-MT-REPORT-001',
        reviewComment: 'AI report adopted after medical tech review',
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
  reviewImageAnalysis(analysisId: string | number) {
    return request<ImageAiAnalysis>(
      {
        url: `/api/medical-tech/image-analysis/${analysisId}/review`,
        method: 'post',
        data: {
          action: 'MODIFY',
          modifiedFindingText: 'Medical tech reviewed finding: no obvious acute lesion',
          modifiedOverlayJson: '{"checksum":"frontend-reviewed","boxes":[{"x":120,"y":96,"w":240,"h":180}]}',
          reviewComment: 'Overlay checked and accepted',
          version: 0,
        },
      },
      () => ({
        id: analysisId,
        taskId: medicalTechFallback.examinationTaskId,
        imageId: `img-${medicalTechFallback.examinationTaskId}`,
        findingText: 'Medical tech reviewed finding: no obvious acute lesion',
        riskLevel: 'LOW',
        confidence: '0.92',
        overlayJson: '{"checksum":"frontend-reviewed","boxes":[{"x":120,"y":96,"w":240,"h":180}]}',
        reviewStatus: 'MODIFIED_ADOPTED',
        aiRecordId: 'AI-IMAGE-001',
        reviewComment: 'Overlay checked and accepted',
      }),
    )
  },
  confirmFinalResult(taskId: string | number) {
    return request<FinalResult>(
      {
        url: `/api/medical-tech/tasks/${taskId}/final-result`,
        method: 'post',
        data: {
          resultContent: 'Chest CT: no obvious acute lesion. AI preliminary report and image overlay reviewed.',
          conclusion: 'No obvious acute abnormality',
        },
      },
      () => ({
        id: medicalTechFallback.finalResultId,
        taskId,
        resultContent: 'Chest CT: no obvious acute lesion. AI preliminary report and image overlay reviewed.',
        conclusion: 'No obvious acute abnormality',
        confirmedByStaffId: '301',
        confirmedAt: new Date().toISOString(),
      }),
    )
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
  completeReturn(returnId: string | number) {
    return request<PharmacyReturn>(
      {
        url: `/api/pharmacy/returns/${returnId}/complete`,
        method: 'post',
        data: { refundRecordId: pharmacyFallback.refundRecordId, remarks: 'frontend return completed' },
      },
      () => ({ ...mockPharmacyReturn('RETURNED'), id: returnId }),
    )
  },
}
