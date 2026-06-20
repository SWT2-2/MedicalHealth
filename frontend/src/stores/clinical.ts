import { defineStore } from 'pinia'
import { authApi, doctorJourneyApi, patientJourneyApi } from '@/api/modules'
import type {
  AiReviewResult,
  AiSuggestionDraft,
  ArchiveResult,
  MedicalOrder,
  MedicalRecordItem,
  PatientInfoResponse,
  PatientRegisterResponse,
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
  patientProfile?: PatientInfoResponse
  patientRegistration?: PatientRegisterResponse
  preConsultation?: PreConsultationSession
  triage?: TriageResult
  schedules: ScheduleSnapshot[]
  registration?: RegistrationRecord
  registrations: RegistrationRecord[]
  queueTicket?: QueueTicket
  queue: QueueTicket[]
  visitOverviews: VisitOverview[]
  visitCase?: VisitCase
  aiSuggestion?: AiSuggestionDraft
  medicalOrders: MedicalOrder[]
  prescription?: Prescription
  aiReview?: AiReviewResult
  medicalRecordDraft?: MedicalRecordItem
  medicalRecord?: MedicalRecordItem
  archive?: ArchiveResult
  patientPrescriptions: Prescription[]
  patientMedicalRecords: MedicalRecordItem[]
  lastAction?: string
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

function firstId<T extends { id?: string | number; visitCaseId?: string | number }>(item?: T) {
  return item?.id ?? item?.visitCaseId
}

export const useClinicalStore = defineStore('clinical', {
  state: (): ClinicalState => ({
    loading: false,
    schedules: [],
    registrations: [],
    queue: [],
    visitOverviews: [],
    medicalOrders: [],
    patientPrescriptions: [],
    patientMedicalRecords: [],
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
    prescriptionId: (state) => state.prescription?.prescriptionId ?? state.prescription?.id,
    prescriptionBillId: (state) => state.prescription?.chargeBillId,
    medicalRecordId: (state) => state.medicalRecord?.recordId ?? state.medicalRecord?.id,
    archiveStatus: (state) => state.archive?.archiveStatus ?? state.archive?.status,
  },
  actions: {
    async runPatientIntake() {
      this.loading = true
      try {
        this.patientRegistration = await patientJourneyApi.register({
          ...defaultPatient,
          idDocumentNo: `ID${Date.now()}`,
        })
        await authApi.login({
          username: defaultPatient.phone,
          password: 'password',
          loginType: 'PATIENT',
          activeRole: 'PATIENT',
        })
        this.patientProfile = await patientJourneyApi.info()
        this.preConsultation = await patientJourneyApi.createPreConsultation(defaultComplaint)
        await patientJourneyApi.appendPreConsultationMessage(
          this.preConsultation.sessionId,
          '体温 37.8C，咽痛，无胸痛，想尽快确认是否需要检查。',
        )
        this.triage = await patientJourneyApi.triage(this.preConsultation.sessionId)
        this.lastAction = 'patient-intake'
      } finally {
        this.loading = false
      }
    },
    async runRegistrationPayment() {
      this.loading = true
      try {
        const doctorProfileId = this.triage?.recommendedDoctors?.[0]?.doctorProfileId
        this.schedules = await patientJourneyApi.listSchedules(doctorProfileId)
        const schedule = this.schedules[0]
        this.registration = await patientJourneyApi.createRegistration({
          preConsultationSessionId: this.preConsultationSessionId,
          scheduleId: schedule.scheduleId,
          departmentId: schedule.departmentId ?? this.triage?.departmentId,
          departmentName: schedule.departmentName ?? this.triage?.departmentName,
          doctorProfileId: schedule.doctorProfileId,
          doctorStaffId: schedule.staffId,
          doctorName: schedule.doctorName ?? this.triage?.recommendedDoctors?.[0]?.doctorName,
          doctorTitle: this.triage?.recommendedDoctors?.[0]?.title ?? '主任医师',
          appointmentDate: schedule.scheduleDate ?? schedule.appointmentDate,
          timeSlot: schedule.timeSlot,
          registrationFee: schedule.registrationFee ?? this.triage?.recommendedDoctors?.[0]?.registrationFee ?? 0,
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
        this.patientPrescriptions = await patientJourneyApi.listPrescriptions()
        this.patientMedicalRecords = await patientJourneyApi.listMedicalRecords()
        this.lastAction = 'patient-follow-up'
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
          chiefComplaint: defaultComplaint.chiefComplaint,
          presentIllness: defaultComplaint.symptomDescription,
          physicalExam: '咽部充血，肺部听诊未闻及明显湿啰音',
        })
        await doctorJourneyApi.saveDiagnosis(visitCaseId, {
          diagnosisCode: 'J06.900',
          diagnosisName: '急性上呼吸道感染',
          primaryDiagnosis: true,
        })
        this.aiSuggestion = await doctorJourneyApi.createAiSuggestion(visitCaseId, {
          chiefComplaint: defaultComplaint.chiefComplaint,
          triageSummary: this.triage?.summary,
          diagnosis: '急性上呼吸道感染',
        })
        const examination = await doctorJourneyApi.confirmMedicalOrder(visitCaseId, {
          orderType: 'EXAMINATION',
          itemId: 1,
          itemName: 'Chest CT',
          quantity: 1,
          instructions: 'rule out lung infection',
        })
        this.medicalOrders = [examination]
        if (examination.chargeBillId) {
          await patientJourneyApi.payChargeBill(examination.chargeBillId)
        }
        this.lastAction = 'doctor-clinical-plan'
      } finally {
        this.loading = false
      }
    },
    async runDoctorPrescriptionRecord() {
      const visitCaseId = this.visitCaseId
      const patientId = this.patientId
      if (!visitCaseId || !patientId) throw new Error('missing visitCaseId or patientId')
      this.loading = true
      try {
        this.prescription = await doctorJourneyApi.createPrescription({
          visitCaseId,
          registrationId: this.registrationId,
          patientId,
          departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
          diagnosisSummary: '急性上呼吸道感染',
          items: [{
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
        this.aiReview = await doctorJourneyApi.aiReviewPrescription(this.prescription.id, {
          riskLevel: 'LOW',
          medicationSuggestions: '按说明服用',
          interactionWarnings: '未见明显相互作用',
          rawResult: 'frontend doctor page review',
        })
        this.prescription = await doctorJourneyApi.confirmPrescription(this.prescription.id, this.aiReview.aiReviewId)
        if (this.prescription.chargeBillId) {
          await patientJourneyApi.payChargeBill(this.prescription.chargeBillId)
        }
        const content = {
          chiefComplaint: defaultComplaint.chiefComplaint,
          presentIllness: defaultComplaint.symptomDescription,
          diagnosis: '急性上呼吸道感染',
          treatmentAdvice: '对症治疗，必要时复诊',
        }
        this.medicalRecordDraft = await doctorJourneyApi.generateMedicalRecordDraft({
          visitCaseId,
          patientId,
          doctorStaffId: this.registration?.doctorStaffId ?? '301',
          departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
          ragHit: true,
          aiDegraded: true,
          content,
        })
        this.medicalRecord = await doctorJourneyApi.saveMedicalRecord({
          draftId: this.medicalRecordDraft.draftId,
          visitCaseId,
          patientId,
          doctorStaffId: this.registration?.doctorStaffId ?? '301',
          departmentId: this.registration?.departmentId ?? this.triage?.departmentId,
          content,
        })
        this.archive = await doctorJourneyApi.archiveVisit(visitCaseId)
        this.lastAction = 'doctor-prescription-record'
      } finally {
        this.loading = false
      }
    },
  },
})
