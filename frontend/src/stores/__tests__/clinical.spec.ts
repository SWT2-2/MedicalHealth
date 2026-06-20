import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useClinicalStore } from '../clinical'
import { aiApi, authApi, doctorJourneyApi, patientJourneyApi } from '@/api/modules'

vi.mock('@/api/modules', () => ({
  aiApi: {
    createStream: vi.fn(async (payload) => ({
      aiRecordId: `${payload.scenario}-record`,
      streamSessionNo: `${payload.scenario}-session`,
      status: 'OPEN',
      sseUrl: `/api/ai/stream-sessions/${payload.scenario}-session/events`,
      streamAccessToken: 'token',
      chunks: [{ sequenceNo: 1, content: `${payload.scenario} chunk`, finalChunk: false }],
    })),
    streamStatus: vi.fn(async (sessionNo) => ({
      aiRecordId: `${sessionNo}-record`,
      streamSessionNo: sessionNo,
      status: 'COMPLETED',
      sseUrl: `/api/ai/stream-sessions/${sessionNo}/events`,
      streamAccessToken: 'token',
      finalResult: `${sessionNo} final`,
      chunks: [{ sequenceNo: 1, content: `${sessionNo} final`, finalChunk: true }],
    })),
  },
  authApi: {
    login: vi.fn(async () => ({ accessToken: 'token', activeRole: 'PATIENT', roles: ['PATIENT'] })),
  },
  catalogJourneyApi: {
    listPrescriptionTemplates: vi.fn(async () => []),
    getPrescriptionTemplate: vi.fn(),
    createPrescriptionTemplate: vi.fn(),
  },
  patientJourneyApi: {
    register: vi.fn(async () => ({ patientId: 'p1' })),
    info: vi.fn(async () => ({ patientId: 'p1', realName: '陈晓' })),
    createPreConsultation: vi.fn(async () => ({ sessionId: 'pcs1' })),
    appendPreConsultationMessage: vi.fn(async () => ({})),
    triage: vi.fn(async () => ({ sessionId: 'pcs1', summary: 'triage', departmentId: 'd1' })),
    payChargeBill: vi.fn(async () => ({})),
    listPrescriptions: vi.fn(async () => []),
    listMedicalRecords: vi.fn(async () => []),
    listTreatmentRecords: vi.fn(async () => []),
    listDispenseOrders: vi.fn(async () => []),
  },
  doctorJourneyApi: {
    saveInitial: vi.fn(async () => ({})),
    saveDiagnosis: vi.fn(async () => ({})),
    createAiSuggestion: vi.fn(async () => ({
      id: 'ais1',
      contentJson: JSON.stringify({ result: { labSuggestions: ['血常规'] } }),
    })),
    confirmMedicalOrder: vi.fn(async () => ({ id: 'mo1', chargeBillId: 'cb1' })),
    createPrescription: vi.fn(async () => ({ id: 'rx1', patientId: 'p1', items: [] })),
    aiReviewPrescription: vi.fn(async () => ({ aiReviewId: 'ar1', riskLevel: 'LOW' })),
    confirmPrescription: vi.fn(async () => ({ id: 'rx1', chargeBillId: 'cb2' })),
    generateMedicalRecordDraft: vi.fn(async () => ({ draftId: 'draft1' })),
    saveMedicalRecord: vi.fn(async () => ({ recordId: 'mr1' })),
    archiveVisit: vi.fn(async () => ({ archiveId: 'arc1', status: 'ARCHIVED' })),
    listQueue: vi.fn(async () => []),
    callNext: vi.fn(async () => ({ id: 'q1', registrationId: 'reg1' })),
    acceptQueue: vi.fn(async () => ({ id: 'q1', registrationId: 'reg1' })),
    getVisitByRegistration: vi.fn(async () => ({ id: 'v1', patientId: 'p1' })),
    listVisitOverviews: vi.fn(async () => []),
    listMedicalRecords: vi.fn(async () => []),
  },
}))

describe('clinical store AI stream integration', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('starts pre-consultation stream inside patient intake workflow', async () => {
    const store = useClinicalStore()
    await store.runPatientIntake()

    expect(authApi.login).toHaveBeenCalled()
    expect(patientJourneyApi.appendPreConsultationMessage).toHaveBeenCalledWith('pcs1', store.followUpMessage)
    expect(aiApi.createStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'PRE_CONSULTATION_CHAT',
      businessType: 'PRE_CONSULTATION',
      businessId: 'pcs1',
    }))
    expect(store.aiStreams.preConsultation?.status).toBe('COMPLETED')
    expect(store.aiStreams.preConsultation?.content).toBe('PRE_CONSULTATION_CHAT-session final')
  })

  it('starts diagnosis, prescription review, and medical record streams in doctor workflows', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorClinicalPlan()
    await store.runDoctorPrescriptionRecord()

    expect(doctorJourneyApi.createAiSuggestion).toHaveBeenCalled()
    expect(doctorJourneyApi.aiReviewPrescription).toHaveBeenCalled()
    expect(doctorJourneyApi.generateMedicalRecordDraft).toHaveBeenCalled()
    expect(aiApi.createStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'ORDER_SUGGESTION',
      businessType: 'VISIT',
      businessId: 'v1',
    }))
    expect(aiApi.createStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'PRESCRIPTION_REVIEW',
      businessType: 'PRESCRIPTION',
      businessId: 'rx1',
    }))
    expect(aiApi.createStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
      businessType: 'VISIT',
      businessId: 'v1',
    }))
    expect(store.aiStreams.diagnosisSuggestion?.content).toBe('ORDER_SUGGESTION-session final')
    expect(store.aiStreams.prescriptionReview?.content).toBe('PRESCRIPTION_REVIEW-session final')
    expect(store.aiStreams.medicalRecordDraft?.content).toBe('MEDICAL_RECORD_DRAFT-session final')
  })
})
