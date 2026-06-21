import { defineStore } from 'pinia'
import { aiApi, authApi, catalogJourneyApi, doctorJourneyApi, patientJourneyApi, qualityFeedbackApi } from '@/api/modules'
import type {
  AiScenario,
  AiStreamSession,
  AiReviewResult,
  AiSuggestionDraft,
  ArchiveResult,
  ChargeBill,
  DoctorSummary,
  MedicalOrder,
  MedicalTechTask,
  MedicalRecordItem,
  PatientInfoResponse,
  PatientRegisterResponse,
  QualityFeedback,
  QualityFeedbackCategory,
  RecommendedDoctor,
  PrescriptionItem,
  PrescriptionTemplateDetail,
  PrescriptionTemplateSummary,
  PreConsultationSession,
  Prescription,
  QueueTicket,
  RegistrationRecord,
  ScheduleSnapshot,
  TriageResult,
  VisitCase,
  VisitOverview,
} from '@/api/types'

interface ClinicalState {
  loading: boolean
  patientForm: typeof defaultPatient
  complaintForm: typeof defaultComplaint
  qualityFeedbackForm: typeof defaultQualityFeedback
  followUpMessage: string
  patientProfile?: PatientInfoResponse
  patientRegistration?: PatientRegisterResponse
  preConsultation?: PreConsultationSession
  triage?: TriageResult
  intakeError?: string
  selectedRecommendedDoctor?: RecommendedDoctor
  selectedDoctorDetail?: DoctorSummary
  manualDepartmentId: string
  manualDoctorProfileId: string
  manualDoctors: DoctorSummary[]
  schedules: ScheduleSnapshot[]
  registration?: RegistrationRecord
  registrations: RegistrationRecord[]
  queueTicket?: QueueTicket
  queue: QueueTicket[]
  visitOverviews: VisitOverview[]
  visitCase?: VisitCase
  aiSuggestion?: AiSuggestionDraft
  medicalOrders: MedicalOrder[]
  pendingMedicalOrders: MedicalOrder[]
  medicalTechResults: MedicalTechTask[]
  prescription?: Prescription
  confirmedPrescriptionForMedicalRecord?: Prescription
  aiReview?: AiReviewResult
  medicalRecordDraft?: MedicalRecordItem
  medicalRecord?: MedicalRecordItem
  archive?: ArchiveResult
  selectedPatientMedicalRecord?: MedicalRecordItem
  patientPrescriptions: Prescription[]
  patientMedicalRecords: MedicalRecordItem[]
  patientTreatmentRecords: Array<Record<string, unknown>>
  patientDispenseRecords: Array<Record<string, unknown>>
  patientChargeBills: ChargeBill[]
  qualityFeedbacks: QualityFeedback[]
  latestQualityFeedback?: QualityFeedback
  doctorMedicalRecords: MedicalRecordItem[]
  selectedDoctorMedicalRecord?: MedicalRecordItem
  doctorPrescriptions: Prescription[]
  recordSearchKeyword: string
  prescriptionTemplates: PrescriptionTemplateSummary[]
  selectedPrescriptionTemplate?: PrescriptionTemplateDetail
  prescriptionDraftItems: PrescriptionItem[]
  prescriptionDiagnosisSummary: string
  prescriptionReviewDraftSignature?: string
  medicalRecordContent: MedicalRecordContent
  aiStreams: Partial<Record<ClinicalAiStreamKey, ClinicalAiStreamState>>
  activeAiStreamKey?: ClinicalAiStreamKey
  lastAction?: string
}

type MedicalRecordContent = ReturnType<typeof contentFromDraft>

type PrescriptionReviewState = 'EMPTY' | 'REVIEWED' | 'STALE'

interface PrescriptionDraftSignatureSource {
  diagnosisSummary: string
  templateId?: string | number
  items: PrescriptionItem[]
}

type ClinicalAiStreamKey = 'preConsultation' | 'diagnosisSuggestion' | 'prescriptionReview' | 'medicalRecordDraft'

interface ClinicalAiStreamState {
  title: string
  scenario: AiScenario
  businessType: string
  businessId?: string | number
  streamSessionNo?: string
  aiRecordId?: string | number
  status: AiStreamSession['status'] | 'STARTING'
  content: string
  error?: string
}

const defaultPatient = {
  realName: '陈晓',
  phone: '13800000000',
  gender: 'UNKNOWN',
  birthDate: '1990-01-01',
  idDocumentType: 'ID_CARD',
  idDocumentNo: 'ID202606200001',
  address: 'acceptance',
  emergencyContactName: 'Acceptance Contact',
  emergencyContactPhone: '13900000000',
}

const defaultComplaint = {
  chiefComplaint: '咳嗽三天伴低热',
  symptomDescription: '咳嗽三天，体温 37.8C，咽痛，无胸痛',
  medicalHistory: '无特殊病史',
  visitPurpose: '门诊评估',
}

const defaultQualityFeedback = {
  rating: 5,
  serviceRating: 5,
  diagnosisRating: 5,
  medicationRating: 5,
  waitingRating: 4,
  category: 'SUGGESTION' as QualityFeedbackCategory,
  content: '医生解释清楚，线上流程顺畅，希望继续优化候诊提醒。',
  contactAllowed: true,
}

function firstId<T extends { id?: string | number; visitCaseId?: string | number }>(item?: T) {
  return item?.id ?? item?.visitCaseId
}

function parseAiSuggestionContent(suggestion?: AiSuggestionDraft): Record<string, unknown> {
  if (!suggestion?.contentJson) return {}
  try {
    const parsed = JSON.parse(suggestion.contentJson) as Record<string, unknown>
    return (parsed.result && typeof parsed.result === 'object') ? parsed.result as Record<string, unknown> : parsed
  } catch {
    return {}
  }
}

function firstString(value: unknown): string | undefined {
  if (Array.isArray(value)) {
    return value.find((item) => typeof item === 'string' && item.trim()) as string | undefined
  }
  return typeof value === 'string' && value.trim() ? value : undefined
}

function aiSuggestedMedicalOrder(suggestion?: AiSuggestionDraft) {
  const result = parseAiSuggestionContent(suggestion)
  const itemName = firstString(result.examSuggestions)
    ?? firstString(result.labSuggestions)
    ?? firstString(result.examinationSuggestions)
    ?? firstString(suggestion?.examinationSuggestions)
    ?? '血常规'
  const isLab = itemName.includes('血') || itemName.toLowerCase().includes('blood')
  return {
    orderType: isLab ? 'LAB_TEST' : 'EXAMINATION',
    itemId: isLab ? 2 : 1,
    itemName,
    quantity: 1,
    instructions: '医生复核 AI 建议后确认执行',
  }
}

function asStringList(value: unknown): string[] {
  if (Array.isArray(value)) {
    return value.filter((item): item is string => typeof item === 'string' && Boolean(item.trim()))
  }
  return typeof value === 'string' && value.trim() ? [value] : []
}

function aiSuggestedMedicalOrders(suggestion?: AiSuggestionDraft): MedicalOrder[] {
  const result = parseAiSuggestionContent(suggestion)
  const examSuggestions = [
    ...asStringList(result.examSuggestions),
    ...asStringList(result.examinationSuggestions),
    ...asStringList(suggestion?.examinationSuggestions),
  ]
  const labSuggestions = [
    ...asStringList(result.labSuggestions),
    ...asStringList(suggestion?.labSuggestions),
  ]
  const treatmentSuggestions = [
    ...asStringList(result.treatmentSuggestions),
    ...asStringList(suggestion?.treatmentSuggestions),
  ]
  const orders = [
    ...examSuggestions.map((itemName, index) => ({
      orderType: 'EXAMINATION',
      itemId: index + 1,
      itemName,
      quantity: 1,
      instructions: '医生复核 AI 检查建议后确认执行',
    })),
    ...labSuggestions.map((itemName, index) => ({
      orderType: 'LAB_TEST',
      itemId: index + 101,
      itemName,
      quantity: 1,
      instructions: '医生复核 AI 检验建议后确认执行',
    })),
    ...treatmentSuggestions.map((itemName, index) => ({
      orderType: 'TREATMENT',
      itemId: index + 201,
      itemName,
      quantity: 1,
      instructions: '医生复核 AI 处置建议后确认执行',
    })),
  ]
  return orders.length ? orders : [aiSuggestedMedicalOrder(suggestion)]
}

function contentFromDraft(draft?: MedicalRecordItem) {
  return {
    chiefComplaint: draft?.chiefComplaint ?? defaultComplaint.chiefComplaint,
    presentIllness: draft?.presentIllness ?? defaultComplaint.symptomDescription,
    pastHistory: draft?.pastHistory ?? defaultComplaint.medicalHistory,
    physicalExam: draft?.physicalExam ?? '医生复核后补充体格检查',
    auxiliaryExamSummary: draft?.auxiliaryExamSummary ?? '检查/检验结果由医生复核后归档',
    treatmentSummary: draft?.treatmentSummary ?? '已完成门诊处置和用药审核',
    diagnosis: draft?.diagnosis ?? '急性上呼吸道感染',
    treatmentAdvice: draft?.treatmentAdvice ?? '对症治疗，必要时复诊',
  }
}

function buildPrescriptionDraftSignature(source: PrescriptionDraftSignatureSource): string {
  return JSON.stringify({
    diagnosisSummary: source.diagnosisSummary,
    templateId: source.templateId,
    items: source.items.map((item) => ({
      drugId: item.drugId,
      drugName: item.drugName,
      dosage: item.dosage,
      usageMethod: item.usageMethod,
      frequency: item.frequency,
      durationDays: item.durationDays,
      quantity: item.quantity,
      unitPrice: item.unitPrice,
      remarks: item.remarks,
    })),
  })
}

function prescriptionDraftSignatureFromState(state: ClinicalState) {
  return buildPrescriptionDraftSignature({
    diagnosisSummary: state.prescriptionDiagnosisSummary,
    templateId: state.selectedPrescriptionTemplate?.id,
    items: state.prescriptionDraftItems,
  })
}

function getPrescriptionId(prescription?: Prescription): string | number | undefined {
  return prescription?.prescriptionId ?? prescription?.id
}

function getAiReviewId(review?: AiReviewResult): string | number | undefined {
  return review?.aiReviewId ?? review?.id
}

function getMedicalRecordDraftId(record?: MedicalRecordItem): string | number | undefined {
  return record?.draftId ?? record?.id
}

function getMedicalRecordId(record?: MedicalRecordItem): string | number | undefined {
  return record?.recordId ?? record?.id
}

function isConfirmedPrescription(prescription?: Prescription): boolean {
  return Boolean(
    prescription
    && (
      prescription.status === 'CONFIRMED'
      || prescription.confirmedAiReviewId
      || prescription.chargeBillId
    ),
  )
}

const clinicalStreamPollDelayMs = 250

function waitClinicalStreamPoll() {
  return new Promise((resolve) => window.setTimeout(resolve, clinicalStreamPollDelayMs))
}

export const useClinicalStore = defineStore('clinical', {
  state: (): ClinicalState => ({
    loading: false,
    patientForm: { ...defaultPatient },
    complaintForm: { ...defaultComplaint },
    qualityFeedbackForm: { ...defaultQualityFeedback },
    followUpMessage: '体温 37.8C，咽痛，无胸痛，想尽快确认是否需要检查。',
    manualDepartmentId: '1',
    manualDoctorProfileId: '',
    manualDoctors: [],
    schedules: [],
    registrations: [],
    queue: [],
    visitOverviews: [],
    medicalOrders: [],
    pendingMedicalOrders: [],
    medicalTechResults: [],
    confirmedPrescriptionForMedicalRecord: undefined,
    patientPrescriptions: [],
    patientMedicalRecords: [],
    patientTreatmentRecords: [],
    patientDispenseRecords: [],
    patientChargeBills: [],
    qualityFeedbacks: [],
    doctorMedicalRecords: [],
    doctorPrescriptions: [],
    recordSearchKeyword: '',
    prescriptionTemplates: [],
    prescriptionDraftItems: [],
    prescriptionDiagnosisSummary: '急性上呼吸道感染',
    prescriptionReviewDraftSignature: undefined,
    medicalRecordContent: contentFromDraft(),
    aiStreams: {},
  }),
  getters: {
    patientId: (state) => state.patientProfile?.patientId
      ?? state.patientRegistration?.patientId
      ?? state.registration?.patientId
      ?? state.visitCase?.patientId
      ?? state.visitOverviews[0]?.patientId,
    patientName: (state) => state.patientProfile?.realName ?? '陈晓',
    preConsultationSessionId: (state) => state.preConsultation?.sessionId ?? state.triage?.sessionId,
    registrationId: (state) => state.registration?.id,
    registrationBillId: (state) => state.registration?.chargeBillId,
    queueTicketId: (state) => state.queueTicket?.id ?? state.registration?.queueTicketId,
    visitCaseId: (state) => firstId(state.visitCase) ?? state.visitOverviews[0]?.visitCaseId ?? state.visitOverviews[0]?.id,
    prescriptionId: (state) => getPrescriptionId(state.prescription),
    prescriptionBillId: (state) => state.prescription?.chargeBillId,
    medicalRecordDraftId: (state) => getMedicalRecordDraftId(state.medicalRecordDraft),
    medicalRecordId: (state) => getMedicalRecordId(state.medicalRecord),
    archiveStatus: (state) => state.archive?.archiveStatus ?? state.archive?.status,
    medicalRecordPrescription: (state) => state.confirmedPrescriptionForMedicalRecord
      ?? (isConfirmedPrescription(state.prescription) ? state.prescription : undefined),
    canGenerateMedicalRecordDraft: (state) => Boolean(
      (firstId(state.visitCase) ?? state.visitOverviews[0]?.visitCaseId ?? state.visitOverviews[0]?.id)
      && (
        state.patientProfile?.patientId
        ?? state.patientRegistration?.patientId
        ?? state.registration?.patientId
        ?? state.visitCase?.patientId
        ?? state.visitOverviews[0]?.patientId
      )
      && (
        state.confirmedPrescriptionForMedicalRecord
        ?? (isConfirmedPrescription(state.prescription) ? state.prescription : undefined)
      ),
    ),
    canSaveConfirmedMedicalRecord: (state) => Boolean(getMedicalRecordDraftId(state.medicalRecordDraft)),
    canArchiveCurrentVisit: (state) => Boolean(
      (firstId(state.visitCase) ?? state.visitOverviews[0]?.visitCaseId ?? state.visitOverviews[0]?.id)
      && getMedicalRecordId(state.medicalRecord),
    ),
    prescriptionDraftSignature: (state) => prescriptionDraftSignatureFromState(state),
    prescriptionReviewState: (state): PrescriptionReviewState => {
      if (!state.prescription || !state.aiReview) return 'EMPTY'
      return state.prescriptionReviewDraftSignature === prescriptionDraftSignatureFromState(state)
        ? 'REVIEWED'
        : 'STALE'
    },
    isPrescriptionReviewCurrent: (state) => Boolean(
      state.prescription
      && state.aiReview
      && state.prescriptionReviewDraftSignature === prescriptionDraftSignatureFromState(state),
    ),
    canConfirmReviewedPrescription: (state) => Boolean(
      state.prescription
      && state.aiReview
      && state.prescriptionReviewDraftSignature === prescriptionDraftSignatureFromState(state)
      && getPrescriptionId(state.prescription)
      && getAiReviewId(state.aiReview),
    ),
  },
  actions: {
    selectRecommendedDoctor(doctor: RecommendedDoctor) {
      this.selectedRecommendedDoctor = doctor
      this.selectedDoctorDetail = undefined
      this.manualDoctorProfileId = ''
      this.lastAction = 'recommended-doctor-selected'
    },
    selectManualDoctor(doctor: DoctorSummary) {
      const doctorProfileId = doctor.doctorProfileId ?? doctor.doctorId
      this.manualDoctorProfileId = doctorProfileId === undefined ? '' : String(doctorProfileId)
      this.selectedRecommendedDoctor = undefined
      this.selectedDoctorDetail = doctor
      this.lastAction = 'manual-doctor-selected'
    },
    async viewDoctorDetail(doctor: RecommendedDoctor | DoctorSummary | string | number) {
      const doctorProfileId = typeof doctor === 'string' || typeof doctor === 'number'
        ? doctor
        : doctor.doctorProfileId ?? ('doctorId' in doctor ? doctor.doctorId : undefined)
      if (!doctorProfileId) throw new Error('missing doctorProfileId')
      const detail = await patientJourneyApi.getDoctor(doctorProfileId)
      this.selectedDoctorDetail = detail
      this.schedules = await patientJourneyApi.listSchedules(detail.doctorProfileId ?? detail.doctorId ?? doctorProfileId)
      this.lastAction = 'doctor-detail-viewed'
      return detail
    },
    async loadManualDoctors(departmentId: string | number = this.manualDepartmentId || this.triage?.departmentId || '1') {
      this.manualDepartmentId = String(departmentId)
      this.manualDoctors = await patientJourneyApi.listDoctors(departmentId)
      const firstAvailable = this.manualDoctors.find((doctor) => doctor.canRegister !== false) ?? this.manualDoctors[0]
      if (firstAvailable) {
        this.manualDoctorProfileId = String(firstAvailable.doctorProfileId ?? firstAvailable.doctorId ?? '')
        this.selectedDoctorDetail = firstAvailable
      }
      this.lastAction = 'manual-doctors-loaded'
      return this.manualDoctors
    },
    async loadManualSchedules() {
      if (!this.manualDoctorProfileId) {
        await this.loadManualDoctors()
      }
      this.schedules = await patientJourneyApi.listSchedules(this.manualDoctorProfileId || undefined)
      this.lastAction = 'manual-schedules-loaded'
      return this.schedules
    },
    async runPatientIntake() {
      this.loading = true
      try {
        this.intakeError = undefined
        this.patientRegistration = await patientJourneyApi.register({
          ...this.patientForm,
          idDocumentNo: `ID${Date.now()}`,
        })
        await authApi.login({
          username: this.patientForm.phone,
          password: 'password',
          loginType: 'PATIENT',
          activeRole: 'PATIENT',
        })
        this.patientProfile = await patientJourneyApi.info()
        this.preConsultation = await patientJourneyApi.createPreConsultation(this.complaintForm)
        await this.startClinicalAiStream('preConsultation', {
          title: '预问诊流式响应',
          scenario: 'PRE_CONSULTATION_CHAT',
          businessType: 'PRE_CONSULTATION',
          businessId: this.preConsultation.sessionId,
          patientId: this.patientId,
          input: {
            ...this.complaintForm,
            followUpMessage: this.followUpMessage,
          },
        })
        await patientJourneyApi.appendPreConsultationMessage(
          this.preConsultation.sessionId,
          this.followUpMessage,
        )
        this.triage = await patientJourneyApi.triage(this.preConsultation.sessionId)
        this.selectedRecommendedDoctor = this.triage.recommendedDoctors?.find((doctor) => doctor.canRegister !== false)
          ?? this.triage.recommendedDoctors?.[0]
        this.medicalRecordContent.chiefComplaint = this.complaintForm.chiefComplaint
        this.medicalRecordContent.presentIllness = this.complaintForm.symptomDescription
        this.medicalRecordContent.pastHistory = this.complaintForm.medicalHistory
        this.lastAction = 'patient-intake'
      } catch (err) {
        this.intakeError = err instanceof Error ? err.message : 'AI 分诊暂不可用，请手动选择科室或医生。'
        await this.loadManualDoctors(this.triage?.departmentId ?? this.manualDepartmentId)
        this.lastAction = 'patient-intake-manual-fallback'
      } finally {
        this.loading = false
      }
    },
    async runRegistrationPayment() {
      this.loading = true
      try {
        const recommendedDoctor = this.selectedRecommendedDoctor
          ?? this.triage?.recommendedDoctors?.find((doctor) => doctor.canRegister !== false)
          ?? this.triage?.recommendedDoctors?.[0]
        const manualDoctor = this.manualDoctors.find((doctor) => String(doctor.doctorProfileId ?? doctor.doctorId) === String(this.manualDoctorProfileId))
        const doctorProfileId = recommendedDoctor?.doctorProfileId
          ?? manualDoctor?.doctorProfileId
          ?? manualDoctor?.doctorId
          ?? this.manualDoctorProfileId
        this.schedules = await patientJourneyApi.listSchedules(doctorProfileId)
        const schedule = this.schedules[0]
        if (!schedule) throw new Error('missing available schedule')
        this.registration = await patientJourneyApi.createRegistration({
          preConsultationSessionId: this.preConsultationSessionId,
          scheduleId: schedule.scheduleId,
          departmentId: schedule.departmentId ?? this.triage?.departmentId ?? manualDoctor?.departmentId,
          departmentName: schedule.departmentName ?? this.triage?.departmentName ?? manualDoctor?.departmentName,
          doctorProfileId: schedule.doctorProfileId ?? recommendedDoctor?.doctorProfileId ?? manualDoctor?.doctorProfileId ?? manualDoctor?.doctorId,
          doctorStaffId: schedule.staffId ?? recommendedDoctor?.staffId ?? manualDoctor?.staffId,
          doctorName: schedule.doctorName ?? recommendedDoctor?.doctorName ?? manualDoctor?.doctorName,
          doctorTitle: recommendedDoctor?.title ?? manualDoctor?.title ?? '主任医师',
          appointmentDate: schedule.scheduleDate ?? schedule.appointmentDate,
          timeSlot: schedule.timeSlot,
          registrationFee: schedule.registrationFee ?? recommendedDoctor?.registrationFee ?? manualDoctor?.registrationFee ?? 0,
        })
        if (this.registration.chargeBillId) {
          await patientJourneyApi.payChargeBill(this.registration.chargeBillId)
        }
        this.registrations = await patientJourneyApi.listRegistrations()
        this.registration = this.registrations.find((item) => String(item.id) === String(this.registration?.id)) ?? this.registrations[0] ?? this.registration
        if (this.registration?.queueTicketId) {
          this.queueTicket = {
            id: this.registration.queueTicketId,
            registrationId: this.registration.id,
            patientId: this.registration.patientId,
            departmentId: this.registration.departmentId,
            doctorProfileId: this.registration.doctorProfileId,
            appointmentDate: this.registration.appointmentDate,
            status: 'WAITING',
          }
        }
        this.lastAction = 'registration-payment'
      } finally {
        this.loading = false
      }
    },
    async refreshPatientFollowUp() {
      this.loading = true
      try {
        const [registrations, prescriptions, records, treatments, dispenses, bills] = await Promise.all([
          patientJourneyApi.listRegistrations(),
          patientJourneyApi.listPrescriptions(),
          patientJourneyApi.listMedicalRecords(),
          patientJourneyApi.listTreatmentRecords(),
          patientJourneyApi.listDispenseOrders(),
          patientJourneyApi.listChargeBills(),
        ])
        this.registrations = registrations
        this.registration = registrations.find((item) => String(item.id) === String(this.registration?.id))
          ?? registrations[0]
          ?? this.registration
        this.patientPrescriptions = prescriptions
        this.patientMedicalRecords = records
        this.selectedPatientMedicalRecord = records[0] ?? this.selectedPatientMedicalRecord
        this.patientTreatmentRecords = treatments
        this.patientDispenseRecords = dispenses
        this.patientChargeBills = bills
        this.qualityFeedbacks = await qualityFeedbackApi.list()
        this.lastAction = 'patient-follow-up'
      } finally {
        this.loading = false
      }
    },
    async submitQualityFeedback() {
      if (!this.qualityFeedbackForm.content.trim()) throw new Error('missing feedback content')
      this.loading = true
      try {
        const record = await qualityFeedbackApi.submit({
          patientId: this.patientId,
          patientName: this.patientName,
          registrationId: this.registrationId,
          visitCaseId: this.visitCaseId,
          medicalRecordId: this.medicalRecordId,
          departmentName: this.registration?.departmentName ?? this.triage?.departmentName,
          doctorName: this.registration?.doctorName
            ?? this.selectedRecommendedDoctor?.doctorName
            ?? this.selectedDoctorDetail?.doctorName,
          rating: this.qualityFeedbackForm.rating,
          serviceRating: this.qualityFeedbackForm.serviceRating,
          diagnosisRating: this.qualityFeedbackForm.diagnosisRating,
          medicationRating: this.qualityFeedbackForm.medicationRating,
          waitingRating: this.qualityFeedbackForm.waitingRating,
          category: this.qualityFeedbackForm.category,
          content: this.qualityFeedbackForm.content.trim(),
          contactAllowed: this.qualityFeedbackForm.contactAllowed,
        })
        this.latestQualityFeedback = record
        this.qualityFeedbacks = [record, ...this.qualityFeedbacks.filter((item) => item.id !== record.id)]
        this.lastAction = 'quality-feedback-submitted'
        return record
      } finally {
        this.loading = false
      }
    },
    async payPatientChargeBill(chargeBillId: string | number) {
      if (chargeBillId === undefined || chargeBillId === null || chargeBillId === '') {
        throw new Error('missing chargeBillId')
      }
      this.loading = true
      try {
        await patientJourneyApi.payChargeBill(chargeBillId)
        await this.refreshPatientFollowUp()
      } finally {
        this.loading = false
      }
    },
    async viewPatientMedicalRecord(record: MedicalRecordItem) {
      const recordId = record.recordId ?? record.id
      if (!recordId) throw new Error('missing medical record id')
      this.selectedPatientMedicalRecord = await patientJourneyApi.getMedicalRecord(recordId)
      this.lastAction = 'patient-medical-record-detail'
      return this.selectedPatientMedicalRecord
    },
    async cancelCurrentRegistration() {
      const registrationId = this.registrationId
      if (!registrationId) throw new Error('missing registrationId')
      this.loading = true
      try {
        const cancelled = await patientJourneyApi.cancelRegistration(registrationId)
        this.registration = { ...this.registration, ...cancelled }
        this.registrations = this.registrations.map((item) => String(item.id) === String(registrationId)
          ? { ...item, ...cancelled }
          : item)
        if (!this.registrations.some((item) => String(item.id) === String(registrationId))) {
          this.registrations = [this.registration, ...this.registrations].filter(Boolean) as RegistrationRecord[]
        }
        this.lastAction = 'registration-cancel'
        return this.registration
      } finally {
        this.loading = false
      }
    },
    async runDoctorReception() {
      this.loading = true
      try {
        const doctorProfileId = this.registration?.doctorProfileId ?? this.triage?.recommendedDoctors?.[0]?.doctorProfileId ?? '1'
        const appointmentDate = this.registration?.appointmentDate ?? this.schedules[0]?.scheduleDate
        this.queue = await doctorJourneyApi.listQueue(doctorProfileId, appointmentDate)
        this.queueTicket = await doctorJourneyApi.callNext(doctorProfileId, appointmentDate)
        this.queueTicket = await doctorJourneyApi.acceptQueue(this.queueTicket.id)
        if (this.queueTicket.registrationId ?? this.registrationId) {
          this.visitCase = await doctorJourneyApi.getVisitByRegistration(this.queueTicket.registrationId ?? this.registrationId!)
        }
        this.visitOverviews = await doctorJourneyApi.listVisitOverviews()
        await this.loadDoctorPrescriptionHistory()
        this.lastAction = 'doctor-reception'
      } finally {
        this.loading = false
      }
    },
    async runDoctorClinicalPlan() {
      const visitCaseId = this.visitCaseId
      if (!visitCaseId) throw new Error('missing visitCaseId')
      this.loading = true
      try {
        await doctorJourneyApi.saveInitial(visitCaseId, {
          chiefComplaint: this.complaintForm.chiefComplaint,
          presentIllness: this.complaintForm.symptomDescription,
          physicalExam: '咽部充血，肺部听诊未闻及明显湿啰音',
        })
        await doctorJourneyApi.saveDiagnosis(visitCaseId, {
          diagnosisCode: 'J06.900',
          diagnosisName: '急性上呼吸道感染',
          primaryDiagnosis: true,
        })
        await this.startClinicalAiStream('diagnosisSuggestion', {
          title: '辅助诊断与医嘱建议流式响应',
          scenario: 'ORDER_SUGGESTION',
          businessType: 'VISIT',
          businessId: visitCaseId,
          patientId: this.patientId,
          input: {
            chiefComplaint: this.complaintForm.chiefComplaint,
            presentIllness: this.complaintForm.symptomDescription,
            triageSummary: this.triage?.summary,
            diagnosis: this.prescriptionDiagnosisSummary,
          },
        })
        this.aiSuggestion = await doctorJourneyApi.createAiSuggestion(visitCaseId, {
          suggestionType: 'MEDICAL_ORDER',
          chiefComplaint: this.complaintForm.chiefComplaint,
          triageSummary: this.triage?.summary,
          diagnosis: this.prescriptionDiagnosisSummary,
        })
        this.pendingMedicalOrders = aiSuggestedMedicalOrders(this.aiSuggestion)
        this.medicalOrders = []
        this.lastAction = 'doctor-clinical-plan'
      } finally {
        this.loading = false
      }
    },
    async confirmPendingMedicalOrders() {
      const visitCaseId = this.visitCaseId
      if (!visitCaseId) throw new Error('missing visitCaseId')
      this.loading = true
      try {
        const confirmedOrders: MedicalOrder[] = []
        for (const order of this.pendingMedicalOrders) {
          const confirmed = await doctorJourneyApi.confirmMedicalOrder(visitCaseId, order)
          confirmedOrders.push(confirmed)
        }
        this.medicalOrders = confirmedOrders
        this.pendingMedicalOrders = []
        this.lastAction = 'medical-orders-confirmed'
      } finally {
        this.loading = false
      }
    },
    async loadMedicalTechResults() {
      const visitCaseId = this.visitCaseId
      if (!visitCaseId) {
        this.medicalTechResults = []
        return this.medicalTechResults
      }
      this.medicalTechResults = await doctorJourneyApi.listMedicalTechResults(visitCaseId)
      return this.medicalTechResults
    },
    async searchMedicalRecords() {
      this.loading = true
      try {
        this.doctorMedicalRecords = await doctorJourneyApi.listMedicalRecords({
          patientKeyword: this.recordSearchKeyword,
          visitCaseId: this.visitCaseId,
        })
        this.selectedDoctorMedicalRecord = this.doctorMedicalRecords[0] ?? this.selectedDoctorMedicalRecord
        this.lastAction = 'medical-record-search'
      } finally {
        this.loading = false
      }
    },
    async viewDoctorMedicalRecord(record: MedicalRecordItem) {
      const recordId = record.recordId ?? record.id
      if (!recordId) throw new Error('missing medical record id')
      this.selectedDoctorMedicalRecord = await doctorJourneyApi.getMedicalRecord(recordId)
      this.lastAction = 'doctor-medical-record-detail'
      return this.selectedDoctorMedicalRecord
    },
    async loadDoctorPrescriptionHistory() {
      this.doctorPrescriptions = await doctorJourneyApi.listPrescriptions({
        patientId: this.patientId,
        visitCaseId: this.visitCaseId,
      })
      return this.doctorPrescriptions
    },
    async loadPrescriptionTemplates() {
      this.prescriptionTemplates = await catalogJourneyApi.listPrescriptionTemplates()
      return this.prescriptionTemplates
    },
    async applyPrescriptionTemplate(templateId: string | number) {
      this.selectedPrescriptionTemplate = await catalogJourneyApi.getPrescriptionTemplate(templateId)
      this.prescriptionDraftItems = this.selectedPrescriptionTemplate.items?.map((item) => ({
        drugId: item.medicineId,
        drugName: item.medicineName ?? '未命名药品',
        dosage: item.dosage,
        usageMethod: item.usageMethod,
        frequency: item.frequency,
        durationDays: item.days,
        quantity: item.quantity,
        unitPrice: item.unitPrice,
        remarks: [item.specification, item.dosageForm].filter(Boolean).join(' ') || undefined,
      })) ?? []
    },
    async savePersonalPrescriptionTemplate() {
      const doctorProfileId = this.registration?.doctorProfileId ?? this.triage?.recommendedDoctors?.[0]?.doctorProfileId
      const saved = await catalogJourneyApi.createPrescriptionTemplate({
        templateCode: `PTPL${Date.now()}`,
        name: `${this.prescriptionDiagnosisSummary || '个人'}处方模板`,
        scope: 'DOCTOR',
        departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
        doctorProfileId,
        description: '医生端从当前处方草稿保存为个人模板',
        status: 'ENABLED',
        items: this.prescriptionDraftItems.map((item, index) => ({
          medicineId: item.drugId,
          medicineCode: `RX-${item.drugId ?? index + 1}`,
          medicineName: item.drugName || `药品${index + 1}`,
          dosage: item.dosage,
          usageMethod: item.usageMethod,
          frequency: item.frequency,
          days: item.durationDays,
          quantity: item.quantity,
          unitPrice: item.unitPrice,
          unit: '盒',
          sortOrder: index + 1,
        })),
      })
      this.selectedPrescriptionTemplate = saved
      this.prescriptionTemplates = [saved, ...this.prescriptionTemplates]
      this.lastAction = 'personal-template-save'
      return saved
    },
    addPrescriptionItem() {
      this.prescriptionDraftItems.push({
        drugName: '',
        dosage: '',
        usageMethod: '',
        frequency: '',
        durationDays: 1,
        quantity: 1,
        unitPrice: 0,
      })
    },
    removePrescriptionItem(index: number) {
      this.prescriptionDraftItems.splice(index, 1)
    },
    invalidatePrescriptionReview(reason?: string) {
      this.prescription = undefined
      this.confirmedPrescriptionForMedicalRecord = undefined
      this.aiReview = undefined
      this.prescriptionReviewDraftSignature = undefined
      this.lastAction = 'prescription-review-invalidated'
    },
    async runDoctorPrescriptionReview() {
      const visitCaseId = this.visitCaseId
      const patientId = this.patientId
      if (!visitCaseId || !patientId) throw new Error('missing visitCaseId or patientId')
      const capturedSignature = this.prescriptionDraftSignature
      this.loading = true
      try {
        this.prescription = undefined
        this.confirmedPrescriptionForMedicalRecord = undefined
        this.aiReview = undefined
        this.prescriptionReviewDraftSignature = undefined
        this.lastAction = 'prescription-review-started'
        const createdPrescription = await doctorJourneyApi.createPrescription({
          visitCaseId,
          registrationId: this.registrationId,
          patientId,
          departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
          diagnosisSummary: this.prescriptionDiagnosisSummary,
          templateId: this.selectedPrescriptionTemplate?.id,
          items: this.prescriptionDraftItems.length > 0 ? this.prescriptionDraftItems : [{
            drugId: 2,
            drugName: 'Ibuprofen Tablet',
            dosage: '0.2g',
            usageMethod: 'oral',
            frequency: 'three times daily',
            durationDays: 3,
            quantity: 1,
            unitPrice: 12,
            remarks: 'use when fever occurs',
          }],
        })
        const prescriptionId = getPrescriptionId(createdPrescription)
        if (!prescriptionId) throw new Error('missing prescription')
        await this.startClinicalAiStream('prescriptionReview', {
          title: '处方审核流式响应',
          scenario: 'PRESCRIPTION_REVIEW',
          businessType: 'PRESCRIPTION',
          businessId: prescriptionId,
          patientId,
          input: {
            diagnosisSummary: this.prescriptionDiagnosisSummary,
            patientContext: this.complaintForm,
            prescription: createdPrescription,
          },
        })
        if (this.aiStreams.prescriptionReview?.status === 'FAILED') {
          throw new Error(this.aiStreams.prescriptionReview.error || 'AI 流式会话失败')
        }
        const review = await doctorJourneyApi.aiReviewPrescription(prescriptionId, {
          diagnosisSummary: this.prescriptionDiagnosisSummary,
          patientContext: this.complaintForm,
        })
        this.prescription = createdPrescription
        this.aiReview = review
        this.prescriptionReviewDraftSignature = capturedSignature
        this.lastAction = 'prescription-reviewed'
      } catch (err) {
        this.prescription = undefined
        this.confirmedPrescriptionForMedicalRecord = undefined
        this.aiReview = undefined
        this.prescriptionReviewDraftSignature = undefined
        throw err
      } finally {
        this.loading = false
      }
    },
    async confirmReviewedPrescription() {
      const prescriptionId = getPrescriptionId(this.prescription)
      if (!prescriptionId) throw new Error('missing prescription')
      const aiReviewId = getAiReviewId(this.aiReview)
      if (!aiReviewId) throw new Error('missing aiReview')
      if (this.prescriptionReviewDraftSignature !== this.prescriptionDraftSignature) {
        throw new Error('prescription review expired')
      }
      this.loading = true
      try {
        this.prescription = await doctorJourneyApi.confirmPrescription(prescriptionId, aiReviewId)
        this.confirmedPrescriptionForMedicalRecord = this.prescription
        this.aiReview = undefined
        this.prescriptionReviewDraftSignature = undefined
        await this.loadDoctorPrescriptionHistory()
        this.lastAction = 'prescription-confirmed'
      } finally {
        this.loading = false
      }
    },
    async runDoctorPrescriptionRecord() {
      await this.runDoctorPrescriptionReview()
    },
    async runDoctorMedicalRecordDraft() {
      const visitCaseId = this.visitCaseId
      const patientId = this.patientId
      if (!visitCaseId || !patientId) throw new Error('missing visitCaseId or patientId')
      const confirmedPrescription = this.medicalRecordPrescription
      if (!confirmedPrescription) throw new Error('missing confirmedPrescription')
      const content = { ...this.medicalRecordContent }
      this.loading = true
      try {
        await this.startClinicalAiStream('medicalRecordDraft', {
          title: '病历草稿流式响应',
          scenario: 'MEDICAL_RECORD_DRAFT',
          businessType: 'VISIT',
          businessId: visitCaseId,
          patientId,
          input: {
            patientName: this.patientName,
            preConsultation: this.triage,
            aiSuggestion: this.aiSuggestion,
            medicalOrders: this.medicalOrders,
            medicalTechResults: this.medicalTechResults,
            prescription: confirmedPrescription,
            content,
          },
        })
        if (this.aiStreams.medicalRecordDraft?.status === 'FAILED') {
          throw new Error(this.aiStreams.medicalRecordDraft.error || 'AI 流式会话失败')
        }
        const draft = await doctorJourneyApi.generateMedicalRecordDraft({
          visitCaseId,
          patientId,
          patientName: this.patientName,
          doctorStaffId: this.registration?.doctorStaffId ?? '301',
          departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
          sourceSnapshot: JSON.stringify({
            preConsultation: this.triage,
            aiSuggestion: this.aiSuggestion,
            medicalOrders: this.medicalOrders,
            medicalTechResults: this.medicalTechResults,
            prescription: confirmedPrescription,
          }),
          content,
        })
        this.medicalRecordDraft = draft
        this.medicalRecordContent = contentFromDraft(draft)
        this.medicalRecord = undefined
        this.archive = undefined
        this.lastAction = 'medical-record-draft'
      } finally {
        this.loading = false
      }
    },
    async saveConfirmedMedicalRecord() {
      const draftId = this.medicalRecordDraftId
      if (!draftId) throw new Error('missing medicalRecordDraft')
      const visitCaseId = this.visitCaseId
      const patientId = this.patientId
      if (!visitCaseId || !patientId) throw new Error('missing visitCaseId or patientId')
      this.loading = true
      try {
        this.medicalRecord = await doctorJourneyApi.saveMedicalRecord({
          draftId,
          visitCaseId,
          patientId,
          patientName: this.patientName,
          doctorStaffId: this.registration?.doctorStaffId ?? '301',
          departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
          content: { ...this.medicalRecordContent },
        })
        this.archive = undefined
        this.lastAction = 'medical-record-saved'
      } finally {
        this.loading = false
      }
    },
    async archiveCurrentVisit() {
      const visitCaseId = this.visitCaseId
      if (!visitCaseId) throw new Error('missing visitCaseId')
      if (!this.medicalRecordId) throw new Error('missing medicalRecord')
      this.loading = true
      try {
        this.archive = await doctorJourneyApi.archiveVisit(visitCaseId)
        this.lastAction = 'visit-archived'
      } finally {
        this.loading = false
      }
    },
    async startClinicalAiStream(key: ClinicalAiStreamKey, payload: {
      title: string
      scenario: AiScenario
      businessType: string
      businessId?: string | number
      patientId?: string | number
      operatorStaffId?: string | number
      input: Record<string, unknown>
    }) {
      this.activeAiStreamKey = key
      this.aiStreams[key] = {
        title: payload.title,
        scenario: payload.scenario,
        businessType: payload.businessType,
        businessId: payload.businessId,
        status: 'STARTING',
        content: '',
      }
      try {
        const session = await aiApi.createBusinessStream({
          scenario: payload.scenario,
          businessType: payload.businessType,
          businessId: payload.businessId,
          patientId: payload.patientId,
          operatorStaffId: payload.operatorStaffId,
          input: payload.input,
          streamMode: 'MODEL',
          ragEnabled: true,
          clientRequestId: `${key}-${Date.now()}`,
        })
        this.captureClinicalAiStream(key, session)
        await this.awaitClinicalAiStreamFinal(key, session.streamSessionNo)
      } catch (err) {
        const existing = this.aiStreams[key]
        this.aiStreams[key] = {
          title: existing?.title ?? payload.title,
          scenario: existing?.scenario ?? payload.scenario,
          businessType: existing?.businessType ?? payload.businessType,
          businessId: existing?.businessId ?? payload.businessId,
          status: 'FAILED',
          content: existing?.content ?? '',
          error: err instanceof Error ? err.message : 'AI 流式会话失败',
        }
      }
    },
    async awaitClinicalAiStreamFinal(key: ClinicalAiStreamKey, sessionNo: string) {
      for (let attempt = 0; attempt < 20; attempt += 1) {
        const latest = await aiApi.streamStatus(sessionNo)
        this.captureClinicalAiStream(key, latest)
        if (latest.status === 'COMPLETED' || latest.status === 'FAILED' || latest.status === 'CANCELLED') {
          return
        }
        await waitClinicalStreamPoll()
      }
    },
    captureClinicalAiStream(key: ClinicalAiStreamKey, session: AiStreamSession) {
      const existing = this.aiStreams[key]
      this.aiStreams[key] = {
        title: existing?.title ?? session.streamSessionNo,
        scenario: existing?.scenario ?? 'MEDICAL_RECORD_DRAFT',
        businessType: existing?.businessType ?? 'VISIT',
        businessId: existing?.businessId,
        streamSessionNo: session.streamSessionNo,
        aiRecordId: session.aiRecordId,
        status: session.status,
        content: session.finalResult
          ?? session.chunks?.map((chunk) => chunk.content).join('')
          ?? existing?.content
          ?? '',
        error: session.status === 'FAILED' ? 'AI 流式会话已失败' : existing?.error,
      }
    },
  },
})
