import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useClinicalStore } from '../clinical'
import { aiApi, authApi, catalogJourneyApi, doctorJourneyApi, patientJourneyApi } from '@/api/modules'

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
    createBusinessStream: vi.fn(async (payload) => ({
      aiRecordId: `${payload.scenario}-record`,
      streamSessionNo: `${payload.scenario}-session`,
      status: 'OPEN',
      sseUrl: `/api/ai/stream-sessions/${payload.scenario}-session/events`,
      streamAccessToken: 'token',
      chunks: [{ sequenceNo: 1, content: `${payload.scenario} chunk`, finalChunk: false }],
    })),
  },
  authApi: {
    login: vi.fn(async () => ({ accessToken: 'token', activeRole: 'PATIENT', roles: ['PATIENT'] })),
  },
  catalogJourneyApi: {
    listPrescriptionTemplates: vi.fn(async () => []),
    getPrescriptionTemplate: vi.fn(),
    createPrescriptionTemplate: vi.fn(async (payload) => ({ id: 'tpl1', ...payload })),
  },
  patientJourneyApi: {
    register: vi.fn(async () => ({ patientId: 'p1' })),
    info: vi.fn(async () => ({ patientId: 'p1', realName: '陈晓' })),
    createPreConsultation: vi.fn(async () => ({ sessionId: 'pcs1' })),
    appendPreConsultationMessage: vi.fn(async () => ({})),
    triage: vi.fn(async () => ({
      sessionId: 'pcs1',
      summary: 'triage',
      departmentId: 'd1',
      recommendedDoctors: [
        { doctorProfileId: 'doc1', staffId: 's1', doctorName: '李医生', canRegister: true },
        { doctorProfileId: 'doc2', staffId: 's2', doctorName: '王医生', title: '副主任医师', canRegister: true },
      ],
    })),
    listSchedules: vi.fn(async (doctorProfileId) => [{
      scheduleId: `sch-${doctorProfileId}`,
      doctorProfileId,
      staffId: doctorProfileId === 'doc2' ? 's2' : 's1',
      doctorName: doctorProfileId === 'doc2' ? '王医生' : '李医生',
      departmentId: 'd1',
      departmentName: '呼吸内科',
      scheduleDate: '2026-06-20',
      timeSlot: 'AM',
      registrationFee: 25,
    }]),
    createRegistration: vi.fn(async (payload) => ({ id: 'reg1', chargeBillId: 'bill1', queueTicketId: 'q1', ...payload })),
    listRegistrations: vi.fn(async () => [{ id: 'reg1', status: 'WAITING', paymentStatus: 'PAID' }]),
    cancelRegistration: vi.fn(async (registrationId) => ({ id: registrationId, status: 'CANCELLED', paymentStatus: 'CANCELLED' })),
    payChargeBill: vi.fn(async () => ({})),
    listChargeBills: vi.fn(async () => [{ id: 'bill1', status: 'PAID', totalAmount: 25, paidAmount: 25 }]),
    listPrescriptions: vi.fn(async () => []),
    listMedicalRecords: vi.fn(async () => []),
    getMedicalRecord: vi.fn(async (recordId) => ({
      id: recordId,
      recordId,
      diagnosis: '急性上呼吸道感染',
      chiefComplaint: '咳嗽三天伴低热',
      presentIllness: '咳嗽三天，低热',
    })),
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
    listMedicalTechResults: vi.fn(async () => [{
      id: 'mt1',
      taskType: 'LAB_TEST',
      itemName: '血常规',
      status: 'FINAL_RESULT_CONFIRMED',
      finalResult: { id: 'fr1', conclusion: '指标未见明显异常' },
    }]),
    createPrescription: vi.fn(async () => ({ id: 'rx1', patientId: 'p1', items: [] })),
    aiReviewPrescription: vi.fn(async () => ({ aiReviewId: 'ar1', riskLevel: 'LOW' })),
    confirmPrescription: vi.fn(async () => ({ id: 'rx1', chargeBillId: 'cb2' })),
    generateMedicalRecordDraft: vi.fn(async () => ({ draftId: 'draft1' })),
    saveMedicalRecord: vi.fn(async () => ({ recordId: 'mr1' })),
    archiveVisit: vi.fn(async () => ({ archiveId: 'arc1', status: 'ARCHIVED' })),
    listPrescriptions: vi.fn(async () => [{
      id: 'rx1',
      confirmedAiReviewId: 'ar1',
      aiReview: { aiReviewId: 'ar1', riskLevel: 'LOW', interactionWarnings: '无相互作用' },
    }]),
    listQueue: vi.fn(async () => []),
    callNext: vi.fn(async () => ({ id: 'q1', registrationId: 'reg1' })),
    acceptQueue: vi.fn(async () => ({ id: 'q1', registrationId: 'reg1' })),
    getVisitByRegistration: vi.fn(async () => ({ id: 'v1', patientId: 'p1' })),
    listVisitOverviews: vi.fn(async () => []),
    listMedicalRecords: vi.fn(async () => []),
    getMedicalRecord: vi.fn(async (recordId) => ({
      id: recordId,
      recordId,
      patientName: '陈晓',
      diagnosis: '急性上呼吸道感染',
      treatmentAdvice: '对症治疗',
    })),
  },
}))

describe('clinical store AI stream integration', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    setActivePinia(createPinia())
  })

  it('starts pre-consultation stream inside patient intake workflow', async () => {
    const store = useClinicalStore()
    await store.runPatientIntake()

    expect(authApi.login).toHaveBeenCalled()
    expect(patientJourneyApi.appendPreConsultationMessage).toHaveBeenCalledWith('pcs1', store.followUpMessage)
    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'PRE_CONSULTATION_CHAT',
      businessType: 'PRE_CONSULTATION',
      businessId: 'pcs1',
    }))
    expect(store.aiStreams.preConsultation?.status).toBe('COMPLETED')
    expect(store.aiStreams.preConsultation?.content).toBe('PRE_CONSULTATION_CHAT-session final')
  })

  it('registers with the recommended doctor selected by the patient', async () => {
    const store = useClinicalStore()
    await store.runPatientIntake()
    store.selectRecommendedDoctor(store.triage!.recommendedDoctors![1])

    await store.runRegistrationPayment()

    expect(patientJourneyApi.listSchedules).toHaveBeenCalledWith('doc2')
    expect(patientJourneyApi.createRegistration).toHaveBeenCalledWith(expect.objectContaining({
      scheduleId: 'sch-doc2',
      doctorProfileId: 'doc2',
      doctorStaffId: 's2',
      doctorName: '王医生',
      doctorTitle: '副主任医师',
    }))
  })

  it('loads patient registration history with follow-up records', async () => {
    const store = useClinicalStore()

    await store.refreshPatientFollowUp()

    expect(patientJourneyApi.listRegistrations).toHaveBeenCalled()
    expect(patientJourneyApi.listChargeBills).toHaveBeenCalled()
    expect(store.registrations).toHaveLength(1)
    expect(store.patientChargeBills).toHaveLength(1)
    expect(store.registration?.id).toBe('reg1')
  })

  it('loads patient medical record detail for electronic record viewing', async () => {
    const store = useClinicalStore()

    await store.viewPatientMedicalRecord({ recordId: 'mr1' })

    expect(patientJourneyApi.getMedicalRecord).toHaveBeenCalledWith('mr1')
    expect(store.selectedPatientMedicalRecord?.diagnosis).toBe('急性上呼吸道感染')
  })

  it('loads doctor medical record detail for case review', async () => {
    const store = useClinicalStore()

    await store.viewDoctorMedicalRecord({ recordId: 'mr1' })

    expect(doctorJourneyApi.getMedicalRecord).toHaveBeenCalledWith('mr1')
    expect(store.selectedDoctorMedicalRecord?.treatmentAdvice).toBe('对症治疗')
  })

  it('saves doctor prescription templates with the backend supported doctor scope', async () => {
    const store = useClinicalStore()
    store.registration = { id: 'reg1', departmentId: 'd1', doctorProfileId: 'doc1' }
    store.prescriptionDiagnosisSummary = '急性上呼吸道感染'
    store.prescriptionDraftItems = [{
      drugId: 'drug1',
      drugName: '布洛芬片',
      dosage: '0.2g',
      usageMethod: '口服',
      frequency: '每日三次',
      durationDays: 3,
      quantity: 1,
      unitPrice: 12,
    }]

    await store.savePersonalPrescriptionTemplate()

    expect(catalogJourneyApi.createPrescriptionTemplate).toHaveBeenCalledWith(expect.objectContaining({
      scope: 'DOCTOR',
      departmentId: 'd1',
      doctorProfileId: 'doc1',
    }))
    expect(store.selectedPrescriptionTemplate?.id).toBe('tpl1')
  })

  it('cancels the current patient registration and updates history', async () => {
    const store = useClinicalStore()
    store.registration = { id: 'reg1', status: 'WAITING', paymentStatus: 'PAID' }
    store.registrations = [store.registration]

    await store.cancelCurrentRegistration()

    expect(patientJourneyApi.cancelRegistration).toHaveBeenCalledWith('reg1')
    expect(store.registration?.status).toBe('CANCELLED')
    expect(store.registrations[0].paymentStatus).toBe('CANCELLED')
  })

  it('generates a clinical plan with pending orders only', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorClinicalPlan()

    expect(store.pendingMedicalOrders).toHaveLength(1)
    expect(store.pendingMedicalOrders[0].itemName).toBe('血常规')
    expect(store.medicalOrders).toHaveLength(0)
    expect(doctorJourneyApi.confirmMedicalOrder).not.toHaveBeenCalled()
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(doctorJourneyApi.listMedicalTechResults).not.toHaveBeenCalled()
  })

  it('confirms pending medical orders without paying for the patient', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.pendingMedicalOrders = [{ orderType: 'LAB_TEST', itemId: 101, itemName: '血常规', quantity: 1 }]

    await store.confirmPendingMedicalOrders()

    expect(doctorJourneyApi.confirmMedicalOrder).toHaveBeenCalledWith('v1', expect.objectContaining({
      itemName: '血常规',
    }))
    expect(store.medicalOrders).toEqual([{ id: 'mo1', chargeBillId: 'cb1' }])
    expect(store.pendingMedicalOrders).toHaveLength(0)
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(doctorJourneyApi.listMedicalTechResults).not.toHaveBeenCalled()
  })

  it('handles empty pending medical orders as a confirmed empty review', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.pendingMedicalOrders = []
    store.medicalOrders = [{ id: 'old-mo', itemName: '旧医嘱' }]

    await store.confirmPendingMedicalOrders()

    expect(doctorJourneyApi.confirmMedicalOrder).not.toHaveBeenCalled()
    expect(store.medicalOrders).toEqual([])
    expect(store.pendingMedicalOrders).toEqual([])
    expect(store.lastAction).toBe('medical-orders-confirmed')
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
  })

  it('confirms prescriptions without paying for the patient', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorPrescriptionRecord()

    expect(doctorJourneyApi.confirmPrescription).toHaveBeenCalledWith('rx1', 'ar1')
    expect(store.prescription?.chargeBillId).toBe('cb2')
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
  })

  it('pays a patient charge bill only from the patient payment action and refreshes follow-up data', async () => {
    const store = useClinicalStore()
    vi.mocked(patientJourneyApi.listChargeBills).mockResolvedValueOnce([
      { id: 'cb1', status: 'PAID', totalAmount: 25, paidAmount: 25 },
    ])

    await store.payPatientChargeBill('cb1')

    expect(patientJourneyApi.payChargeBill).toHaveBeenCalledWith('cb1')
    expect(patientJourneyApi.listChargeBills).toHaveBeenCalled()
    const payOrder = vi.mocked(patientJourneyApi.payChargeBill).mock.invocationCallOrder[0]
    const refreshOrder = vi.mocked(patientJourneyApi.listChargeBills).mock.invocationCallOrder[0]
    expect(payOrder).toBeDefined()
    expect(refreshOrder).toBeDefined()
    expect(payOrder!).toBeLessThan(refreshOrder!)
    expect(store.patientChargeBills).toEqual([{ id: 'cb1', status: 'PAID', totalAmount: 25, paidAmount: 25 }])
  })

  it('does not refresh patient follow-up when charge bill payment fails', async () => {
    const store = useClinicalStore()
    vi.mocked(patientJourneyApi.payChargeBill).mockRejectedValueOnce(new Error('payment failed'))

    await expect(store.payPatientChargeBill('cb1')).rejects.toThrow('payment failed')

    expect(patientJourneyApi.payChargeBill).toHaveBeenCalledWith('cb1')
    expect(patientJourneyApi.listChargeBills).not.toHaveBeenCalled()
    expect(store.loading).toBe(false)
  })

  it('rejects patient charge bill payment when the bill id is missing', async () => {
    const store = useClinicalStore()

    await expect(store.payPatientChargeBill('')).rejects.toThrow('missing chargeBillId')

    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(patientJourneyApi.listChargeBills).not.toHaveBeenCalled()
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
    expect(doctorJourneyApi.listPrescriptions).toHaveBeenCalled()
    expect(store.doctorPrescriptions[0].aiReview?.riskLevel).toBe('LOW')
    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'ORDER_SUGGESTION',
      businessType: 'VISIT',
      businessId: 'v1',
    }))
    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'PRESCRIPTION_REVIEW',
      businessType: 'PRESCRIPTION',
      businessId: 'rx1',
    }))
    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
      businessType: 'VISIT',
      businessId: 'v1',
    }))
    expect(store.aiStreams.diagnosisSuggestion?.content).toBe('ORDER_SUGGESTION-session final')
    expect(store.aiStreams.prescriptionReview?.content).toBe('PRESCRIPTION_REVIEW-session final')
    expect(store.aiStreams.medicalRecordDraft?.content).toBe('MEDICAL_RECORD_DRAFT-session final')
  })
})
