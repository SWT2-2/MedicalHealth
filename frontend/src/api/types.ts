export type RoleCode =
  | 'PATIENT'
  | 'DOCTOR'
  | 'MEDICAL_TECH'
  | 'EXAM_DOCTOR'
  | 'LAB_DOCTOR'
  | 'TREATMENT'
  | 'PHARMACY'
  | 'CASHIER'
  | 'ADMIN'

export interface ApiResult<T> {
  code?: string
  message?: string
  data: T
  traceId?: string
  timestamp?: string
}

export interface LoginResponse {
  accessToken: string
  refreshToken?: string
  tokenType?: string
  expiresIn?: number
  activeRole: RoleCode
  roles: RoleCode[]
  accountId?: string
  displayName?: string
  username?: string
  patientId?: string | number
  staffId?: string | number
  departmentId?: string | number
  profileId?: string | number
  tenant?: string
  accountStatus?: string
  permissions?: string[]
  permissionsVersion?: number
  tokenVersion?: number
}

export interface AuthMeResponse {
  accountId: string | number
  username: string
  activeRole: RoleCode
  roles: RoleCode[]
  patientId?: string | number
  staffId?: string | number
  departmentId?: string | number
  profileId?: string | number
  tenant?: string
  accountStatus?: string
  permissionsVersion: number
  tokenVersion: number
}

export interface PermissionResponse {
  activeRole: RoleCode
  permissions: string[]
  permissionsVersion: number
}

export interface PatientLoginResponse extends LoginResponse {
  patientId: string | number
  profileStatus?: string
  profileCompletionHints?: string[]
}

export interface PatientInfoResponse {
  patientId: string | number
  patientNo?: string
  realName?: string
  phone?: string
  status?: string
  profileStatus?: string
  accountBindingStatus?: string
  profileVersion?: number
  registrationHint?: string
}

export interface WorkItem {
  id: string
  title: string
  patient?: string
  status: string
  priority?: 'low' | 'normal' | 'high'
  owner?: string
  department?: string
  amount?: number
  updatedAt: string
  summary: string
}

export interface NotificationItem {
  id: string
  title: string
  content: string
  topic: string
  read: boolean
  cursor: string
  createdAt: string
}

export interface AiStreamSession {
  aiRecordId?: string | number
  aiRecordNo?: string
  streamSessionId?: string | number
  streamSessionNo: string
  status: 'OPEN' | 'COMPLETED' | 'FAILED' | 'CANCELLED'
  sseUrl: string
  streamAccessToken: string
  finalResult?: string
  chunks?: Array<{ sequenceNo: number; content: string; finalChunk: boolean }>
}

export type AiScenario =
  | 'TRIAGE'
  | 'PRE_CONSULTATION_CHAT'
  | 'DIAGNOSTIC_ASSIST'
  | 'ORDER_SUGGESTION'
  | 'PRESCRIPTION_REVIEW'
  | 'MEDICAL_RECORD_DRAFT'
  | 'EXAMINATION_REPORT_ASSIST'
  | 'LAB_REPORT_ASSIST'
  | 'IMAGE_ANALYSIS'
  | 'SCHEDULE_SUGGESTION'

export interface AiStreamCreatePayload {
  scenario: AiScenario
  businessType?: string
  businessId?: string | number
  patientId?: string | number
  operatorStaffId?: string | number
  input: Record<string, unknown>
  streamMode?: 'MODEL' | 'MANUAL'
  ragEnabled?: boolean
  promptVersion?: string
  clientRequestId?: string
}

export interface NotificationPullResponse {
  nextCursor?: string | number
  hasMore: boolean
  notifications: NotificationItem[]
}

export type QualityFeedbackCategory = 'PRAISE' | 'SUGGESTION' | 'COMPLAINT'
export type QualityFeedbackStatus = 'SUBMITTED' | 'HANDLED'

export interface QualityFeedback {
  id: string
  feedbackNo: string
  patientId?: string | number
  patientName?: string
  registrationId?: string | number
  visitCaseId?: string | number
  medicalRecordId?: string | number
  departmentName?: string
  doctorName?: string
  rating: number
  serviceRating: number
  diagnosisRating: number
  medicationRating: number
  waitingRating: number
  category: QualityFeedbackCategory
  content: string
  contactAllowed: boolean
  status: QualityFeedbackStatus
  submittedAt: string
  handledAt?: string
  handler?: string
  response?: string
}

export interface PatientRegisterResponse {
  patientId: string | number
  patientNo?: string
  profileStatus?: string
  accountBindingStatus?: string
  bindingFailureReason?: string
}

export interface PreConsultationSession {
  sessionId: string | number
  sessionNo?: string
  patientId?: string | number
  status?: string
  chiefComplaint?: string
  symptomDescription?: string
  conversationSummary?: string
  promptVersion?: string
  aiCallStatus?: string
  aiRecordId?: string | number
  ragHitSummary?: string
  registrationId?: string | number
  visitCaseId?: string | number
  triageResult?: TriageResult
}

export interface RecommendedDoctor {
  doctorProfileId: string | number
  staffId?: string | number
  doctorName: string
  title?: string
  specialty?: string
  registrationFee?: number
  canRegister?: boolean
}

export interface DoctorSummary {
  doctorId?: string | number
  doctorProfileId?: string | number
  staffId?: string | number
  staffNo?: string
  doctorName: string
  departmentId?: string | number
  departmentName?: string
  title?: string
  specialty?: string
  registrationFee?: number
  consultationCapacity?: number
  canRegister?: boolean
  status?: string
  availableSchedules?: ScheduleSnapshot[]
}

export interface TriageResult {
  sessionId?: string | number
  departmentId?: string | number
  departmentName?: string
  recommendedDoctors?: RecommendedDoctor[]
  reason?: string
  urgency?: string
  suggestedVisitType?: string
  summary?: string
  aiRecordId?: string | number
  aiCallStatus?: string
  promptVersion?: string
  ragHitSummary?: string
}

export interface ScheduleSnapshot {
  scheduleId: string | number
  doctorProfileId: string | number
  staffId?: string | number
  doctorName?: string
  departmentId?: string | number
  departmentName?: string
  scheduleDate?: string
  appointmentDate?: string
  timeSlot?: string
  remainingQuota?: number
  registrationFee?: number
  status?: string
}

export interface RegistrationRecord {
  id: string | number
  registrationNo?: string
  patientId?: string | number
  preConsultationSessionId?: string | number
  scheduleId?: string | number
  departmentId?: string | number
  departmentName?: string
  doctorProfileId?: string | number
  doctorStaffId?: string | number
  doctorName?: string
  appointmentDate?: string
  timeSlot?: string
  registrationFee?: number
  status?: string
  paymentStatus?: string
  chargeBillId?: string | number
  queueTicketId?: string | number
}

export interface QueueTicket {
  id: string | number
  registrationId?: string | number
  patientId?: string | number
  departmentId?: string | number
  doctorProfileId?: string | number
  appointmentDate?: string
  queueNo?: number
  status?: string
}

export interface VisitOverview {
  visitCaseId?: string | number
  id?: string | number
  registrationId?: string | number
  patientId?: string | number
  patientName?: string
  queueTicketId?: string | number
  status?: string
  chiefComplaint?: string
  triageSummary?: string
  updatedAt?: string
}

export interface VisitCase {
  id: string | number
  registrationId?: string | number
  patientId?: string | number
  patientName?: string
  status?: string
  chiefComplaint?: string
  initialConsultation?: Record<string, unknown>
  diagnoses?: Array<Record<string, unknown>>
}

export interface AiSuggestionDraft {
  aiSuggestionId?: string | number
  id?: string | number
  aiRecordId?: string | number
  aiRecordNo?: string
  visitCaseId?: string | number
  suggestionType?: string
  contentJson?: string
  source?: string
  status?: string
  diagnosisSuggestions?: string[]
  examinationSuggestions?: string[]
  treatmentSuggestions?: string[]
  prescriptionSuggestions?: string[]
  summary?: string
}

export interface MedicalOrder {
  id?: string | number
  medicalOrderId?: string | number
  visitCaseId?: string | number
  orderType?: string
  itemId?: string | number
  itemName?: string
  quantity?: number
  instructions?: string
  status?: string
  chargeBillId?: string | number
}

export interface Prescription {
  id: string | number
  prescriptionId?: string | number
  prescriptionNo?: string
  visitCaseId?: string | number
  patientId?: string | number
  patientName?: string
  status?: string
  confirmedAiReviewId?: string | number
  aiReviewId?: string | number
  chargeBillId?: string | number
  templateId?: string | number
  templateName?: string
  diagnosisSummary?: string
  items?: PrescriptionItem[]
  aiReview?: AiReviewResult
}

export interface PrescriptionItem {
  id?: string | number
  drugId?: string | number
  drugName: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  durationDays?: number
  quantity?: number
  unitPrice?: number
  remarks?: string
}

export interface AiReviewResult {
  id?: string | number
  aiReviewId?: string | number
  aiRecordId?: string | number
  riskLevel?: string
  status?: string
  reviewStatus?: string
  medicationSuggestions?: string
  interactionWarnings?: string
  rawResult?: string
}

export interface MedicalRecordItem {
  id?: string | number
  recordId?: string | number
  draftId?: string | number
  visitCaseId?: string | number
  patientId?: string | number
  patientName?: string
  status?: string
  archiveStatus?: string
  chiefComplaint?: string
  presentIllness?: string
  pastHistory?: string
  physicalExam?: string
  auxiliaryExamSummary?: string
  treatmentSummary?: string
  diagnosis?: string
  treatmentAdvice?: string
  sourceSnapshot?: string
  content?: Record<string, unknown>
}

export interface PrescriptionTemplateSummary {
  id: string | number
  templateCode?: string
  name?: string
  scope?: string
  departmentId?: string | number
  doctorProfileId?: string | number
  status?: string
  version?: number
}

export interface PrescriptionTemplateDetail extends PrescriptionTemplateSummary {
  description?: string
  items?: Array<{
    id?: string | number
    medicineId?: string | number
    medicineCode?: string
    medicineName?: string
    specification?: string
    dosageForm?: string
    unitPrice?: number
    quantity?: number
    unit?: string
    dosage?: string
    frequency?: string
    usageMethod?: string
    days?: number
    sortOrder?: number
  }>
}

export interface ArchiveResult {
  archiveId?: string | number
  visitCaseId?: string | number
  status?: string
  archiveStatus?: string
}

export interface MedicalTechTask {
  id: string | number
  taskNo?: string
  taskType?: 'EXAMINATION' | 'LAB_TEST' | string
  status?: string
  medicalOrderId?: string | number
  visitCaseId?: string | number
  registrationId?: string | number
  patientId?: string | number
  chargeBillId?: string | number
  paymentRecordId?: string | number
  itemId?: string | number
  itemName?: string
  sampleCollectedAt?: string
  acceptedAt?: string
  startedAt?: string
  completedAt?: string
  executionSummary?: string
  finalResult?: FinalResult
}

export interface AiPreliminaryReport {
  id: string | number
  taskId?: string | number
  reportContent?: string
  source?: string
  aiRecordId?: string | number
  aiRecordNo?: string
  aiScenario?: string
  structuredResultJson?: string
  status?: string
  reviewComment?: string
}

export interface ImageAiAnalysis {
  id: string | number
  taskId?: string | number
  imageId?: string
  findingText?: string
  riskLevel?: string
  confidence?: string
  overlayJson?: string
  source?: string
  reviewStatus?: string
  aiRecordId?: string | number
  aiRecordNo?: string
  structuredResultJson?: string
  reviewComment?: string
}

export interface FinalResult {
  id: string | number
  taskId?: string | number
  resultContent?: string
  conclusion?: string
  confirmedByStaffId?: string | number
  confirmedAt?: string
}

export interface TreatmentTask {
  id: string | number
  taskNo?: string
  taskType?: 'TREATMENT' | string
  status?: string
  medicalOrderId?: string | number
  visitCaseId?: string | number
  registrationId?: string | number
  patientId?: string | number
  chargeBillId?: string | number
  paymentRecordId?: string | number
  itemId?: string | number
  itemName?: string
  acceptedAt?: string
  startedAt?: string
  completedAt?: string
  executionSummary?: string
  version?: number
}

export interface TreatmentExecutionRecord {
  id: string | number
  taskId?: string | number
  executionContent?: string
  materialsUsed?: string
  operatorStaffId?: string | number
  recordStatus?: string
  correctedByRecordId?: string | number
  correctionReason?: string
  recordedAt?: string
  version?: number
}

export interface TreatmentManualReview {
  id: string | number
  taskId?: string | number
  resolution?: string
  reason?: string
  financialReference?: string
  allowArchive?: boolean
  resolvedByStaffId?: string | number
  resolvedAt?: string
  version?: number
}

export interface DispenseItem {
  id?: string | number
  drugId?: string | number
  drugName: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  durationDays?: number
  quantity?: number
  unitPrice?: number
  amount?: number
  remarks?: string
}

export interface DispenseOrder {
  id: string | number
  dispenseNo?: string
  status?: string
  returnStatus?: string
  prescriptionId?: string | number
  prescriptionNo?: string
  medicalOrderId?: string | number
  visitCaseId?: string | number
  registrationId?: string | number
  patientId?: string | number
  doctorStaffId?: string | number
  departmentId?: string | number
  chargeBillId?: string | number
  paymentRecordId?: string | number
  paidAmount?: number
  paidAt?: string
  preparedByStaffId?: string | number
  preparedAt?: string
  dispensedByStaffId?: string | number
  dispensedAt?: string
  remarks?: string
  items?: DispenseItem[]
}

export interface PharmacyReturn {
  id: string | number
  returnNo?: string
  dispenseOrderId?: string | number
  prescriptionId?: string | number
  patientId?: string | number
  chargeBillId?: string | number
  paymentRecordId?: string | number
  refundRecordId?: string | number
  reason?: string
  status?: string
  requestedAt?: string
  completedAt?: string
}

export interface ChargeBill {
  id: string | number
  billNo?: string
  businessType?: string
  businessId?: string | number
  patientId?: string | number
  totalAmount?: number
  paidAmount?: number
  status?: string
  paidAt?: string
}

export interface PaymentRecord {
  paymentRecordId?: string | number
  paymentNo?: string
  chargeBillId?: string | number
  amount?: number
  status?: string
  paidAt?: string
}

export interface RefundRecord {
  id: string | number
  refundNo?: string
  chargeBillId?: string | number
  paymentRecordId?: string | number
  businessType?: string
  businessId?: string | number
  patientId?: string | number
  amount?: number
  status?: string
  reason?: string
  rejectReason?: string
  manualCloseReason?: string
  allowArchive?: boolean
}

export interface InvoiceRecord {
  id: string | number
  invoiceNo?: string
  chargeBillId?: string | number
  status?: string
  issuedAt?: string
  printedCount?: number
  lastPrintedAt?: string
  invoiceAmount?: number
}

export interface SettlementRecord {
  id: string | number
  settlementDate?: string
  totalPaidAmount?: number
  totalRefundedAmount?: number
  totalInvoiceAmount?: number
  adjustmentAmount?: number
  paymentCount?: number
  refundCount?: number
  invoiceCount?: number
  status?: string
  adjustmentReason?: string
  exportFormat?: string
  exportCount?: number
}
