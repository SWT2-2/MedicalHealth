import { gatewayUrl, request } from './client';
import type { AuthMeResponse, AiScenario, AiStreamCreatePayload, AiStreamSession, LoginResponse, NotificationItem, AiReviewResult, AiSuggestionDraft, ArchiveResult, AiPreliminaryReport, FinalResult, ImageAiAnalysis, DoctorSummary, MedicalOrder, MedicalRecordItem, MedicalTechTask, DispenseOrder, ChargeBill, InvoiceRecord, PatientRegisterResponse, PaymentRecord, PermissionResponse, PatientLoginResponse, PatientInfoResponse, PreConsultationSession, Prescription, PrescriptionTemplateDetail, PrescriptionTemplateSummary, PharmacyReturn, QualityFeedback, QualityFeedbackCategory, RefundRecord, QueueTicket, RegistrationRecord, RoleCode, ScheduleSnapshot, SettlementRecord, TreatmentExecutionRecord, TreatmentManualReview, TreatmentTask, TriageResult, VisitCase, VisitOverview, WorkItem, } from './types';
interface NotificationResponse {
    notificationId: number | string;
    cursor: number | string;
    title: string;
    content: string;
    status: 'UNREAD' | 'READ' | string;
    primaryTopic?: string;
    topics?: string[];
    readAt?: string | null;
    createdAt: string;
}
interface CursorPullResponse {
    nextCursor?: number | string;
    hasMore: boolean;
    notifications: NotificationResponse[];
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
    };
}
export const authApi = {
    login(payload: {
        username: string;
        password: string;
        loginType?: 'STAFF' | 'PATIENT';
        activeRole?: RoleCode;
    }) {
        return request<LoginResponse>({
            url: '/api/auth/login',
            method: 'post',
            data: payload,
        });
    },
    switchRole(role: RoleCode) {
        return request<LoginResponse>({ url: '/api/auth/switch-role', method: 'post', data: { activeRole: role } });
    },
    me() {
        return request<AuthMeResponse>({ url: '/api/auth/me', method: 'get' });
    },
    permissions() {
        return request<PermissionResponse>({ url: '/api/auth/permissions', method: 'get' });
    },
    logout() {
        return request<void>({ url: '/api/auth/logout', method: 'post' });
    },
};
export const catalogJourneyApi = {
    listMedicines() {
        return request<Record<string, unknown>>({ url: '/api/catalog/medicines', method: 'get' }).then(normalizeList);
    },
    listMedicalItems() {
        return request<Record<string, unknown>>({ url: '/api/catalog/medical-items', method: 'get' }).then(normalizeList);
    },
    listPrescriptionTemplates() {
        return request<PrescriptionTemplateSummary[]>({ url: '/api/catalog/prescription-templates', method: 'get' }).then(normalizeList);
    },
    getPrescriptionTemplate(templateId: string | number) {
        return request<PrescriptionTemplateDetail>({ url: `/api/catalog/prescription-templates/${templateId}`, method: 'get' });
    },
    createPrescriptionTemplate(payload: Record<string, unknown>) {
        return request<PrescriptionTemplateDetail>({ url: '/api/catalog/prescription-templates', method: 'post', data: payload });
    },
    disablePrescriptionTemplate(templateId: string | number) {
        return request<PrescriptionTemplateDetail>({ url: `/api/catalog/prescription-templates/${templateId}/disable`, method: 'post' });
    },
};
export const patientCompatApi = {
    login(username: string, password: string) {
        return request<PatientLoginResponse>({ url: '/api/patient/login', method: 'post', data: { username, password } });
    },
    info() {
        return request<PatientInfoResponse>({ url: '/api/patient/info', method: 'get' });
    },
};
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
        };
        return request<WorkItem[]>({ url: endpoint[role], method: 'get' });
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
        };
        const tomorrow = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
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
                ? { extraInput: { source: 'workspace', taskId: itemId } }
                : {
                    resultContent: '工作台快速录入最终检查/检验结果，已由医技人员确认。',
                    conclusion: '未见明显急性异常',
                },
            EXAM_DOCTOR: action === 'ai'
                ? { extraInput: { source: 'workspace', taskId: itemId, taskType: 'EXAMINATION' } }
                : {
                    resultContent: '检查医生已完成人工复核并录入最终检查结果。',
                    conclusion: '未见明显急性异常',
                },
            LAB_DOCTOR: action === 'ai'
                ? { extraInput: { source: 'workspace', taskId: itemId, taskType: 'LAB_TEST' } }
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
        };
        return request<{
            ok: boolean;
            action: string;
            itemId: string;
        }>({ url: endpoints[role], method: 'post', data: payloadByRole[role] });
    },
};
export const notificationApi = {
    pull(cursor?: string) {
        return request<CursorPullResponse>({ url: '/api/notifications/pull', method: 'get', params: { afterCursor: cursor } })
            .then((response) => ({
            nextCursor: response.nextCursor,
            hasMore: response.hasMore,
            notifications: response.notifications.map(toNotificationItem),
        }));
    },
    markRead(ids: string[]) {
        const notificationIds = ids.map((id) => Number(id));
        return request<NotificationResponse[]>({ url: '/api/notifications/read', method: 'patch', data: { notificationIds } }).then((items) => items.map(toNotificationItem));
    },
};
export const aiApi = {
    createStream(payload: AiStreamCreatePayload) {
        return request<AiStreamSession>({ url: '/api/ai/stream-sessions', method: 'post', data: payload });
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
        };
        return request<AiStreamSession>({ url: endpoints[payload.scenario] ?? '/api/ai/stream-sessions', method: 'post', data: payload });
    },
    streamStatus(sessionNo: string) {
        return request<AiStreamSession>({ url: `/api/ai/stream-sessions/${sessionNo}`, method: 'get' });
    },
};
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
};
function normalizeList<T>(value: T[] | {
    records?: T[];
    content?: T[];
    list?: T[];
}): T[] {
    if (Array.isArray(value))
        return value;
    return value.records ?? value.content ?? value.list ?? [];
}
type QualityFeedbackPayload = Omit<QualityFeedback, 'id' | 'feedbackNo' | 'status' | 'submittedAt' | 'category'> & {
    category?: QualityFeedbackCategory;
};
const qualityFeedbackRecords: QualityFeedback[] = [];
function cloneQualityFeedback(record: QualityFeedback): QualityFeedback {
    return { ...record };
}
export const qualityFeedbackApi = {
    submit(payload: QualityFeedbackPayload) {
        const now = new Date().toISOString();
        const record: QualityFeedback = {
            id: `qf-${Date.now()}`,
            feedbackNo: `QF${Date.now()}`,
            status: 'SUBMITTED',
            submittedAt: now,
            ...payload,
            category: payload.category ?? 'SUGGESTION',
        };
        qualityFeedbackRecords.unshift(record);
        return Promise.resolve(cloneQualityFeedback(record));
    },
    list() {
        return Promise.resolve(qualityFeedbackRecords.map(cloneQualityFeedback));
    },
    handle(feedbackId: string | number, payload: { response: string; handler?: string }) {
        const record = qualityFeedbackRecords.find((item) => String(item.id) === String(feedbackId));
        if (!record)
            return Promise.reject(new Error('missing quality feedback'));
        record.status = 'HANDLED';
        record.response = payload.response;
        record.handler = payload.handler ?? 'quality-admin';
        record.handledAt = new Date().toISOString();
        return Promise.resolve(cloneQualityFeedback(record));
    },
};
type AdminDepartmentPayload = {
    code?: string;
    name?: string;
    departmentType?: string;
    location?: string;
    triageEnabled?: boolean;
    triageKeywords?: string;
    description?: string;
    sortOrder?: number;
    status?: string;
};
type AdminStaffPayload = {
    staffNo?: string;
    name?: string;
    staffRole?: string;
    departmentId?: string | number;
    title?: string;
    phone?: string;
    status?: string;
    tenant?: string;
};
type AdminDoctorPayload = AdminStaffPayload & {
    specialty?: string;
    introduction?: string;
    registrationFee?: number;
    consultationCapacity?: number;
    canRegister?: boolean;
};
function compactPayload<T extends Record<string, unknown>>(payload: T): T {
    return Object.fromEntries(Object.entries(payload).filter(([, value]) => value !== undefined && value !== '')) as T;
}
function adminDepartmentPayload(payload: AdminDepartmentPayload = {}, fallbackId: string | number = Date.now()) {
    const aliases = payload as AdminDepartmentPayload & { departmentName?: string };
    const code = payload.code ?? `ADM${fallbackId}`;
    const name = payload.name?.trim() || aliases.departmentName?.trim() || `Admin Dept ${code}`;
    return compactPayload({
        code,
        name,
        departmentType: payload.departmentType ?? 'CLINICAL',
        location: payload.location ?? 'A1',
        triageEnabled: payload.triageEnabled ?? true,
        triageKeywords: payload.triageKeywords?.trim() || 'cough',
        description: payload.description ?? 'frontend admin',
        sortOrder: payload.sortOrder ?? 9,
        status: payload.status ?? 'ENABLED',
    });
}
function adminStaffPayload(departmentId: string | number, payload: AdminStaffPayload = {}, fallbackId: string | number = Date.now()) {
    const aliases = payload as AdminStaffPayload & { staffName?: string; staffType?: string };
    const staffNo = payload.staffNo ?? `AST${fallbackId}`;
    return compactPayload({
        staffNo,
        name: payload.name?.trim() || aliases.staffName?.trim() || `Admin Staff ${staffNo}`,
        staffRole: payload.staffRole ?? aliases.staffType ?? 'NURSE',
        departmentId: payload.departmentId ?? departmentId,
        title: payload.title ?? 'Nurse',
        phone: payload.phone ?? `139${String(Date.now()).slice(-8)}`,
        status: payload.status ?? 'ACTIVE',
        tenant: payload.tenant ?? 'default',
    });
}
function adminDoctorPayload(departmentId: string | number, payload: AdminDoctorPayload = {}, fallbackId: string | number = Date.now()) {
    const aliases = payload as AdminDoctorPayload & { doctorName?: string; staffName?: string };
    const staffNo = payload.staffNo ?? `ADOC${fallbackId}`;
    return compactPayload({
        staffNo,
        name: payload.name?.trim() || aliases.doctorName?.trim() || aliases.staffName?.trim() || `Admin Doctor ${staffNo}`,
        staffRole: 'DOCTOR',
        departmentId: payload.departmentId ?? departmentId,
        title: payload.title ?? 'Attending',
        phone: payload.phone ?? `137${String(Date.now()).slice(-8)}`,
        status: payload.status ?? 'ACTIVE',
        tenant: payload.tenant ?? 'default',
        specialty: payload.specialty?.trim() || 'general',
        introduction: payload.introduction ?? 'frontend admin',
        registrationFee: payload.registrationFee ?? 18,
        consultationCapacity: payload.consultationCapacity ?? 8,
        canRegister: payload.canRegister ?? true,
    });
}
export const patientJourneyApi = {
    register(payload: Record<string, unknown>) {
        return request<PatientRegisterResponse>({ url: '/api/patient/register', method: 'post', data: payload });
    },
    info() {
        return request<PatientInfoResponse>({ url: '/api/patient/info', method: 'get' });
    },
    createPreConsultation(payload: Record<string, unknown>) {
        return request<PreConsultationSession>({ url: '/api/patient/pre-consultations', method: 'post', data: payload });
    },
    appendPreConsultationMessage(sessionId: string | number, content: string) {
        return request<PreConsultationSession>({ url: `/api/patient/pre-consultations/${sessionId}/messages`, method: 'post', data: { content } });
    },
    triage(sessionId: string | number) {
        return request<TriageResult>({ url: `/api/patient/pre-consultations/${sessionId}/triage`, method: 'post', data: {} });
    },
    listDoctors(departmentId?: string | number) {
        return request<DoctorSummary[]>({ url: '/api/doctor/list', method: 'get', params: { departmentId } }).then((items) => normalizeList(items).map((item) => ({
            ...item,
            doctorProfileId: item.doctorProfileId ?? item.doctorId,
            doctorName: item.doctorName ?? (item as DoctorSummary & { name?: string }).name ?? '',
        })));
    },
    getDoctor(doctorProfileId: string | number) {
        return request<DoctorSummary>({ url: '/api/doctor/detail', method: 'get', params: { doctorProfileId } }).then((item) => ({
            ...item,
            doctorProfileId: item.doctorProfileId ?? item.doctorId ?? doctorProfileId,
            doctorName: item.doctorName ?? (item as DoctorSummary & { name?: string }).name ?? '',
        }));
    },
    listSchedules(doctorProfileId?: string | number) {
        return request<ScheduleSnapshot[]>({ url: '/api/catalog/schedules/available', method: 'get', params: { doctorProfileId } }).then(normalizeList);
    },
    createRegistration(payload: Record<string, unknown>) {
        return request<RegistrationRecord>({ url: '/api/registration/create', method: 'post', data: payload });
    },
    payChargeBill(chargeBillId: string | number) {
        return request<Record<string, unknown>>({
            url: `/api/billing/charge-bills/${chargeBillId}/pay`,
            method: 'post',
            data: { paymentMethod: 'ONLINE', operatorSource: 'frontend', traceId: `frontend-${Date.now()}` },
        });
    },
    listChargeBills() {
        return request<ChargeBill[]>({ url: '/api/billing/charge-bills', method: 'get' }).then(normalizeList);
    },
    listRegistrations() {
        return request<RegistrationRecord[]>({ url: '/api/registration/list', method: 'get' }).then(normalizeList);
    },
    cancelRegistration(registrationId: string | number, reason = 'patient cancelled from portal') {
        return request<RegistrationRecord>({
            url: '/api/registration/cancel',
            method: 'post',
            params: { registrationId },
            data: { reason },
            headers: { 'Idempotency-Key': `frontend-registration-cancel-${registrationId}-${Date.now()}` },
        });
    },
    listPrescriptions() {
        return request<Prescription[]>({ url: '/api/prescription/list', method: 'get' }).then(normalizeList);
    },
    listMedicalRecords() {
        return request<MedicalRecordItem[]>({ url: '/api/medical-record/list', method: 'get' }).then(normalizeList);
    },
    getMedicalRecord(recordId: string | number) {
        return request<MedicalRecordItem>({ url: '/api/medical-record/detail', method: 'get', params: { recordId } });
    },
    listTreatmentRecords() {
        return request<Record<string, unknown>[]>({ url: '/api/treatment/tasks/mine', method: 'get' }).then(normalizeList);
    },
    listDispenseOrders() {
        return request<Record<string, unknown>[]>({ url: '/api/pharmacy/dispense-orders/mine', method: 'get' }).then(normalizeList);
    },
};
export const doctorJourneyApi = {
    listQueue(doctorProfileId: string | number, appointmentDate?: string) {
        return request<QueueTicket[]>({ url: '/api/registrations/queue', method: 'get', params: { doctorProfileId, appointmentDate } }).then(normalizeList);
    },
    callNext(doctorProfileId: string | number, appointmentDate?: string) {
        return request<QueueTicket>({ url: '/api/registrations/queue/call-next', method: 'post', params: { doctorProfileId, appointmentDate } });
    },
    acceptQueue(ticketId: string | number) {
        return request<QueueTicket>({ url: `/api/registrations/queue/${ticketId}/accept`, method: 'post' });
    },
    listVisitOverviews() {
        return request<VisitOverview[]>({ url: '/api/outpatient/doctor/visit-overviews', method: 'get' }).then(normalizeList);
    },
    getVisitByRegistration(registrationId: string | number) {
        return request<VisitCase>({ url: '/api/outpatient/visit-cases/by-registration', method: 'get', params: { registrationId } });
    },
    saveInitial(visitCaseId: string | number, payload: Record<string, unknown>) {
        return request<Record<string, unknown>>({ url: `/api/outpatient/visit-cases/${visitCaseId}/initial-consultation`, method: 'put', data: payload });
    },
    saveDiagnosis(visitCaseId: string | number, payload: Record<string, unknown>) {
        return request<Record<string, unknown>>({ url: `/api/outpatient/visit-cases/${visitCaseId}/diagnoses`, method: 'post', data: payload });
    },
    createAiSuggestion(visitCaseId: string | number, payload: Record<string, unknown>) {
        return request<AiSuggestionDraft>({
            url: `/api/outpatient/visit-cases/${visitCaseId}/ai-suggestions`,
            method: 'post',
            data: {
                suggestionType: payload.suggestionType ?? 'MEDICAL_ORDER',
                contentJson: JSON.stringify(payload),
            },
        });
    },
    confirmMedicalOrder(visitCaseId: string | number, payload: Record<string, unknown>) {
        return request<MedicalOrder>({
            url: `/api/outpatient/visit-cases/${visitCaseId}/medical-orders/confirm`,
            method: 'post',
            data: payload,
            headers: { 'Idempotency-Key': `frontend-order-${visitCaseId}-${Date.now()}` },
        });
    },
    createPrescription(payload: Record<string, unknown>) {
        return request<Prescription>({ url: '/api/prescriptions', method: 'post', data: payload });
    },
    aiReviewPrescription(prescriptionId: string | number, payload: Record<string, unknown>) {
        return request<AiReviewResult>({ url: `/api/prescriptions/${prescriptionId}/ai-review`, method: 'post', data: payload });
    },
    confirmPrescription(prescriptionId: string | number, aiReviewRecordId?: string | number) {
        return request<Prescription>({ url: `/api/prescriptions/${prescriptionId}/confirm`, method: 'post', data: { aiReviewRecordId } });
    },
    listPrescriptions(params?: Record<string, unknown>) {
        return request<Prescription[]>({ url: '/api/prescriptions/doctor/history', method: 'get', params }).then(normalizeList);
    },
    listMedicalTechResults(visitCaseId: string | number) {
        return request<MedicalTechTask[]>({ url: '/api/medical-tech/visit-results', method: 'get', params: { visitCaseId } }).then(normalizeList);
    },
    generateMedicalRecordDraft(payload: Record<string, unknown>) {
        return request<MedicalRecordItem>({ url: '/api/medical-records/drafts/generate', method: 'post', data: payload }).then((record) => ({ ...record, draftId: record.draftId ?? record.id }));
    },
    saveMedicalRecord(payload: Record<string, unknown>) {
        return request<MedicalRecordItem>({ url: '/api/medical-records', method: 'post', data: payload });
    },
    listMedicalRecords(params?: Record<string, unknown>) {
        return request<MedicalRecordItem[]>({ url: '/api/medical-records', method: 'get', params }).then(normalizeList);
    },
    getMedicalRecord(recordId: string | number) {
        return request<MedicalRecordItem>({ url: `/api/medical-records/${recordId}`, method: 'get' });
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
        };
        return request<ArchiveResult>({ url: '/api/case-archives/archive', method: 'post', data: { visitCaseId, checklist } });
    },
};
export const medicalTechJourneyApi = {
    listByType(taskType: 'EXAMINATION' | 'LAB_TEST') {
        return request<MedicalTechTask[]>({ url: '/api/medical-tech/tasks', method: 'get', params: { taskType } }).then(normalizeList);
    },
    listMine() {
        return request<MedicalTechTask[]>({ url: '/api/medical-tech/tasks/mine', method: 'get' }).then(normalizeList);
    },
    getTask(taskId: string | number) {
        return request<MedicalTechTask>({ url: `/api/medical-tech/tasks/${taskId}`, method: 'get' });
    },
    collectSample(taskId: string | number) {
        return request<MedicalTechTask>({ url: `/api/medical-tech/tasks/${taskId}/sample-collect`, method: 'post' });
    },
    accept(taskId: string | number) {
        return request<MedicalTechTask>({ url: `/api/medical-tech/tasks/${taskId}/accept`, method: 'post' });
    },
    start(taskId: string | number) {
        return request<MedicalTechTask>({ url: `/api/medical-tech/tasks/${taskId}/start`, method: 'post' });
    },
    complete(taskId: string | number, executionSummary: string) {
        return request<MedicalTechTask>({ url: `/api/medical-tech/tasks/${taskId}/complete`, method: 'post', data: { executionSummary } });
    },
    createAiReport(taskId: string | number, reportContent: string) {
        return request<AiPreliminaryReport>({ url: `/api/medical-tech/tasks/${taskId}/ai-preliminary-reports`, method: 'post', data: { reportContent, source: 'frontend' } });
    },
    generateAiReport(taskId: string | number) {
        return request<AiPreliminaryReport>({
            url: `/api/medical-tech/tasks/${taskId}/ai-preliminary-reports/generate`,
            method: 'post',
            data: { extraInput: { imageId: `img-${taskId}`, source: 'frontend' } },
        });
    },
    reviewAiReport(reportId: string | number, payload: {
        action?: 'ADOPT' | 'MODIFY' | 'REJECT';
        approved?: boolean;
        modifiedReportContent?: string;
        reviewComment: string;
        version?: number;
    }) {
        return request<AiPreliminaryReport>({
            url: `/api/medical-tech/ai-preliminary-reports/${reportId}/review`,
            method: 'post',
            data: payload,
        });
    },
    requestImageAnalysis(taskId: string | number) {
        return request<ImageAiAnalysis>({
            url: `/api/medical-tech/tasks/${taskId}/image-analysis`,
            method: 'post',
            data: { extraInput: { imageId: `img-${taskId}`, imageWidth: 1024, imageHeight: 768 } },
        });
    },
    reviewImageAnalysis(analysisId: string | number, payload: {
        action: 'ADOPT' | 'MODIFY' | 'REJECT';
        modifiedFindingText?: string;
        modifiedOverlayJson?: string;
        reviewComment: string;
        version?: number;
    }) {
        return request<ImageAiAnalysis>({
            url: `/api/medical-tech/image-analysis/${analysisId}/review`,
            method: 'post',
            data: payload,
        });
    },
    confirmFinalResult(taskId: string | number, payload: {
        resultContent: string;
        conclusion?: string;
    }) {
        return request<FinalResult>({
            url: `/api/medical-tech/tasks/${taskId}/final-result`,
            method: 'post',
            data: payload,
        });
    },
};
export const treatmentJourneyApi = {
    listByType(taskType: 'TREATMENT' = 'TREATMENT') {
        return request<TreatmentTask[]>({ url: '/api/treatment/tasks', method: 'get', params: { taskType } }).then(normalizeList);
    },
    listMine() {
        return request<TreatmentTask[]>({ url: '/api/treatment/tasks/mine', method: 'get' }).then(normalizeList);
    },
    getTask(taskId: string | number) {
        return request<TreatmentTask>({ url: `/api/treatment/tasks/${taskId}`, method: 'get' });
    },
    accept(taskId: string | number) {
        return request<TreatmentTask>({ url: `/api/treatment/tasks/${taskId}/accept`, method: 'post' });
    },
    start(taskId: string | number) {
        return request<TreatmentTask>({ url: `/api/treatment/tasks/${taskId}/start`, method: 'post' });
    },
    createExecutionRecord(taskId: string | number, payload: {
        executionContent: string;
        materialsUsed?: string;
    }) {
        return request<TreatmentExecutionRecord>({ url: `/api/treatment/tasks/${taskId}/execution-records`, method: 'post', data: payload });
    },
    listExecutionRecords(taskId: string | number) {
        return request<TreatmentExecutionRecord[]>({ url: `/api/treatment/tasks/${taskId}/execution-records`, method: 'get' }).then(normalizeList);
    },
    complete(taskId: string | number, payload: {
        executionSummary: string;
        materialsUsed?: string;
    }) {
        return request<TreatmentTask>({ url: `/api/treatment/tasks/${taskId}/complete`, method: 'post', data: payload });
    },
    correctExecutionRecord(recordId: string | number, payload: {
        executionContent: string;
        materialsUsed?: string;
        reason: string;
    }) {
        return request<TreatmentExecutionRecord>({ url: `/api/treatment/execution-records/${recordId}/correct`, method: 'post', data: payload });
    },
    resolveManualReview(taskId: string | number, payload: {
        resolution: string;
        reason: string;
        financialReference?: string;
        allowArchive: boolean;
    }) {
        return request<TreatmentManualReview>({ url: `/api/treatment/tasks/${taskId}/manual-reviews/resolve`, method: 'post', data: payload });
    },
    listManualReviews(taskId: string | number) {
        return request<TreatmentManualReview[]>({ url: `/api/treatment/tasks/${taskId}/manual-reviews`, method: 'get' }).then(normalizeList);
    },
};
export const pharmacyJourneyApi = {
    inventory(status = 'ACTIVE') {
        return request<Record<string, unknown>[]>({ url: '/api/pharmacy/inventory', method: 'get', params: { status } }).then(normalizeList);
    },
    createInventory(payload: Record<string, unknown>) {
        return request<Record<string, unknown>>({ url: '/api/pharmacy/inventory', method: 'post', data: payload });
    },
    updateInventory(inventoryId: string | number, payload: Record<string, unknown>) {
        return request<Record<string, unknown>>({ url: `/api/pharmacy/inventory/${inventoryId}`, method: 'put', data: payload });
    },
    disableInventory(inventoryId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/pharmacy/inventory/${inventoryId}/disable`, method: 'post' });
    },
    queue(status?: string) {
        return request<DispenseOrder[]>({ url: '/api/pharmacy/dispense-orders', method: 'get', params: { status } }).then(normalizeList);
    },
    queueAlias() {
        return request<DispenseOrder[]>({ url: '/api/pharmacy/queue', method: 'get' }).then(normalizeList);
    },
    getOrder(orderId: string | number) {
        return request<DispenseOrder>({ url: `/api/pharmacy/dispense-orders/${orderId}`, method: 'get' });
    },
    listMine() {
        return request<DispenseOrder[]>({ url: '/api/pharmacy/dispense-orders/mine', method: 'get' }).then(normalizeList);
    },
    prepare(orderId: string | number) {
        return request<DispenseOrder>({ url: `/api/pharmacy/dispense-orders/${orderId}/prepare`, method: 'post', data: { remarks: 'frontend prepared' } });
    },
    dispense(orderId: string | number) {
        return request<DispenseOrder>({ url: `/api/pharmacy/dispense-orders/${orderId}/dispense`, method: 'post', data: { remarks: 'frontend dispensed' } });
    },
    requestReturn(orderId: string | number) {
        return request<PharmacyReturn>({
            url: `/api/pharmacy/dispense-orders/${orderId}/returns`,
            method: 'post',
            data: { reason: 'frontend return request' },
        });
    },
    listReturns(orderId: string | number) {
        return request<PharmacyReturn[]>({ url: `/api/pharmacy/dispense-orders/${orderId}/returns`, method: 'get' }).then(normalizeList);
    },
};
export const billingJourneyApi = {
    listBills() {
        return request<ChargeBill[]>({ url: '/api/billing/charge-bills', method: 'get' }).then(normalizeList);
    },
    listAvailableSchedules(doctorProfileId?: string | number) {
        return patientJourneyApi.listSchedules(doctorProfileId);
    },
    createOfflineRegistration(payload: Record<string, unknown>) {
        return patientJourneyApi.createRegistration(payload);
    },
    cancelOfflineRegistration(registrationId: string | number, reason = 'cashier offline cancel') {
        return patientJourneyApi.cancelRegistration(registrationId, reason);
    },
    getBill(chargeBillId: string | number) {
        return request<ChargeBill>({ url: `/api/billing/charge-bills/${chargeBillId}`, method: 'get' });
    },
    pay(chargeBillId: string | number) {
        return request<PaymentRecord>({
            url: `/api/billing/charge-bills/${chargeBillId}/pay`,
            method: 'post',
            data: { paymentMethod: 'ONLINE', operatorSource: 'cashier-frontend', traceId: `cashier-${Date.now()}` },
        });
    },
    applyRefund(chargeBillId: string | number, amount = 12) {
        return request<RefundRecord>({
            url: `/api/billing/charge-bills/${chargeBillId}/refunds`,
            method: 'post',
            data: { amount, reason: 'frontend refund', operatorId: 'cashier', businessType: 'PRESCRIPTION', businessId: chargeBillId },
        });
    },
    listRefunds(chargeBillId: string | number) {
        return request<RefundRecord[]>({ url: `/api/billing/charge-bills/${chargeBillId}/refunds`, method: 'get' }).then(normalizeList);
    },
    approveRefund(refundId: string | number, simulateFailure = false) {
        return request<RefundRecord>({ url: `/api/billing/refunds/${refundId}/approve`, method: 'post', data: { operatorId: 'cashier', note: 'frontend approve', simulateFailure } });
    },
    rejectRefund(refundId: string | number) {
        return request<RefundRecord>({ url: `/api/billing/refunds/${refundId}/reject`, method: 'post', data: { rejectReason: 'frontend rejection', operatorId: 'cashier' } });
    },
    manualCloseRefund(refundId: string | number) {
        return request<RefundRecord>({ url: `/api/billing/refunds/${refundId}/manual-close`, method: 'post', data: { reason: 'frontend manual close', operatorId: 'cashier', allowArchive: true } });
    },
    issueInvoice(chargeBillId: string | number) {
        return request<InvoiceRecord>({ url: `/api/billing/charge-bills/${chargeBillId}/invoices`, method: 'post', data: { operatorId: 'cashier' } });
    },
    listInvoices(chargeBillId: string | number) {
        return request<InvoiceRecord[]>({ url: `/api/billing/charge-bills/${chargeBillId}/invoices`, method: 'get' }).then(normalizeList);
    },
    reprintInvoice(invoiceId: string | number) {
        return request<InvoiceRecord>({ url: `/api/billing/invoices/${invoiceId}/reprint`, method: 'post' });
    },
    createSettlement(settlementDate: string) {
        return request<SettlementRecord>({ url: '/api/billing/settlements', method: 'post', data: { settlementDate } });
    },
    getSettlement(settlementId: string | number) {
        return request<SettlementRecord>({ url: `/api/billing/settlements/${settlementId}`, method: 'get' });
    },
    listSettlements(params: {
        dateFrom?: string;
        dateTo?: string;
        status?: string;
    } = {}) {
        return request<SettlementRecord[]>({ url: '/api/billing/settlements', method: 'get', params }).then(normalizeList);
    },
    confirmSettlementAdjustment(settlementId: string | number) {
        return request<SettlementRecord>({
            url: `/api/billing/settlements/${settlementId}/adjustments/confirm`,
            method: 'post',
            data: { adjustmentAmount: 0, reason: 'frontend adjustment balanced', operatorId: 'cashier' },
        });
    },
    confirmSettlement(settlementId: string | number) {
        return request<SettlementRecord>({ url: `/api/billing/settlements/${settlementId}/confirm`, method: 'post', data: { operatorId: 'cashier' } });
    },
    exportSettlement(settlementId: string | number) {
        return request<SettlementRecord>({ url: `/api/billing/settlements/${settlementId}/export`, method: 'post', data: { exportFormat: 'CSV', operatorId: 'cashier' } });
    },
};
export const adminJourneyApi = {
    permissions() {
        return authApi.permissions();
    },
    listRoleDefinitions() {
        return request<Record<string, unknown>[]>({ url: '/api/auth/admin/roles', method: 'get' }).then(normalizeList);
    },
    listPermissionDefinitions() {
        return request<Record<string, unknown>[]>({ url: '/api/auth/admin/permissions', method: 'get' }).then(normalizeList);
    },
    bindAccountRoles(accountId: string | number, payload: Record<string, unknown>) {
        return request<Record<string, unknown>>({ url: `/api/auth/admin/accounts/${accountId}/roles`, method: 'put', data: payload });
    },
    replaceRolePermissions(roleCode: string, permissionCodes: string[], reason: string) {
        return request<Record<string, unknown>>({
            url: `/api/auth/admin/roles/${roleCode}/permissions`,
            method: 'put',
            data: { permissionCodes, reason },
        });
    },
    listDepartments() {
        return request<Record<string, unknown>[]>({ url: '/api/catalog/departments', method: 'get' }).then(normalizeList);
    },
    createDepartment(payload?: AdminDepartmentPayload) {
        return request<Record<string, unknown>>({
            url: '/api/catalog/departments',
            method: 'post',
            data: adminDepartmentPayload(payload),
        });
    },
    updateDepartment(departmentId: string | number, payload?: AdminDepartmentPayload) {
        return request<Record<string, unknown>>({
            url: `/api/catalog/departments/${departmentId}`,
            method: 'put',
            data: adminDepartmentPayload(payload, departmentId),
        });
    },
    disableDepartment(departmentId: string | number, current?: Record<string, unknown>) {
        return this.updateDepartment(departmentId, {
            ...(current as AdminDepartmentPayload | undefined),
            status: 'DISABLED',
        });
    },
    listStaff() {
        return request<Record<string, unknown>>({ url: '/api/catalog/staff', method: 'get' }).then(normalizeList);
    },
    createStaff(departmentId: string | number, payload?: AdminStaffPayload) {
        return request<Record<string, unknown>>({
            url: '/api/catalog/staff',
            method: 'post',
            data: adminStaffPayload(departmentId, payload),
        });
    },
    updateStaff(staffId: string | number, departmentId: string | number, payload?: AdminStaffPayload) {
        return request<Record<string, unknown>>({
            url: `/api/catalog/staff/${staffId}`,
            method: 'put',
            data: adminStaffPayload(departmentId, payload, staffId),
        });
    },
    disableStaff(staffId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/catalog/staff/${staffId}/disable`, method: 'post', data: { reason: 'frontend admin disable' } });
    },
    listDoctors(departmentId?: string | number) {
        return request<Record<string, unknown>>({ url: '/api/catalog/doctors', method: 'get', params: { departmentId } }).then(normalizeList);
    },
    getDoctor(doctorProfileId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/catalog/doctors/${doctorProfileId}`, method: 'get' });
    },
    createDoctor(departmentId: string | number, payload?: AdminDoctorPayload) {
        return request<Record<string, unknown>>({
            url: '/api/catalog/staff/doctors',
            method: 'post',
            data: adminDoctorPayload(departmentId, payload),
        });
    },
    updateDoctor(doctorProfileId: string | number, departmentId: string | number, payload?: AdminDoctorPayload) {
        return request<Record<string, unknown>>({
            url: `/api/catalog/staff/doctors/${doctorProfileId}`,
            method: 'put',
            data: adminDoctorPayload(departmentId, payload, doctorProfileId),
        });
    },
    disableDoctor(doctorProfileId: string | number, current?: Record<string, unknown>) {
        const departmentId = current?.departmentId as string | number | undefined;
        return this.updateDoctor(doctorProfileId, departmentId ?? 1, {
            ...(current as AdminDoctorPayload | undefined),
            status: 'DISABLED',
            canRegister: false,
        });
    },
    toggleDoctorRegisterable(doctorProfileId: string | number, canRegister: boolean, current?: Record<string, unknown>) {
        const departmentId = current?.departmentId as string | number | undefined;
        return this.updateDoctor(doctorProfileId, departmentId ?? 1, {
            ...(current as AdminDoctorPayload | undefined),
            canRegister,
        });
    },
    listCatalogItems() {
        return Promise.all([
            request<Record<string, unknown>>({ url: '/api/catalog/medicines', method: 'get' }),
            request<Record<string, unknown>>({ url: '/api/catalog/medical-items', method: 'get' }),
            request<Record<string, unknown>>({ url: '/api/catalog/prescription-templates', method: 'get' }),
        ]);
    },
    createMedicine(payload?: {
        genericName?: string;
        tradeName?: string;
        specification?: string;
        price?: number;
    }) {
        const medicineCode = `AMED${Date.now()}`;
        const genericName = payload?.genericName?.trim() || `Admin Medicine ${medicineCode}`;
        return request<Record<string, unknown>>({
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
        });
    },
    updateMedicine(medicineId: string | number, payload?: {
        genericName?: string;
        tradeName?: string;
        specification?: string;
        price?: number;
    }) {
        const medicineCode = `AMED${medicineId}`;
        const genericName = payload?.genericName?.trim() || `Admin Medicine Updated ${medicineId}`;
        return request<Record<string, unknown>>({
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
        });
    },
    disableMedicine(medicineId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/catalog/medicines/${medicineId}/disable`, method: 'post' });
    },
    createMedicalItem(payload?: {
        name?: string;
        itemType?: string;
        price?: number;
        departmentId?: string | number;
        departmentName?: string;
    }) {
        const itemCode = `AITM${Date.now()}`;
        const name = payload?.name?.trim() || `Admin Medical Item ${itemCode}`;
        return request<Record<string, unknown>>({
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
        });
    },
    updateMedicalItem(itemId: string | number, payload?: {
        name?: string;
        itemType?: string;
        price?: number;
        departmentId?: string | number;
        departmentName?: string;
    }) {
        const itemCode = `AITM${itemId}`;
        const name = payload?.name?.trim() || `Admin Medical Item Updated ${itemId}`;
        return request<Record<string, unknown>>({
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
        });
    },
    disableMedicalItem(itemId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/catalog/medical-items/${itemId}/disable`, method: 'post' });
    },
    createPrescriptionTemplate(payload?: {
        scope?: string;
        doctorProfileId?: string | number;
        departmentId?: string | number;
        name?: string;
    }) {
        const code = `ATPL${Date.now()}`;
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
        });
    },
    disablePrescriptionTemplate(templateId: string | number) {
        return catalogJourneyApi.disablePrescriptionTemplate(templateId);
    },
    listKnowledgeDocuments() {
        return request<Record<string, unknown>[]>({ url: '/api/ai/knowledge/documents', method: 'get' }).then(normalizeList);
    },
    importKnowledge(payload?: {
        title?: string;
        scenario?: string;
        keywords?: string;
        content?: string;
    }) {
        const sourceKey = `admin-rag-${Date.now()}`;
        const title = payload?.title?.trim() || `Admin Knowledge ${sourceKey}`;
        const keywords = payload?.keywords?.split(',').map((item) => item.trim()).filter(Boolean);
        return request<Record<string, unknown>>({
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
        });
    },
    setKnowledgeEnabled(documentId: string | number, enabled: boolean) {
        return request<Record<string, unknown>>({ url: `/api/ai/knowledge/documents/${documentId}/enabled`, method: 'put', params: { enabled } });
    },
    createEmbeddingJob(documentId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/ai/knowledge/documents/${documentId}/embedding-jobs`, method: 'post' });
    },
    executeEmbeddingJob(jobNo: string) {
        return request<Record<string, unknown>>({ url: `/api/ai/knowledge/embedding-jobs/${jobNo}/execute`, method: 'post' });
    },
    vectorIndexes() {
        return request<Record<string, unknown>[]>({ url: '/api/ai/knowledge/vector-indexes', method: 'get' }).then(normalizeList);
    },
    activateVectorIndex(indexVersion: string) {
        return request<Record<string, unknown>>({ url: `/api/ai/knowledge/vector-indexes/${indexVersion}/activate`, method: 'post' });
    },
    ragQuery() {
        return request<Record<string, unknown>>({ url: '/api/ai/knowledge/rag/query', method: 'post', data: { scenario: 'TRIAGE', keyword: 'cough admin', topK: 3 } });
    },
    listPromptTemplates() {
        return request<Record<string, unknown>[]>({ url: '/api/ai/prompt-templates', method: 'get' }).then(normalizeList);
    },
    createPromptTemplate(payload: {
        scene: string;
        name: string;
        variables: string[];
        outputSchema: Record<string, unknown>;
        safetyRules: string[];
        content: string;
        versionNote?: string;
    }) {
        return request<Record<string, unknown>>({ url: '/api/ai/prompt-templates', method: 'post', data: payload });
    },
    publishPromptTemplate(templateId: string | number, version = 'v1') {
        return request<Record<string, unknown>>({
            url: `/api/ai/prompt-templates/${templateId}/publish`,
            method: 'post',
            data: { version, publishNote: 'frontend admin publish', publishedBy: 'admin' },
        });
    },
    listPromptTemplateVersions(templateId: string | number) {
        return request<Record<string, unknown>[]>({ url: `/api/ai/prompt-templates/${templateId}/versions`, method: 'get' }).then(normalizeList);
    },
    patchPromptTemplate(templateId: string | number, payload: Record<string, unknown>) {
        return request<Record<string, unknown>>({ url: `/api/ai/prompt-templates/${templateId}`, method: 'patch', data: payload });
    },
    rollbackPromptTemplate(templateId: string | number, targetVersion: string, reason: string) {
        return request<Record<string, unknown>>({
            url: `/api/ai/prompt-templates/${templateId}/rollback`,
            method: 'post',
            data: { targetVersion, reason },
        });
    },
    disablePromptTemplate(templateId: string | number) {
        return request<Record<string, unknown>>({
            url: `/api/ai/prompt-templates/${templateId}/disable`,
            method: 'post',
            data: { reason: 'frontend admin disable' },
        });
    },
    createScheduleSuggestion(departmentId: string | number, doctorProfileId: string | number) {
        const today = new Date();
        today.setUTCDate(today.getUTCDate() + 1);
        const date = today.toISOString().slice(0, 10);
        return request<Record<string, unknown>>({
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
        });
    },
    checkScheduleConflicts(draftId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/catalog/schedule-suggestions/${draftId}/conflicts/check`, method: 'post' });
    },
    updateScheduleSuggestionItem(draftId: string | number, itemId: string | number, payload: {
        doctorProfileId?: string | number;
        scheduleDate?: string;
        timeSlot?: string;
        totalQuota?: number;
        registrationFee?: number;
        excluded?: boolean;
        aiReason?: string;
    }) {
        return request<Record<string, unknown>>({ url: `/api/catalog/schedule-suggestions/${draftId}/items/${itemId}`, method: 'patch', data: payload });
    },
    applyScheduleSuggestion(draftId: string | number) {
        return request<Record<string, unknown>>({ url: `/api/catalog/schedule-suggestions/${draftId}/apply`, method: 'post', data: { applyReason: 'frontend admin apply', applyAll: true } });
    },
    opsSummary() {
        return Promise.all([
            request<string[]>({ url: '/api/ops/targets', method: 'get' }),
            request<Record<string, unknown>>({ url: '/api/ops/events/outbox', method: 'get' }),
            request<Record<string, unknown>>({ url: '/api/ops/events/inbox', method: 'get' }),
            request<Record<string, unknown>>({ url: '/api/ops/events/dead-letters', method: 'get' }),
        ]);
    },
};
