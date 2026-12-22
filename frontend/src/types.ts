import type { Component } from 'vue'

export type Role =
  | 'PATIENT'
  | 'DOCTOR'
  | 'MEDICAL_TECH'
  | 'EXAM_DOCTOR'
  | 'LAB_DOCTOR'
  | 'TREATMENT'
  | 'PHARMACY'
  | 'CASHIER'
  | 'ADMIN'

export type RoleCode = Role | 'ROOT'

export type PageKind =
  | 'patient-portal'
  | 'cashier-registration'
  | 'cashier-billing'
  | 'doctor-queue'
  | 'doctor-record'
  | 'doctor-order'
  | 'doctor-results'
  | 'doctor-prescription'
  | 'tech-workspace'
  | 'pharmacy-workspace'
  | 'treatment-workspace'
  | 'catalog-workspace'
  | 'ai-workspace'
  | 'ops-workspace'
  | 'ai-ops-dashboard'
  | 'hospital-twin-dashboard'

export interface RoleOption {
  code: RoleCode
  label: string
  username: string
  password: string
}

export interface MenuItemConfig {
  key: string
  title: string
  path: string
  role: RoleCode
  permission?: string
  group: string
  icon: Component
  kind: PageKind
  serviceMode?: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT' | 'PHARMACY' | 'CATALOG' | 'AI' | 'OPS'
    | 'CATALOG_MASTER' | 'CATALOG_DOCTORS' | 'CATALOG_ACCESS' | 'CATALOG_TEMPLATES'
    | 'AI_KNOWLEDGE' | 'AI_PROMPTS' | 'AI_SCHEDULING'
  orderType?: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT'
}

export interface ApiResult<T> {
  code: string
  message?: string
  data: T
}

export type NotificationSeverity = 'INFO' | 'SUCCESS' | 'WARNING' | 'ERROR' | 'CRITICAL'

export type NotificationStatus = 'UNREAD' | 'READ'

export interface NotificationPullResponse {
  nextCursor: number
  hasMore: boolean
  notifications: NotificationItem[]
}

export interface PageResult<T> {
  items: T[]
  total?: number
  page?: number
  size?: number
}

export interface TenantInfo {
  id: string
  name: string
}

export interface DepartmentInfo {
  id: string
  name: string
}

export interface PatientDraft {
  patientId?: number
  realName: string
  phone: string
  gender: 'MALE' | 'FEMALE'
  birthDate: string
  age: number
  idDocumentType: 'ID_CARD' | 'PASSPORT' | 'OTHER'
  idDocumentNo: string
  address: string
  recordNo: string
  emergencyContactName?: string
  emergencyContactPhone?: string
}

export interface PatientMaskedProfile {
  patientId: number
  patientNo?: string
  maskedName?: string
  maskedPhone?: string
  maskedIdDocumentNo?: string
  idDocumentType?: 'ID_CARD' | 'PASSPORT' | 'OTHER' | string
}

export interface CaptchaChallenge {
  captchaId: string
  imageDataUri: string
  expiresInSeconds: number
}

export interface IdDocumentOption {
  label: string
  value: 'ID_CARD' | 'PASSPORT' | 'OTHER'
  disabled?: boolean
}

export interface LoginResponse {
  accessToken: string
  refreshToken?: string
  tokenType?: string
  expiresIn?: number
  accountId?: number
  username?: string
  activeRole?: RoleCode
  roles?: RoleCode[]
  patientId?: number
  staffId?: number
  departmentId?: number
  profileId?: number
}

export interface AuthUser {
  id: string
  account: string
  name: string
  phone?: string
  avatar?: string
  patientId?: string
  staffId?: string
  departmentId?: string
  profileId?: string
}

export interface LoginCredentials {
  loginType: 'STAFF' | 'PATIENT'
  account: string
  password: string
  captcha: string
  captchaId?: string
  remember: boolean
  tenantId: string
}

export interface AuthSession {
  accessToken: string
  refreshToken?: string
  user: AuthUser
  roles: Role[]
  permissions: string[]
  department?: DepartmentInfo | null
  tenant?: TenantInfo | null
}

export interface ApiErrorState {
  status?: number
  code?: string
  message: string
}

export interface FlowStep {
  key: string
  label: string
  status: 'wait' | 'process' | 'finish' | 'warning'
}

export interface PatientProfile {
  id: string
  name: string
  gender: string
  age: number
  phone: string
  allergy: string
}

export interface TriageResult {
  recordId: string
  sessionId: string
  departmentId: string
  department: string
  urgency: '' | 'LOW' | 'MEDIUM' | 'HIGH'
  reason: string
  recommendedDoctor: string
  recommendedDoctors: string[]
  ragHits: string[]
  aiStatus: string
}

export interface QueueTicket {
  id: string | number
  no?: string
  ticketNo?: string
  queueNo?: number
  registrationId?: number
  registrationNo?: string
  patientId?: number
  patient?: string
  patientName?: string
  departmentId?: number
  department?: string
  departmentName?: string
  doctorProfileId?: number
  doctorStaffId?: number
  doctorName?: string
  doctorTitle?: string
  appointmentDate?: string
  timeSlot?: string
  registrationFee?: number
  paymentStatus?: string
  status: string
  eta?: string
}

export interface MedicalOrder {
  id: string
  type: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT' | 'PRESCRIPTION'
  name?: string
  itemName?: string
  payment: 'UNPAID' | 'PAID'
  status: string
}

export interface PrescriptionItem {
  name: string
  dose: string
  frequency: string
  days: number
}

export interface NotificationItem {
  notificationId: number
  id?: string
  cursor?: number
  type?: string
  title: string
  content: string
  role?: string
  time?: string
  unread?: boolean
  severity: NotificationSeverity | 'info' | 'success' | 'warning' | 'danger' | string
  status: NotificationStatus | string
  businessType?: string
  businessId?: string
  primaryTopic?: string
  topics?: string[]
  readAt?: string
  createdAt?: string
  version?: number
}

export interface AiRecordItem {
  id: string
  scene: string
  businessObjectType: string
  businessObjectId: string
  promptVersion: string
  mode: string
  status: string
  ragHit: boolean
  completedAt: string
  streamSessionNo?: string
}

export interface PromptTemplateItem {
  id: string
  scenario: string
  templateVersion: string
  title: string
  active: boolean
  status: string
  activeVersion: string
  latestVersion: string
  owner: string
  updatedAt: string
  versionNote: string
}

export type CatalogStatus = 'ENABLED' | 'DISABLED'
export type StaffRoleCode = 'DOCTOR' | 'NURSE' | 'CASHIER' | 'PHARMACIST' | 'MEDICAL_TECHNICIAN' | 'TREATMENT_OPERATOR' | 'ADMIN'
export type StaffStatus = 'ACTIVE' | 'INACTIVE'

export interface DepartmentCatalogItem {
  id: number
  code: string
  name: string
  departmentType: string
  location?: string
  triageEnabled?: boolean
  triageKeywords?: string
  description?: string
  sortOrder?: number
  status: CatalogStatus
  version?: number
}

export interface StaffCatalogItem {
  id: number
  staffNo: string
  name: string
  staffRole: StaffRoleCode
  departmentId: number
  departmentName?: string
  title?: string
  phone?: string
  status: StaffStatus
  authAccountId?: number
  accountBindingStatus?: string
  bindingFailureReason?: string
  tenant?: string
  version?: number
  doctorProfileId?: number | null
}

export interface DoctorCatalogItem {
  doctorProfileId: number
  staffId: number
  staffNo: string
  doctorName: string
  departmentId: number
  departmentName?: string
  title?: string
  specialty?: string
  registrationFee?: number
  consultationCapacity?: number
  canRegister?: boolean
  status: StaffStatus
  availableSchedules?: ScheduleItem[]
}

export interface MedicineCatalogItem {
  id: number
  medicineCode: string
  genericName: string
  tradeName?: string
  specification?: string
  dosageForm?: string
  unit?: string
  price?: number
  stockUnit?: string
  status: CatalogStatus
  version?: number
}

export interface MedicalCatalogItem {
  id: number
  itemCode: string
  name: string
  itemType: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT'
  price?: number
  executionDepartmentId?: number
  executionDepartmentName?: string
  sampleRequirement?: string
  bodyPart?: string
  treatmentInstruction?: string
  status: CatalogStatus
  version?: number
}

export interface PrescriptionTemplateCatalogItem {
  id: number
  templateCode: string
  name: string
  scope: 'PUBLIC' | 'DEPARTMENT' | 'DOCTOR'
  departmentId?: number
  doctorProfileId?: number
  description?: string
  status: CatalogStatus
  version?: number
  items?: PrescriptionTemplateDrugItem[]
}

export interface PrescriptionTemplateDrugItem {
  id?: number
  medicineId?: number
  medicineCode?: string
  medicineName: string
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
}

export interface AuthRoleDefinition {
  roleCode: string
  roleName: string
  description?: string
  roleType?: string
  enabled: boolean
  permissions: string[]
}

export interface AuthPermissionDefinition {
  permissionCode: string
  permissionName: string
  description?: string
  permissionType?: string
  parentCode?: string
  sortOrder?: number
  enabled: boolean
}

export interface KnowledgeDocumentItem {
  id: number
  documentNo: string
  title: string
  scenario?: string
  sourceType?: string
  sourceKey?: string
  versionLabel?: string
  knowledgeVersion: number
  keywords?: string[]
  enabled: boolean
  chunkCount: number
}

export interface KnowledgeChunkItem {
  id: number
  chunkNo: string
  documentId: number
  sequenceNo: number
  scenario?: string
  content: string
  keywordText?: string
  indexVersion?: string
  enabled: boolean
}

export interface EmbeddingJobItem {
  id: number
  jobNo: string
  documentId: number
  status: string
  chunkCount: number
  indexVersion?: string
  failureReason?: string
}

export interface VectorIndexItem {
  id: number
  indexNo: string
  indexVersion: string
  provider?: string
  status: string
  chunkCount: number
  active: boolean
  enabled: boolean
  description?: string
}

export interface RagQueryResult {
  scenario?: string
  keyword: string
  hit: boolean
  warnings: string[]
  hits: Array<{
    chunkId: number
    chunkNo: string
    documentId: number
    documentNo: string
    documentTitle: string
    content: string
    score: number
    indexVersion?: string
  }>
  metadata?: Record<string, unknown>
}

export interface PromptTemplateVersionItem {
  id: number
  version: string
  status: string
  title: string
  variables?: string[]
  outputSchema?: Record<string, unknown>
  safetyRules?: string[]
  content: string
  versionNote?: string
  validationReport?: Record<string, unknown>
  publishedBy?: string
  publishedAt?: string
  disabledAt?: string
  rollbackFrom?: string
}

export interface ScheduleSuggestionDraft {
  id: number
  draftNo: string
  departmentId?: number
  departmentName?: string
  startDate: string
  endDate: string
  status: string
  aiRecordId?: number
  constraintsJson?: string
  createdByStaffId?: number
  appliedByStaffId?: number
  appliedAt?: string
  items: ScheduleSuggestionItem[]
}

export interface ScheduleSuggestionItem {
  id: number
  doctorProfileId: number
  staffId: number
  doctorName: string
  departmentId: number
  departmentName: string
  scheduleDate: string
  timeSlot: string
  totalQuota: number
  registrationFee: number
  appliedScheduleId?: number
  itemStatus: string
  conflictReason?: string
  aiReason?: string
}

export interface OpsEventRow {
  id?: number
  eventId?: string
  eventType?: string
  aggregateType?: string
  aggregateId?: string | number
  status?: string
  retryCount?: number
  attemptCount?: number
  lastError?: string
  updatedAt?: string
  createdAt?: string
  payloadJson?: unknown
  headersJson?: unknown
  subscriberService?: string
  handlerName?: string
  deliveryStatus?: string
  sourceService?: string
  serviceName?: string
  stream?: string
}

export interface AiStreamFragment {
  sequenceNo: number
  eventType: string
  content: string
  finalChunk: boolean
  checksum?: string
}

export interface OpsServiceEventResult {
  serviceName: string
  stream: string
  status: 'OK' | 'DEGRADED' | 'DISABLED'
  message: string
  data?: unknown
}

export interface OpsAggregate {
  stream: string
  degraded: boolean
  services: OpsServiceEventResult[]
}

export interface ScheduleItem {
  scheduleId: number
  departmentId: number
  departmentName: string
  doctorProfileId: number
  staffId?: number
  doctorStaffId?: number
  doctorName: string
  doctorTitle?: string
  scheduleDate: string
  timeSlot: string
  totalQuota?: number
  registrationFee: number
  remainingQuota: number
  status: string
  version?: number
  recommendationReason?: string
}

export interface RegistrationRecord {
  id: number
  registrationNo: string
  patientId: number
  preConsultationSessionId?: number
  scheduleId: number
  departmentId: number
  departmentName: string
  doctorProfileId: number
  doctorStaffId: number
  doctorName: string
  doctorTitle: string
  appointmentDate: string
  timeSlot: string
  registrationFee: number
  status: string
  paymentStatus: string
  chargeBillId?: number
  queueTicketId?: number
  compensationStatus?: string
  compensationAction?: string
  compensationRetryCount?: number
}

export interface VisitCase {
  id: number
  visitNo: string
  registrationId: number
  patientId: number
  patientName?: string
  departmentId: number
  departmentName: string
  doctorProfileId: number
  doctorStaffId: number
  doctorName: string
  appointmentDate: string
  chargeBillId?: number
  status: string
}

export interface PatientSummaryResponse {
  patientId: number
  patientName?: string
  preConsultationSessionId?: number
  preConsultationChiefComplaint?: string
  preConsultationSymptomDescription?: string
  preConsultationMedicalHistory?: string
  preConsultationSummary?: string
  preConsultationTriageSummary?: string
  preConsultationRagHitSummary?: string
  preConsultationUrgency?: string
  preConsultationUpdatedAt?: string
}

export interface InitialConsultationResponse {
  id: number
  visitCaseId: number
  chiefComplaint: string
  presentIllness?: string
  physicalExam?: string
  version?: number
}

export interface DiagnosisResponse {
  id: number
  visitCaseId: number
  diagnosisCode?: string
  diagnosisName: string
  primaryDiagnosis: boolean
  doctorStaffId?: number
  version?: number
}

export interface AiSuggestionDraftResponse {
  id: number
  visitCaseId: number
  suggestionType: 'DIAGNOSIS' | 'MEDICAL_ORDER'
  contentJson: string
  source?: string
  status: string
  version?: number
}

export interface MedicalOrderResponse {
  id: number
  visitCaseId: number
  orderType: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT' | 'PRESCRIPTION'
  itemId?: number
  itemName: string
  quantity: number
  instructions?: string
  confirmedByStaffId?: number
  chargeBillId?: number
  version?: number
}

export interface MedicalRecordHomeStatus {
  hasInitialConsultation: boolean
  hasDiagnosis: boolean
  hasMedicalOrder: boolean
  archived: boolean
  registrationFeeLinked: boolean
  orderChargeLinked: boolean
  registrationChargeBillId?: number
  pendingChargeLinkCount: number
}

export interface MedicalRecordHome {
  visitCase: VisitCase
  patientSummary: PatientSummaryResponse
  initialConsultation?: InitialConsultationResponse | null
  diagnoses: DiagnosisResponse[]
  medicalOrders: MedicalOrderResponse[]
  aiSuggestions: AiSuggestionDraftResponse[]
  workflowStatus: MedicalRecordHomeStatus
}

export interface MedicalItem {
  id: number
  code?: string
  itemCode?: string
  name: string
  itemType: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT'
  specification?: string
  price?: number
  executionDepartmentId?: number
  executionDepartmentName?: string
  sampleRequirement?: string
  bodyPart?: string
  treatmentInstruction?: string
  status?: string
}

export interface MedicineItem {
  id: number
  medicineCode?: string
  genericName: string
  tradeName?: string
  specification?: string
  dosageForm?: string
  unit?: string
  price: number
  stockUnit?: string
  status?: string
}

export interface MedicalOrderDraft {
  itemId?: number
  itemName: string
  quantity: number
  instructions?: string
}

export interface PrescriptionItemDraft {
  drugId?: number
  drugName: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  durationDays?: number
  quantity: number
  unitPrice: number
  remarks?: string
}

export interface ChargeBill {
  id: number
  billNo?: string
  patientId?: number
  businessType: string
  businessId?: number
  amount?: number
  totalAmount?: number
  paidAmount?: number
  refundedAmount?: number
  status: string
  paidAt?: string
  createdAt?: string
  medicalOrderId?: number
  visitCaseId?: number
  registrationId?: number
  itemId?: number
  itemName?: string
  doctorStaffId?: number
  doctorProfileId?: number
  departmentId?: number
  departmentName?: string
}

export interface RefundRecord {
  id: number
  refundNo: string
  chargeBillId: number
  paymentRecordId?: number
  businessType: string
  businessId?: number
  patientId?: number
  amount: number
  status: string
  reason?: string
  rejectReason?: string
  manualCloseReason?: string
  allowArchive?: boolean
  appliedAt?: string
  processedAt?: string
  closedAt?: string
}

export interface PaymentRecord {
  paymentRecordId: number
  paymentNo: string
  chargeBillId: number
  amount: number
  status: string
  paidAt?: string
}

export interface InvoiceRecord {
  id: number
  invoiceNo: string
  chargeBillId: number
  status: string
  issuedAt?: string
  printedCount: number
  lastPrintedAt?: string
  invoiceAmount: number
}

export interface SettlementRecord {
  id: number
  settlementDate: string
  totalPaidAmount: number
  totalRefundedAmount: number
  totalManualClosedRefundAmount?: number
  totalInvoiceAmount: number
  adjustmentAmount?: number
  paymentCount: number
  refundCount: number
  manualClosedRefundCount?: number
  invoiceCount: number
  status: string
  confirmedAt?: string
  confirmedBy?: string
  adjustmentConfirmedAt?: string
  adjustmentConfirmedBy?: string
  adjustmentReason?: string
  exportedAt?: string
  exportedBy?: string
  exportFormat?: string
  exportCount?: number
}

export interface MedicalTask {
  id: number
  visitCaseId: number
  patientId?: number
  patientName?: string
  doctorStaffId?: number
  doctorProfileId?: number
  departmentId?: number
  departmentName?: string
  itemName: string
  taskType?: 'EXAMINATION' | 'LAB_TEST'
  status: string
  executionSummary?: string
  taskNo?: string
  sampleCollectedAt?: string
  acceptedAt?: string
  startedAt?: string
  completedAt?: string
  createdAt?: string
  updatedAt?: string
  finalResult?: {
    id: number
    resultContent: string
    conclusion: string
    confirmedAt?: string
  }
}

export interface VisitOverview {
  visitCaseId: number
  visitNo: string
  registrationId: number
  patientId: number
  patientName?: string
  departmentId: number
  departmentName: string
  doctorProfileId: number
  doctorName: string
  appointmentDate: string
  status: string
  hasInitialConsultation: boolean
  diagnosisCount: number
  orderCount: number
}

export interface TreatmentTask {
  id: number
  visitCaseId: number
  patientId?: number
  patientName?: string
  itemName: string
  taskType?: string
  status: string
  executionSummary?: string
}

export interface PrescriptionRecord {
  id: number
  prescriptionNo?: string
  medicalOrderId?: number
  visitCaseId: number
  registrationId?: number
  patientId: number
  doctorStaffId?: number
  departmentId?: number
  diagnosisSummary?: string
  templateId?: number
  status: string
  confirmedAiReviewId?: number
  manualOverrideReason?: string
  approvalReference?: string
  chargeBillId?: number
  withdrawReason?: string
  compensationStatus?: string
  compensationAction?: string
  totalAmount?: number
  paidAt?: string
  version?: number
  items?: PrescriptionItemResponse[]
  payment?: PrescriptionPaymentResponse
  aiReview?: PrescriptionAiReviewResponse
}

export interface PrescriptionItemResponse {
  id: number
  drugId: number
  drugName: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  durationDays?: number
  quantity: number
  unitPrice?: number
  amount?: number
  remarks?: string
}

export type CdssAssessmentStatus = "PASS" | "WARN" | "FAIL" | "UNASSESSABLE"

export interface CdssDrugItemRequest {
  drugId?: number
  drugName?: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  remarks?: string
  durationDays?: number
  quantity?: number
}

export interface PrescriptionCdssPreviewRequest {
  visitCaseId?: number | null
  diagnosisSummary?: string
  items: CdssDrugItemRequest[]
}

export interface CdssDimensionStatus {
  dimension: string
  title: string
  status: CdssAssessmentStatus
  message: string
}

export interface CdssCoverage {
  totalItems: number
  catalogMatchedItems: number
  dosageEvaluatedItems: number
  scheduledItems: number
  unassessableItems: number
}

export interface CdssRadarScores {
  interaction: number | null
  duplicate: number | null
  dosage: number | null
  population: number | null
  tcmCompatibility: number | null
}

export interface CdssDdiFinding {
  ruleCode: string
  source: string
  riskLevel: string
  status: CdssAssessmentStatus
  drugA: string
  drugB: string
  warningMessage: string
  clinicalAdvice: string
  separationMinutes: number
}

export interface CdssTcmFinding {
  ruleCode: string
  incompatibilityType: string
  riskLevel: string
  status: CdssAssessmentStatus
  herbA: string
  herbB: string
  warningMessage: string
  clinicalAdvice: string
  separationMinutes: number
}

export interface CdssDuplicateFinding {
  ruleCode: string
  riskLevel: string
  status: CdssAssessmentStatus
  ingredient: string
  drugA: string
  drugB: string
  warningMessage: string
  clinicalAdvice: string
}

export interface CdssDosageFinding {
  itemIndex: string
  drugName: string
  dosageText: string
  frequencyText: string
  parsedDailyDose: string | null
  status: CdssAssessmentStatus
  message: string
  clinicalAdvice: string
}

export interface CdssPopulationFinding {
  findingType: string
  drugName: string
  riskLevel: string
  status: CdssAssessmentStatus
  message: string
  clinicalAdvice: string
}

export interface CdssGraphNode {
  id: string
  name: string
  type: string
  x: number
  y: number
  symbolSize: number
  riskLevel: string
}

export interface CdssGraphLink {
  source: string
  target: string
  label: string
  riskLevel: string
}

export interface CdssSafetyGraph {
  layout: string
  nodes: CdssGraphNode[]
  links: CdssGraphLink[]
}

export interface ChronoSlotEntry {
  drugName: string
  dosage: string
  usageMethod: string
  frequency: string
  note: string
  riskLevel: string
}

export interface ChronoTimelineSlot {
  slotLabel: string
  minuteOfDay: number
  displayTime: string
  items: ChronoSlotEntry[]
}

export interface ChronoGanttItem {
  id: string
  drugName: string
  timeLabel: string
  startMinute: number
  endMinute: number
  riskLevel: string
  note: string
}

export interface ChronoStaggerAlert {
  ruleCode: string
  drugA: string
  drugB: string
  separationMinutes: number
  message: string
}

export interface ChronoUnscheduledItem {
  drugName: string
  dosage: string
  frequency: string
  reason: string
}

export interface ChronoUnresolvedConflict {
  drugA: string
  drugB: string
  separationMinutes: number
  message: string
}

export interface ChronopharmacologySchedule {
  scheduleStatus: "RESOLVED" | "UNRESOLVED" | string
  windowStart: string
  windowEnd: string
  timelineSlots: ChronoTimelineSlot[]
  ganttItems: ChronoGanttItem[]
  staggerAlerts: ChronoStaggerAlert[]
  unscheduledItems: ChronoUnscheduledItem[]
  unresolvedConflicts: ChronoUnresolvedConflict[]
  patientSummaryText: string
}

export interface PrescriptionCdssResponse {
  analysisSource: string
  catalogVersion: string
  ruleVersion: string
  asOf: string
  advisoryOnly: boolean
  prescriptionId: number | null
  overallRiskLevel: string
  overallScore: number
  dimensionStatuses: CdssDimensionStatus[]
  coverage: CdssCoverage
  limitations: string[]
  radarScores: CdssRadarScores
  ddiFindings: CdssDdiFinding[]
  tcmCompatibilityFindings: CdssTcmFinding[]
  duplicateFindings: CdssDuplicateFinding[]
  dosageFindings: CdssDosageFinding[]
  populationFindings: CdssPopulationFinding[]
  safetyGraph: CdssSafetyGraph
  chronopharmacologySchedule: ChronopharmacologySchedule
  disclaimer: string
}

export interface PrescriptionPaymentResponse {
  id: number
  chargeBillId?: number
  paymentRecordId?: number
  paymentStatus: string
  paidAmount?: number
  paidAt?: string
  refundRecordId?: number
  refundStatus?: string
  refundedAmount?: number
  refundedAt?: string
  refundSourceEventId?: string
}

export interface PrescriptionAiReviewResponse {
  id: number
  prescriptionId: number
  prescriptionVersion: number
  reviewStatus: string
  riskLevel?: string
  medicationSuggestions?: string
  interactionWarnings?: string
  rawResult?: string
  reviewedAt?: string
  boundAt?: string
  version?: number
}

export interface DispenseOrder {
  id: number
  dispenseNo?: string
  prescriptionId: number
  prescriptionNo?: string
  medicalOrderId?: number
  visitCaseId?: number
  registrationId?: number
  patientId?: number
  patientName?: string
  doctorStaffId?: number
  departmentId?: number
  chargeBillId?: number
  paymentRecordId?: number
  paidAmount?: number
  paidAt?: string
  preparedByStaffId?: number
  preparedAt?: string
  dispensedByStaffId?: number
  dispensedAt?: string
  returnStatus?: string
  remarks?: string
  version?: number
  status: string
  items?: DispenseItem[]
}

export interface DispenseItem {
  id: number
  drugId: number
  drugName: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  durationDays?: number
  quantity: number
  unitPrice?: number
  amount?: number
  remarks?: string
}

export interface PharmacyInventory {
  id: number
  drugId: number
  drugName: string
  stockQuantity: number
  lockedQuantity: number
  availableQuantity?: number
  unit?: string
  autoDispenseEnabled?: boolean
  status: string
  version?: number
}

export interface PharmacyInventoryDraft {
  drugId: number
  drugName: string
  stockQuantity: number
  lockedQuantity: number
  unit?: string
  autoDispenseEnabled?: boolean
  status?: string
}

export interface PharmacyReturn {
  id: number
  returnNo: string
  dispenseOrderId: number
  prescriptionId?: number
  patientId?: number
  chargeBillId?: number
  paymentRecordId?: number
  refundRecordId?: number
  reason: string
  status: string
  requestedByStaffId?: number
  requestedAt?: string
  completedByStaffId?: number
  completedAt?: string
  version?: number
}

export interface ToolCallTrace {
  toolName: string
  argumentsSummary: string
  resultSummary: string
  success: boolean
  durationMs: number
}

export interface AiPendingActionView {
  pendingActionId: string
  confirmationToken: string
  actionType:
    | 'CREATE_REGISTRATION'
    | 'SAVE_PRESCRIPTION'
    | 'CONFIRM_PRESCRIPTION_OVERRIDE'
    | 'SAVE_AND_ARCHIVE_RECORD'
    | 'ARCHIVE_EXISTING_RECORD'
  expiresAt: string
  payloadSummary: string
}

export interface LangGraphNodeTrace {
  node: string
  status: string
  detail: string
  elapsedMs: number
}

export interface AiAgentResponse {
  recordId: number
  scenario: string
  stage: string
  reply: string
  structuredData: Record<string, any>
  pendingAction?: AiPendingActionView | null
  toolCalls: ToolCallTrace[]
  ragHits: Array<Record<string, any>>
  mode: 'SPRING_AI' | 'DEGRADED' | string
}

export interface TriageChatRequest {
  sessionId?: number | null
  targetPatientId?: number | null
  message: string
  chiefComplaint?: string
  symptomDescription?: string
  medicalHistory?: string
  visitPurpose?: string
  departmentId?: number | null
  selectedScheduleId?: number | null
}

export interface TriageConfirmRequest {
  pendingActionId: string
  confirmationToken: string
}

export interface PrescriptionAssistRequest {
  visitCaseId: number
  targetDoctorStaffId?: number | null
  doctorIntent?: string
  templateId?: number | null
}

export interface PrescriptionAgentItem {
  drugId?: number | null
  drugName: string
  dosage?: string
  usageMethod?: string
  frequency?: string
  durationDays?: number | null
  quantity: number
  remarks?: string
}

export interface PrescriptionConfirmRequest {
  pendingActionId: string
  confirmationToken: string
  manualOverrideReason?: string
  items?: PrescriptionAgentItem[] | null
}

export interface MedicalRecordAssistRequest {
  visitCaseId: number
  targetDoctorStaffId?: number | null
  clinicalRuleCode?: 'OUTPATIENT_FIRST_VISIT' | 'FOLLOW_UP_VISIT' | 'CHRONIC_DISEASE_MANAGEMENT' | string
  doctorIntent?: string
  ruleConfirmed?: boolean
}

export interface MedicalRecordAgentContent {
  chiefComplaint: string
  presentIllness: string
  pastHistory: string
  physicalExam: string
  auxiliaryExamSummary: string
  treatmentSummary: string
  diagnosis: string
  treatmentAdvice: string
}

export type RecordField = keyof MedicalRecordAgentContent
export type ServerRecordContent = Partial<Record<RecordField, string | null>>
export type FormalMedicalRecord = ServerRecordContent & {
  id: number
  visitCaseId: number
  recordNo: string
  status?: string
  version: number
  confirmedByStaffId?: number
  confirmedAt?: string
}

export interface MedicalRecordRule {
  ruleCode: string
  name: string
  version: string
  requiredFields: RecordField[]
  workflowSteps: string[]
}

export type ArchiveIssue = string | { message?: string; code?: string; severity?: string }

export interface MedicalRecordArchiveStatus {
  visitCaseId: number
  recordConfirmed: boolean
  recordId?: number | null
  recordNo?: string | null
  recordVersion?: number | null
  recordStatus?: string | null
  archiveId?: number | null
  archiveStatus?: string | null
  archiveNo?: string | null
  externalBlocking: ArchiveIssue[]
  warnings: ArchiveIssue[]
}

export interface MedicalRecordReadback {
  status?: MedicalRecordArchiveStatus
  record?: FormalMedicalRecord
  homeUpdated: boolean
}

export interface MedicalRecordIntegrity {
  recordId: number
  digestAlgorithm: string
  contentDigest: string
  verified: boolean
  checkedAt: string
}

export type MedicalRecordPending = AiPendingActionView & {
  actionType: 'SAVE_AND_ARCHIVE_RECORD' | 'ARCHIVE_EXISTING_RECORD'
}

interface MedicalRecordAgentResponse extends Omit<AiAgentResponse, 'structuredData' | 'pendingAction' | 'recordId'> {
  recordId: number | null
  pendingAction?: MedicalRecordPending | null
}

export interface MedicalRecordAssistResponse extends MedicalRecordAgentResponse {
  structuredData: {
    visitCaseId: number
    selectedRuleCode?: string
    suggestedRuleCode?: string
    clinicalRule?: MedicalRecordRule
    medicalRecordContent?: ServerRecordContent
    missingFields?: RecordField[]
    archivePreview?: ({ available: true } & MedicalRecordArchiveStatus) | { available: false }
    toolWarnings?: ArchiveIssue[]
    degraded?: boolean
    workflowTrace?: { step: string; label: string; status: string; reason: string }[]
    fieldEvidence?: Partial<Record<RecordField, { source: string; ref: string }[]>>
    qualityIssues?: { field: string; code: string; message: string }[]
  }
}

export interface MedicalRecordConfirmResponse extends MedicalRecordAgentResponse {
  structuredData: {
    visitCaseId: number
    status: string
    archived: boolean
    recordId: number
    recordNo: string
    recordVersion?: number | null
    archiveId?: number | null
    archiveNo?: string | null
    savedNow: boolean
    blocking: ArchiveIssue[]
    warnings: ArchiveIssue[]
  }
}

export interface MedicalRecordConfirmRequest {
  pendingActionId: string
  confirmationToken: string
  content?: Partial<MedicalRecordAgentContent>
  clearFields?: RecordField[]
}

export interface AiOpsModeAndStatusSummary {
  totalCalls: number
  springAiCalls: number
  degradedCalls: number
  failedCalls: number
  ragHitCount: number
  ragHitRate: number
  degradedRate: number
  successRate: number
}

export interface AiOpsScenarioStat {
  scenario: string
  label: string
  count: number
  degradedCount: number
}

export interface AiOpsDrugSafetyRiskDistribution {
  highRuleCount: number
  mediumRuleCount: number
  lowRuleCount: number
  totalRuleCount: number
  prescriptionReviewHighCount: number
  prescriptionReviewMediumCount: number
  prescriptionReviewLowCount: number
}

export interface AiOpsCircuitBreakerStat {
  name: string
  state: string
  failureRate: number
  bufferedCalls: number
  failedCalls: number
}

export interface AiOpsRateLimiterStat {
  name: string
  availablePermissions: number
  waitingThreads: number
}

export interface AiOpsGovernanceStatus {
  circuitBreakers: AiOpsCircuitBreakerStat[]
  rateLimiters: AiOpsRateLimiterStat[]
  mcpServerEnabled: boolean
  mcpToolCount: number
  langchainSidecarEnabled: boolean
  ragSidecarEnabled?: boolean
  ragSidecarStatus?: RagSidecarStatusResponse | null
}

export interface AiOpsDepartmentItem {
  id: number
  code: string
  name: string
}

export interface AiOpsDepartmentSummary {
  catalogAvailable: boolean
  totalDepartments: number
  departments: AiOpsDepartmentItem[]
}

export interface AiOpsDashboardResponse {
  generatedAt: string
  modeAndStatusSummary: AiOpsModeAndStatusSummary
  scenarioDistribution: AiOpsScenarioStat[]
  drugSafetyRiskDistribution: AiOpsDrugSafetyRiskDistribution
  governanceStatus: AiOpsGovernanceStatus
  departmentSummary: AiOpsDepartmentSummary
}

export type AiAnomalyRiskLevel = 'LOW' | 'MEDIUM' | 'HIGH' | string

export interface AiAnomalyItem {
  code: string
  severity: AiAnomalyRiskLevel
  message: string
  metric: string
  observedValue: string
  threshold: string
}

export interface AiAnomalyDetectionResponse {
  generatedAt: string
  overallRiskLevel: AiAnomalyRiskLevel
  anomalyCount: number
  anomalies: AiAnomalyItem[]
}

export interface AiMcpToolDescriptor {
  name: string
  description: string
  readOnly: boolean
}

export interface AiMcpToolsMetaResponse {
  enabled: boolean
  serverName: string
  version: string
  protocol: string
  endpoint: string
  tools: AiMcpToolDescriptor[]
}

export interface RagMonographSection {
  citationId: string
  source: string
  herbName: string
  variant?: string | null
  part?: string | null
  section: string
  page?: number | null
  snippet: string
}

export interface RagMonographResponse {
  medicineId: number
  medicineCode?: string | null
  genericName?: string | null
  tradeName?: string | null
  herbName: string
  variant?: string | null
  specification?: string | null
  dosageForm?: string | null
  unit?: string | null
  role: string
  requestedSections: string[]
  available: boolean
  message?: string | null
  retrievalMode?: string | null
  elapsedMs?: number | null
  items: RagMonographSection[]
}

export interface RagSidecarStatusResponse {
  enabled: boolean
  status: string
  baseUrl?: string | null
  retrievalMode?: string | null
  corpusVersion?: string | null
  herbCount?: number | null
  sectionCount?: number | null
  bgeLoaded?: boolean | null
  message?: string | null
}

export interface TcmExternalCitation {
  citationId?: string
  source?: string
  herbName?: string
  variant?: string | null
  section?: string
  page?: number | null
  snippet?: string
  retrievalMode?: string | null
}

export interface TcmCompatibilityEvidence {
  herbA?: string
  herbB?: string
  severity?: string
  citationId?: string
  source?: string
  section?: string
  page?: number | null
  snippet?: string
}

export interface RagClinicalEvidence {
  chunkId?: number
  documentTitle?: string
  content?: string
}
