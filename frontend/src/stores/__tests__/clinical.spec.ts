import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useClinicalStore } from '../clinical'
import { aiApi, authApi, catalogJourneyApi, doctorJourneyApi, patientJourneyApi, qualityFeedbackApi } from '@/api/modules'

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
    getDoctor: vi.fn(async (doctorProfileId) => ({
      doctorProfileId,
      doctorName: doctorProfileId === 'doc2' ? '王医生' : '李医生',
      departmentId: 'd1',
      departmentName: '呼吸内科',
      title: doctorProfileId === 'doc2' ? '副主任医师' : '主任医师',
      specialty: '呼吸系统常见病',
      registrationFee: 25,
      consultationCapacity: 12,
      canRegister: true,
      status: 'ACTIVE',
    })),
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
  qualityFeedbackApi: {
    submit: vi.fn(async (payload) => ({
      id: 'qf1',
      feedbackNo: 'QF1',
      status: 'SUBMITTED',
      submittedAt: '2026-06-21T16:00:00.000Z',
      ...payload,
    })),
    list: vi.fn(async () => []),
    handle: vi.fn(),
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
    generateMedicalRecordDraft: vi.fn(async () => ({
      draftId: 'draft1',
      chiefComplaint: 'AI 草稿主诉',
      presentIllness: 'AI 草稿现病史',
      diagnosis: 'AI 草稿诊断',
      treatmentAdvice: 'AI 草稿治疗意见',
    })),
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

  it('loads doctor detail and available schedules for patient registration choice', async () => {
    const store = useClinicalStore()
    await store.runPatientIntake()

    await store.viewDoctorDetail(store.triage!.recommendedDoctors![1])

    expect(patientJourneyApi.getDoctor).toHaveBeenCalledWith('doc2')
    expect(patientJourneyApi.listSchedules).toHaveBeenCalledWith('doc2')
    expect(store.selectedDoctorDetail).toMatchObject({
      doctorProfileId: 'doc2',
      doctorName: '王医生',
      specialty: '呼吸系统常见病',
    })
    expect(store.schedules[0]).toMatchObject({
      scheduleId: 'sch-doc2',
      doctorProfileId: 'doc2',
    })
    expect(store.lastAction).toBe('doctor-detail-viewed')
  })

  it('loads patient registration history with follow-up records', async () => {
    const store = useClinicalStore()

    await store.refreshPatientFollowUp()

    expect(patientJourneyApi.listRegistrations).toHaveBeenCalled()
    expect(patientJourneyApi.listChargeBills).toHaveBeenCalled()
    expect(store.registrations).toHaveLength(1)
    expect(store.patientChargeBills).toHaveLength(1)
    expect(store.registration?.id).toBe('reg1')
    expect(qualityFeedbackApi.list).toHaveBeenCalled()
  })

  it('submits diagnosis quality feedback with visit context', async () => {
    const store = useClinicalStore()
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.registration = {
      id: 'reg1',
      patientId: 'p1',
      departmentName: '呼吸内科',
      doctorName: '李医生',
    }
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.medicalRecord = { recordId: 'mr1' }
    store.qualityFeedbackForm.rating = 4
    store.qualityFeedbackForm.category = 'COMPLAINT'
    store.qualityFeedbackForm.content = '候诊提醒不够及时，希望优化。'

    await store.submitQualityFeedback()

    expect(qualityFeedbackApi.submit).toHaveBeenCalledWith(expect.objectContaining({
      patientId: 'p1',
      patientName: '陈晓',
      registrationId: 'reg1',
      visitCaseId: 'v1',
      medicalRecordId: 'mr1',
      departmentName: '呼吸内科',
      doctorName: '李医生',
      rating: 4,
      category: 'COMPLAINT',
      content: '候诊提醒不够及时，希望优化。',
    }))
    expect(store.latestQualityFeedback?.feedbackNo).toBe('QF1')
    expect(store.qualityFeedbacks).toHaveLength(1)
    expect(store.lastAction).toBe('quality-feedback-submitted')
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

  it('reviews prescriptions without confirming, generating records, archiving, or paying', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorPrescriptionReview()

    expect(doctorJourneyApi.createPrescription).toHaveBeenCalled()
    expect(doctorJourneyApi.aiReviewPrescription).toHaveBeenCalledWith('rx1', expect.objectContaining({
      diagnosisSummary: store.prescriptionDiagnosisSummary,
    }))
    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
    expect(doctorJourneyApi.archiveVisit).not.toHaveBeenCalled()
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(store.prescription?.id).toBe('rx1')
    expect(store.aiReview?.aiReviewId).toBe('ar1')
    expect(store.prescriptionReviewDraftSignature).toBe(store.prescriptionDraftSignature)
    expect(store.canConfirmReviewedPrescription).toBe(true)
  })

  it('confirms a reviewed prescription with the existing AI review id only', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.prescription = { id: 'rx1', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'ar1', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    vi.mocked(doctorJourneyApi.confirmPrescription).mockResolvedValueOnce({
      id: 'rx1',
      chargeBillId: 'cb2',
      status: 'CONFIRMED',
    })

    await store.confirmReviewedPrescription()

    expect(doctorJourneyApi.confirmPrescription).toHaveBeenCalledWith('rx1', 'ar1')
    expect(doctorJourneyApi.confirmPrescription).toHaveBeenCalledTimes(1)
    expect(doctorJourneyApi.listPrescriptions).toHaveBeenCalled()
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
    expect(doctorJourneyApi.archiveVisit).not.toHaveBeenCalled()
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(store.prescription?.chargeBillId).toBe('cb2')
    expect(store.prescription?.status).toBe('CONFIRMED')
    expect(store.confirmedPrescriptionForMedicalRecord).toEqual(store.prescription)
    expect(store.aiReview).toBeUndefined()
    expect(store.prescriptionReviewDraftSignature).toBeUndefined()
    expect(store.canConfirmReviewedPrescription).toBe(false)
    expect(store.lastAction).toBe('prescription-confirmed')

    await expect(store.confirmReviewedPrescription()).rejects.toThrow('missing aiReview')

    expect(doctorJourneyApi.confirmPrescription).toHaveBeenCalledTimes(1)
  })

  it('confirms a reviewed prescription using compatible prescription and review id fields', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.prescription = { prescriptionId: 'rx-compatible', patientId: 'p1' } as any
    store.aiReview = { id: 'ar-compatible', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    vi.mocked(doctorJourneyApi.confirmPrescription).mockResolvedValueOnce({
      id: 'rx-compatible',
      chargeBillId: 'cb-compatible',
      status: 'CONFIRMED',
    })

    await store.confirmReviewedPrescription()

    expect(doctorJourneyApi.confirmPrescription).toHaveBeenCalledWith('rx-compatible', 'ar-compatible')
    expect(doctorJourneyApi.listPrescriptions).toHaveBeenCalled()
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
    expect(doctorJourneyApi.archiveVisit).not.toHaveBeenCalled()
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(store.prescription?.chargeBillId).toBe('cb-compatible')
    expect(store.confirmedPrescriptionForMedicalRecord).toEqual(store.prescription)
    expect(store.canConfirmReviewedPrescription).toBe(false)
  })

  it('rejects prescription confirmation when the reviewed draft has changed', async () => {
    const store = useClinicalStore()
    store.prescription = { id: 'rx1', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'ar1', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    store.prescriptionDiagnosisSummary = '变更后的诊断'

    await expect(store.confirmReviewedPrescription()).rejects.toThrow('prescription review expired')

    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
  })

  it('derives prescription review state and invalidates stale review snapshots', () => {
    const store = useClinicalStore()

    expect(store.prescriptionReviewState).toBe('EMPTY')
    expect(store.isPrescriptionReviewCurrent).toBe(false)
    expect(store.canConfirmReviewedPrescription).toBe(false)

    store.prescription = { id: 'rx1', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'ar1', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature

    expect(store.prescriptionReviewState).toBe('REVIEWED')
    expect(store.isPrescriptionReviewCurrent).toBe(true)
    expect(store.canConfirmReviewedPrescription).toBe(true)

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

    expect(store.prescriptionReviewState).toBe('STALE')
    expect(store.isPrescriptionReviewCurrent).toBe(false)
    expect(store.canConfirmReviewedPrescription).toBe(false)

    store.invalidatePrescriptionReview('draft-changed')

    expect(store.prescription).toBeUndefined()
    expect(store.aiReview).toBeUndefined()
    expect(store.prescriptionReviewDraftSignature).toBeUndefined()
    expect(store.prescriptionReviewState).toBe('EMPTY')
    expect(store.lastAction).toBe('prescription-review-invalidated')
  })

  it('rejects prescription confirmation when prescription is missing', async () => {
    const store = useClinicalStore()
    store.aiReview = { aiReviewId: 'ar1', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature

    await expect(store.confirmReviewedPrescription()).rejects.toThrow('missing prescription')

    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
  })

  it('rejects prescription confirmation when AI review is missing', async () => {
    const store = useClinicalStore()
    store.prescription = { id: 'rx1', patientId: 'p1' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature

    await expect(store.confirmReviewedPrescription()).rejects.toThrow('missing aiReview')

    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
  })

  it('keeps prescription review stream observable without generating a medical record draft', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorPrescriptionReview()

    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'PRESCRIPTION_REVIEW',
      businessType: 'PRESCRIPTION',
      businessId: 'rx1',
    }))
    expect(aiApi.createBusinessStream).not.toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
    }))
    expect(store.aiStreams.prescriptionReview?.content).toBe('PRESCRIPTION_REVIEW-session final')
  })

  it('clears old prescription review state when prescription review stream fails', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.prescription = { id: 'old-rx', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'old-ar', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    vi.mocked(aiApi.createBusinessStream).mockRejectedValueOnce(new Error('stream down'))

    await expect(store.runDoctorPrescriptionReview()).rejects.toThrow('stream down')

    expect(doctorJourneyApi.createPrescription).toHaveBeenCalled()
    expect(doctorJourneyApi.aiReviewPrescription).not.toHaveBeenCalled()
    expect(store.prescription).toBeUndefined()
    expect(store.aiReview).toBeUndefined()
    expect(store.prescriptionReviewDraftSignature).toBeUndefined()
    expect(store.prescriptionReviewState).toBe('EMPTY')
    expect(store.canConfirmReviewedPrescription).toBe(false)
    expect(store.loading).toBe(false)
  })

  it('clears old prescription review state when prescription creation fails', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.prescription = { id: 'old-rx', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'old-ar', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    vi.mocked(doctorJourneyApi.createPrescription).mockRejectedValueOnce(new Error('create failed'))

    await expect(store.runDoctorPrescriptionReview()).rejects.toThrow('create failed')

    expect(doctorJourneyApi.createPrescription).toHaveBeenCalled()
    expect(aiApi.createBusinessStream).not.toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'PRESCRIPTION_REVIEW',
    }))
    expect(doctorJourneyApi.aiReviewPrescription).not.toHaveBeenCalled()
    expect(store.prescription).toBeUndefined()
    expect(store.aiReview).toBeUndefined()
    expect(store.prescriptionReviewDraftSignature).toBeUndefined()
    expect(store.prescriptionReviewState).toBe('EMPTY')
    expect(store.canConfirmReviewedPrescription).toBe(false)
    await expect(store.confirmReviewedPrescription()).rejects.toThrow('missing prescription')
    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
  })

  it('does not mix an old review when a new prescription review fails', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.prescription = { id: 'old-rx', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'old-ar', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    vi.mocked(doctorJourneyApi.aiReviewPrescription).mockRejectedValueOnce(new Error('review failed'))

    await expect(store.runDoctorPrescriptionReview()).rejects.toThrow('review failed')

    expect(store.prescription).toBeUndefined()
    expect(store.aiReview).toBeUndefined()
    expect(store.prescriptionReviewDraftSignature).toBeUndefined()
    expect(store.canConfirmReviewedPrescription).toBe(false)
    await expect(store.confirmReviewedPrescription()).rejects.toThrow('missing prescription')
    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
  })

  it('clears the confirmed prescription snapshot when a new prescription review starts', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.confirmedPrescriptionForMedicalRecord = {
      id: 'confirmed-rx',
      chargeBillId: 'confirmed-bill',
      status: 'CONFIRMED',
      patientId: 'p1',
    }
    vi.mocked(doctorJourneyApi.createPrescription).mockRejectedValueOnce(new Error('create failed'))

    await expect(store.runDoctorPrescriptionReview()).rejects.toThrow('create failed')

    expect(store.confirmedPrescriptionForMedicalRecord).toBeUndefined()
    expect(store.medicalRecordPrescription).toBeUndefined()
    expect(store.canGenerateMedicalRecordDraft).toBe(false)
    await expect(store.runDoctorMedicalRecordDraft()).rejects.toThrow('missing confirmedPrescription')
    expect(aiApi.createBusinessStream).not.toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
    }))
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
  })

  it('generates only an AI medical record draft with the confirmed prescription context', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.medicalOrders = [{ id: 'mo1', itemName: '血常规' }]
    store.medicalTechResults = [{ id: 'mt1', itemName: '血常规', status: 'FINAL_RESULT_CONFIRMED' }]
    store.confirmedPrescriptionForMedicalRecord = {
      id: 'rx-confirmed',
      chargeBillId: 'cb2',
      status: 'CONFIRMED',
      patientId: 'p1',
    }
    store.medicalRecord = { recordId: 'old-mr' }
    store.archive = { archiveId: 'old-arc', status: 'ARCHIVED' }

    await store.runDoctorMedicalRecordDraft()

    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
      businessType: 'VISIT',
      businessId: 'v1',
      input: expect.objectContaining({
        prescription: expect.objectContaining({ id: 'rx-confirmed', chargeBillId: 'cb2' }),
        medicalOrders: store.medicalOrders,
        medicalTechResults: store.medicalTechResults,
      }),
    }))
    expect(doctorJourneyApi.generateMedicalRecordDraft).toHaveBeenCalled()
    const draftPayload = vi.mocked(doctorJourneyApi.generateMedicalRecordDraft).mock.calls[0][0]
    const sourceSnapshot = JSON.parse(String(draftPayload.sourceSnapshot))
    expect(sourceSnapshot.prescription).toEqual(expect.objectContaining({ id: 'rx-confirmed', chargeBillId: 'cb2' }))
    expect(sourceSnapshot.medicalOrders).toEqual(store.medicalOrders)
    expect(sourceSnapshot.medicalTechResults).toEqual(store.medicalTechResults)
    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
    expect(doctorJourneyApi.archiveVisit).not.toHaveBeenCalled()
    expect(doctorJourneyApi.createPrescription).not.toHaveBeenCalled()
    expect(doctorJourneyApi.aiReviewPrescription).not.toHaveBeenCalled()
    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
    expect(patientJourneyApi.payChargeBill).not.toHaveBeenCalled()
    expect(store.medicalRecordDraft?.draftId).toBe('draft1')
    expect(store.medicalRecordContent.diagnosis).toBe('AI 草稿诊断')
    expect(store.medicalRecord).toBeUndefined()
    expect(store.archive).toBeUndefined()
  })

  it('rejects medical record draft generation when prescription is not confirmed', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorPrescriptionReview()
    vi.clearAllMocks()

    await expect(store.runDoctorMedicalRecordDraft()).rejects.toThrow('missing confirmedPrescription')

    expect(aiApi.createBusinessStream).not.toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
    }))
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
  })

  it('rejects medical record draft generation when visit case or patient is missing', async () => {
    const store = useClinicalStore()
    store.confirmedPrescriptionForMedicalRecord = {
      id: 'rx-confirmed',
      chargeBillId: 'cb2',
      status: 'CONFIRMED',
      patientId: 'p1',
    }

    await expect(store.runDoctorMedicalRecordDraft()).rejects.toThrow('missing visitCaseId or patientId')

    expect(aiApi.createBusinessStream).not.toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
    }))
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
  })

  it('recognizes confirmed prescriptions for medical record generation by compatible backend fields', () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    store.prescription = { id: 'rx-status', status: 'CONFIRMED', patientId: 'p1' }
    expect(store.medicalRecordPrescription?.id).toBe('rx-status')
    expect(store.canGenerateMedicalRecordDraft).toBe(true)

    store.prescription = { id: 'rx-review', confirmedAiReviewId: 'ar1', patientId: 'p1' }
    expect(store.medicalRecordPrescription?.id).toBe('rx-review')
    expect(store.canGenerateMedicalRecordDraft).toBe(true)

    store.prescription = { id: 'rx-bill', chargeBillId: 'cb1', patientId: 'p1' }
    expect(store.medicalRecordPrescription?.id).toBe('rx-bill')
    expect(store.canGenerateMedicalRecordDraft).toBe(true)

    store.prescription = { id: 'rx-draft', patientId: 'p1' }
    expect(store.medicalRecordPrescription).toBeUndefined()
    expect(store.canGenerateMedicalRecordDraft).toBe(false)
  })

  it('uses the prescription confirmed by the doctor for medical record generation', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.prescription = { id: 'rx1', patientId: 'p1' }
    store.aiReview = { aiReviewId: 'ar1', riskLevel: 'LOW' }
    store.prescriptionReviewDraftSignature = store.prescriptionDraftSignature
    vi.mocked(doctorJourneyApi.confirmPrescription).mockResolvedValueOnce({
      id: 'rx1',
      chargeBillId: 'cb2',
      status: 'CONFIRMED',
    })

    await store.confirmReviewedPrescription()
    vi.clearAllMocks()

    await store.runDoctorMedicalRecordDraft()

    expect(aiApi.createBusinessStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
      input: expect.objectContaining({
        prescription: expect.objectContaining({ id: 'rx1', chargeBillId: 'cb2', status: 'CONFIRMED' }),
      }),
    }))
    const draftPayload = vi.mocked(doctorJourneyApi.generateMedicalRecordDraft).mock.calls[0][0]
    const sourceSnapshot = JSON.parse(String(draftPayload.sourceSnapshot))
    expect(sourceSnapshot.prescription).toEqual(expect.objectContaining({ id: 'rx1', chargeBillId: 'cb2', status: 'CONFIRMED' }))
  })

  it('saves the confirmed medical record with the doctor edited content', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.medicalRecordDraft = { draftId: 'draft1' }
    store.medicalRecordContent.diagnosis = '医生编辑后的诊断'

    await store.saveConfirmedMedicalRecord()

    expect(doctorJourneyApi.saveMedicalRecord).toHaveBeenCalledWith(expect.objectContaining({
      draftId: 'draft1',
      visitCaseId: 'v1',
      patientId: 'p1',
      content: expect.objectContaining({
        diagnosis: '医生编辑后的诊断',
      }),
    }))
    expect(doctorJourneyApi.archiveVisit).not.toHaveBeenCalled()
    expect(store.medicalRecord?.recordId).toBe('mr1')
    expect(store.archive).toBeUndefined()
  })

  it('archives the current visit only after a formal medical record exists', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.medicalRecord = { recordId: 'mr1' }

    await store.archiveCurrentVisit()

    expect(doctorJourneyApi.archiveVisit).toHaveBeenCalledWith('v1')
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
    expect(store.archive?.archiveId).toBe('arc1')
    expect(store.lastAction).toBe('visit-archived')
  })

  it('rejects saving a medical record when the draft is missing', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await expect(store.saveConfirmedMedicalRecord()).rejects.toThrow('missing medicalRecordDraft')

    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
  })

  it('rejects saving a medical record when visit case or patient is missing', async () => {
    const store = useClinicalStore()
    store.medicalRecordDraft = { draftId: 'draft1' }

    await expect(store.saveConfirmedMedicalRecord()).rejects.toThrow('missing visitCaseId or patientId')

    expect(doctorJourneyApi.saveMedicalRecord).not.toHaveBeenCalled()
  })

  it('rejects archiving when the formal medical record is missing', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }

    await expect(store.archiveCurrentVisit()).rejects.toThrow('missing medicalRecord')

    expect(doctorJourneyApi.archiveVisit).not.toHaveBeenCalled()
  })

  it('does not write a medical record draft when the medical record stream fails', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.confirmedPrescriptionForMedicalRecord = {
      id: 'rx-confirmed',
      chargeBillId: 'cb2',
      status: 'CONFIRMED',
      patientId: 'p1',
    }
    vi.mocked(aiApi.createBusinessStream).mockRejectedValueOnce(new Error('record stream down'))

    await expect(store.runDoctorMedicalRecordDraft()).rejects.toThrow('record stream down')

    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
    expect(store.medicalRecordDraft).toBeUndefined()
    expect(store.loading).toBe(false)
  })

  it('preserves the current medical record form when draft generation fails', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }
    store.confirmedPrescriptionForMedicalRecord = {
      id: 'rx-confirmed',
      chargeBillId: 'cb2',
      status: 'CONFIRMED',
      patientId: 'p1',
    }
    store.medicalRecordContent.diagnosis = '医生当前编辑诊断'
    store.medicalRecordContent.treatmentAdvice = '医生当前编辑医嘱'
    vi.mocked(doctorJourneyApi.generateMedicalRecordDraft).mockRejectedValueOnce(new Error('draft failed'))

    await expect(store.runDoctorMedicalRecordDraft()).rejects.toThrow('draft failed')

    expect(doctorJourneyApi.generateMedicalRecordDraft).toHaveBeenCalled()
    expect(store.medicalRecordDraft).toBeUndefined()
    expect(store.medicalRecordContent.diagnosis).toBe('医生当前编辑诊断')
    expect(store.medicalRecordContent.treatmentAdvice).toBe('医生当前编辑医嘱')
    expect(store.medicalRecord).toBeUndefined()
    expect(store.archive).toBeUndefined()
    expect(store.loading).toBe(false)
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

  it('starts diagnosis and prescription review streams in doctor workflows', async () => {
    const store = useClinicalStore()
    store.visitCase = { id: 'v1', patientId: 'p1' }
    store.patientProfile = { patientId: 'p1', realName: '陈晓' }

    await store.runDoctorClinicalPlan()
    await store.runDoctorPrescriptionRecord()

    expect(doctorJourneyApi.createAiSuggestion).toHaveBeenCalled()
    expect(doctorJourneyApi.aiReviewPrescription).toHaveBeenCalled()
    expect(doctorJourneyApi.confirmPrescription).not.toHaveBeenCalled()
    expect(doctorJourneyApi.generateMedicalRecordDraft).not.toHaveBeenCalled()
    expect(doctorJourneyApi.listPrescriptions).not.toHaveBeenCalled()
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
    expect(store.aiStreams.diagnosisSuggestion?.content).toBe('ORDER_SUGGESTION-session final')
    expect(store.aiStreams.prescriptionReview?.content).toBe('PRESCRIPTION_REVIEW-session final')
  })
})
