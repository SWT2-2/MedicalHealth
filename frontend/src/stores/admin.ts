import { defineStore } from 'pinia'
import { adminJourneyApi } from '@/api/modules'

interface AdminState {
  loading: boolean
  permissions: string[]
  department?: Record<string, unknown>
  staff?: Record<string, unknown>
  doctor?: Record<string, unknown>
  catalogCounts: { medicines: number; medicalItems: number; templates: number }
  knowledgeDocument?: Record<string, unknown>
  embeddingJob?: Record<string, unknown>
  vectorIndex?: Record<string, unknown>
  ragResult?: Record<string, unknown>
  scheduleSuggestion?: Record<string, unknown>
  scheduleConflict?: Record<string, unknown>
  opsTargets: string[]
  opsOutbox?: Record<string, unknown>
  opsInbox?: Record<string, unknown>
  opsDeadLetters?: Record<string, unknown>
  lastAction?: string
}

function records(value: unknown): unknown[] {
  if (Array.isArray(value)) return value
  if (value && typeof value === 'object') {
    const object = value as { records?: unknown[]; content?: unknown[]; list?: unknown[] }
    return object.records ?? object.content ?? object.list ?? []
  }
  return []
}

export const useAdminStore = defineStore('admin', {
  state: (): AdminState => ({
    loading: false,
    permissions: [],
    catalogCounts: { medicines: 0, medicalItems: 0, templates: 0 },
    opsTargets: [],
  }),
  getters: {
    departmentId: (state) => state.department?.id as string | number | undefined,
    staffId: (state) => state.staff?.id as string | number | undefined,
    doctorProfileId: (state) => (state.doctor?.doctorProfileId ?? state.doctor?.id) as string | number | undefined,
    knowledgeDocumentId: (state) => state.knowledgeDocument?.id as string | number | undefined,
    embeddingJobNo: (state) => state.embeddingJob?.jobNo as string | undefined,
    indexVersion: (state) => state.vectorIndex?.indexVersion as string | undefined,
    scheduleDraftId: (state) => state.scheduleSuggestion?.id as string | number | undefined,
    ragHit: (state) => state.ragResult?.hit,
  },
  actions: {
    async runCatalogManagement() {
      this.loading = true
      try {
        const permissionResponse = await adminJourneyApi.permissions()
        this.permissions = permissionResponse.permissions
        await adminJourneyApi.listDepartments()
        this.department = await adminJourneyApi.createDepartment()
        this.department = await adminJourneyApi.updateDepartment(this.department.id as string | number)
        this.staff = await adminJourneyApi.createStaff(this.department.id as string | number)
        this.staff = await adminJourneyApi.disableStaff(this.staff.id as string | number)
        this.doctor = await adminJourneyApi.createDoctor(this.department.id as string | number)
        this.doctor = await adminJourneyApi.updateDoctor((this.doctor.doctorProfileId ?? this.doctor.id) as string | number, this.department.id as string | number)
        const [medicines, medicalItems, templates] = await adminJourneyApi.listCatalogItems()
        this.catalogCounts = {
          medicines: records(medicines).length,
          medicalItems: records(medicalItems).length,
          templates: records(templates).length,
        }
        this.lastAction = 'catalog'
      } finally {
        this.loading = false
      }
    },
    async runKnowledgeRag() {
      this.loading = true
      try {
        this.knowledgeDocument = await adminJourneyApi.importKnowledge()
        this.embeddingJob = await adminJourneyApi.createEmbeddingJob(this.knowledgeDocument.id as string | number)
        this.embeddingJob = await adminJourneyApi.executeEmbeddingJob(this.embeddingJob.jobNo as string)
        const indexes = await adminJourneyApi.vectorIndexes()
        this.vectorIndex = indexes[0] ?? { indexVersion: this.embeddingJob.indexVersion }
        this.vectorIndex = await adminJourneyApi.activateVectorIndex(this.vectorIndex.indexVersion as string)
        this.ragResult = await adminJourneyApi.ragQuery()
        this.lastAction = 'knowledge-rag'
      } finally {
        this.loading = false
      }
    },
    async runScheduleAi() {
      if (!this.departmentId || !this.doctorProfileId) {
        await this.runCatalogManagement()
      }
      if (!this.departmentId || !this.doctorProfileId) throw new Error('missing department or doctor')
      this.loading = true
      try {
        this.scheduleSuggestion = await adminJourneyApi.createScheduleSuggestion(this.departmentId, this.doctorProfileId)
        this.scheduleConflict = await adminJourneyApi.checkScheduleConflicts(this.scheduleSuggestion.id as string | number)
        this.scheduleSuggestion = await adminJourneyApi.applyScheduleSuggestion(this.scheduleSuggestion.id as string | number)
        this.lastAction = 'schedule-ai'
      } finally {
        this.loading = false
      }
    },
    async runOpsSummary() {
      this.loading = true
      try {
        const [targets, outbox, inbox, deadLetters] = await adminJourneyApi.opsSummary()
        this.opsTargets = targets
        this.opsOutbox = outbox
        this.opsInbox = inbox
        this.opsDeadLetters = deadLetters
        this.lastAction = 'ops'
      } finally {
        this.loading = false
      }
    },
  },
})
