import { defineStore } from 'pinia'
import { adminJourneyApi } from '@/api/modules'

interface AdminState {
  loading: boolean
  permissions: string[]
  roleDefinitions: Record<string, unknown>[]
  permissionDefinitions: Record<string, unknown>[]
  permissionMutation?: Record<string, unknown>
  department?: Record<string, unknown>
  staff?: Record<string, unknown>
  doctor?: Record<string, unknown>
  medicine?: Record<string, unknown>
  medicalItem?: Record<string, unknown>
  departments: Record<string, unknown>[]
  staffList: Record<string, unknown>[]
  medicines: Record<string, unknown>[]
  medicalItems: Record<string, unknown>[]
  prescriptionTemplates: Record<string, unknown>[]
  catalogCounts: { medicines: number; medicalItems: number; templates: number }
  knowledgeDocuments: Record<string, unknown>[]
  knowledgeDocument?: Record<string, unknown>
  embeddingJob?: Record<string, unknown>
  vectorIndex?: Record<string, unknown>
  ragResult?: Record<string, unknown>
  promptTemplates: Record<string, unknown>[]
  promptTemplate?: Record<string, unknown>
  promptVersions: Record<string, unknown>[]
  selectedPromptVersion: string
  scheduleSuggestion?: Record<string, unknown>
  scheduleConflict?: Record<string, unknown>
  catalogForm: {
    departmentName: string
    triageKeywords: string
    staffName: string
    doctorName: string
    doctorSpecialty: string
    medicineName: string
    medicineTradeName: string
    medicalItemName: string
    medicalItemType: string
  }
  knowledgeForm: {
    title: string
    scenario: string
    keywords: string
    content: string
  }
  promptForm: {
    scene: string
    name: string
    variables: string
    safetyRules: string
    content: string
    editNote: string
    rollbackReason: string
  }
  scheduleForm: {
    totalQuota: number
    registrationFee: number
    timeSlot: string
    aiReason: string
    excluded: boolean
  }
  permissionForm: {
    accountId: string
    accountRoles: string[]
    defaultRole: string
    staffId?: number
    departmentId?: number
    profileId?: number
    roleCode: string
    permissionCodes: string[]
    reason: string
  }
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

function upsertRecord(list: Record<string, unknown>[], record: Record<string, unknown>) {
  const index = list.findIndex((item) => item.id === record.id)
  if (index < 0) {
    return [record, ...list]
  }
  return list.map((item) => item.id === record.id ? { ...item, ...record } : item)
}

export const useAdminStore = defineStore('admin', {
  state: (): AdminState => ({
    loading: false,
    permissions: [],
    roleDefinitions: [],
    permissionDefinitions: [],
    departments: [],
    staffList: [],
    medicines: [],
    medicalItems: [],
    prescriptionTemplates: [],
    catalogCounts: { medicines: 0, medicalItems: 0, templates: 0 },
    knowledgeDocuments: [],
    promptTemplates: [],
    promptVersions: [],
    selectedPromptVersion: 'v1',
    catalogForm: {
      departmentName: '智慧呼吸门诊',
      triageKeywords: '咳嗽,发热,胸闷',
      staffName: '管理端护士',
      doctorName: '管理端医生',
      doctorSpecialty: '呼吸系统常见病',
      medicineName: '管理端布洛芬片',
      medicineTradeName: '智慧退热片',
      medicalItemName: '管理端胸部 CT',
      medicalItemType: 'EXAMINATION',
    },
    knowledgeForm: {
      title: '呼吸道症状分诊知识',
      scenario: 'TRIAGE',
      keywords: 'cough,fever,respiratory',
      content: 'cough fever chest tightness should prefer respiratory medicine and require doctor review',
    },
    promptForm: {
      scene: 'TRIAGE',
      name: '管理端分诊 Prompt',
      variables: 'chiefComplaint,symptomDescription,pastHistory',
      safetyRules: 'AI 只提供辅助建议,关键医疗决策必须人工确认',
      content: '请基于患者主诉、症状和病史给出推荐科室、紧急程度和人工复核提示。',
      editNote: '管理端编辑 Prompt 模板',
      rollbackReason: '演示版本回滚',
    },
    scheduleForm: {
      totalQuota: 8,
      registrationFee: 25,
      timeSlot: 'MORNING',
      aiReason: '根据历史号源和医生可用时间生成',
      excluded: false,
    },
    permissionForm: {
      accountId: '100002',
      accountRoles: ['DOCTOR'],
      defaultRole: 'DOCTOR',
      staffId: 1,
      departmentId: 1,
      profileId: 1,
      roleCode: 'DOCTOR',
      permissionCodes: ['menu.doctor', 'auth.me', 'auth.permissions'],
      reason: '管理端维护角色权限',
    },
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
    scheduleItemId: (state) => {
      const items = state.scheduleSuggestion?.items as Array<Record<string, unknown>> | undefined
      return items?.[0]?.id as string | number | undefined
    },
    promptTemplateId: (state) => state.promptTemplate?.id as string | number | undefined,
    ragHit: (state) => state.ragResult?.hit,
    permissionAffectedCount: (state) => state.permissionMutation?.affectedAccountCount as number | undefined,
  },
  actions: {
    async loadPermissionMaintenance() {
      this.loading = true
      try {
        const [currentPermissions, roleDefinitions, permissionDefinitions] = await Promise.all([
          adminJourneyApi.permissions(),
          adminJourneyApi.listRoleDefinitions(),
          adminJourneyApi.listPermissionDefinitions(),
        ])
        this.permissions = currentPermissions.permissions
        this.roleDefinitions = roleDefinitions
        this.permissionDefinitions = permissionDefinitions
        const selectedRole = this.roleDefinitions.find((role) => role.roleCode === this.permissionForm.roleCode)
        const rolePermissions = selectedRole?.permissions as string[] | undefined
        if (rolePermissions?.length) {
          this.permissionForm.permissionCodes = rolePermissions
        }
        this.lastAction = 'permission-load'
      } finally {
        this.loading = false
      }
    },
    syncPermissionFormFromRole(roleCode: string) {
      this.permissionForm.roleCode = roleCode
      const selectedRole = this.roleDefinitions.find((role) => role.roleCode === roleCode)
      const rolePermissions = selectedRole?.permissions as string[] | undefined
      this.permissionForm.permissionCodes = rolePermissions?.length ? [...rolePermissions] : []
    },
    async runPermissionMaintenance() {
      this.loading = true
      try {
        if (!this.roleDefinitions.length || !this.permissionDefinitions.length) {
          const [roleDefinitions, permissionDefinitions] = await Promise.all([
            adminJourneyApi.listRoleDefinitions(),
            adminJourneyApi.listPermissionDefinitions(),
          ])
          this.roleDefinitions = roleDefinitions
          this.permissionDefinitions = permissionDefinitions
        }
        const accountMutation = await adminJourneyApi.bindAccountRoles(this.permissionForm.accountId, {
          roles: this.permissionForm.accountRoles,
          defaultRole: this.permissionForm.defaultRole,
          staffId: this.permissionForm.staffId,
          departmentId: this.permissionForm.departmentId,
          profileId: this.permissionForm.profileId,
          tenant: 'default',
        })
        const permissionMutation = await adminJourneyApi.replaceRolePermissions(
          this.permissionForm.roleCode,
          this.permissionForm.permissionCodes,
          this.permissionForm.reason,
        )
        this.permissionMutation = {
          ...permissionMutation,
          accountAffectedAccountIds: accountMutation.affectedAccountIds,
        }
        this.roleDefinitions = this.roleDefinitions.map((role) => role.roleCode === this.permissionForm.roleCode
          ? { ...role, permissions: [...this.permissionForm.permissionCodes] }
          : role)
        this.lastAction = 'permission-maintenance'
      } finally {
        this.loading = false
      }
    },
    async runCatalogManagement() {
      this.loading = true
      try {
        const permissionResponse = await adminJourneyApi.permissions()
        this.permissions = permissionResponse.permissions
        this.departments = await adminJourneyApi.listDepartments()
        this.department = await adminJourneyApi.createDepartment({
          name: this.catalogForm.departmentName,
          triageKeywords: this.catalogForm.triageKeywords,
        })
        this.department = await adminJourneyApi.updateDepartment(this.department.id as string | number, {
          name: this.catalogForm.departmentName,
          triageKeywords: this.catalogForm.triageKeywords,
        })
        this.departments = [this.department, ...this.departments]
        this.staffList = records(await adminJourneyApi.listStaff()) as Record<string, unknown>[]
        this.staff = await adminJourneyApi.createStaff(this.department.id as string | number, {
          name: this.catalogForm.staffName,
        })
        this.staff = await adminJourneyApi.disableStaff(this.staff.id as string | number)
        this.staffList = [this.staff, ...this.staffList]
        this.doctor = await adminJourneyApi.createDoctor(this.department.id as string | number, {
          name: this.catalogForm.doctorName,
          specialty: this.catalogForm.doctorSpecialty,
        })
        this.doctor = await adminJourneyApi.updateDoctor((this.doctor.doctorProfileId ?? this.doctor.id) as string | number, this.department.id as string | number)
        const [medicines, medicalItems, templates] = await adminJourneyApi.listCatalogItems()
        this.medicines = records(medicines) as Record<string, unknown>[]
        this.medicalItems = records(medicalItems) as Record<string, unknown>[]
        this.prescriptionTemplates = records(templates) as Record<string, unknown>[]
        this.medicine = await adminJourneyApi.createMedicine({
          genericName: this.catalogForm.medicineName,
          tradeName: this.catalogForm.medicineTradeName,
        })
        this.medicine = await adminJourneyApi.updateMedicine(this.medicine.id as string | number, {
          genericName: this.catalogForm.medicineName,
          tradeName: this.catalogForm.medicineTradeName,
        })
        this.medicines = upsertRecord(this.medicines, this.medicine)
        this.medicalItem = await adminJourneyApi.createMedicalItem({
          name: this.catalogForm.medicalItemName,
          itemType: this.catalogForm.medicalItemType,
          departmentId: this.department.id as string | number,
          departmentName: this.department.name as string,
        })
        this.medicalItem = await adminJourneyApi.updateMedicalItem(this.medicalItem.id as string | number, {
          name: this.catalogForm.medicalItemName,
          itemType: this.catalogForm.medicalItemType,
          departmentId: this.department.id as string | number,
          departmentName: this.department.name as string,
        })
        this.medicalItems = upsertRecord(this.medicalItems, this.medicalItem)
        const createdTemplate = await adminJourneyApi.createPrescriptionTemplate({
          scope: 'PUBLIC',
          departmentId: this.department.id as string | number,
          name: '管理端常用退热处方模板',
        })
        this.prescriptionTemplates = [createdTemplate, ...this.prescriptionTemplates]
        this.catalogCounts = {
          medicines: this.medicines.length,
          medicalItems: this.medicalItems.length,
          templates: this.prescriptionTemplates.length,
        }
        this.lastAction = 'catalog'
      } finally {
        this.loading = false
      }
    },
    async disableMedicine(medicineId: string | number) {
      this.loading = true
      try {
        const updated = await adminJourneyApi.disableMedicine(medicineId)
        this.medicines = upsertRecord(this.medicines, updated)
        if (this.medicine?.id === medicineId) {
          this.medicine = { ...this.medicine, ...updated }
        }
        this.lastAction = 'catalog-medicine-disable'
      } finally {
        this.loading = false
      }
    },
    async disableMedicalItem(itemId: string | number) {
      this.loading = true
      try {
        const updated = await adminJourneyApi.disableMedicalItem(itemId)
        this.medicalItems = upsertRecord(this.medicalItems, updated)
        if (this.medicalItem?.id === itemId) {
          this.medicalItem = { ...this.medicalItem, ...updated }
        }
        this.lastAction = 'catalog-medical-item-disable'
      } finally {
        this.loading = false
      }
    },
    async disablePrescriptionTemplate(templateId: string | number) {
      this.loading = true
      try {
        const updated = await adminJourneyApi.disablePrescriptionTemplate(templateId)
        this.prescriptionTemplates = this.prescriptionTemplates.map((item) => item.id === templateId ? { ...item, ...updated } : item)
        this.lastAction = 'catalog-template-disable'
      } finally {
        this.loading = false
      }
    },
    async runKnowledgeRag() {
      this.loading = true
      try {
        this.knowledgeDocuments = await adminJourneyApi.listKnowledgeDocuments()
        this.knowledgeDocument = await adminJourneyApi.importKnowledge(this.knowledgeForm)
        this.knowledgeDocument = await adminJourneyApi.setKnowledgeEnabled(this.knowledgeDocument.id as string | number, true)
        this.knowledgeDocuments = [this.knowledgeDocument, ...this.knowledgeDocuments]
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
    async toggleKnowledgeDocument(documentId: string | number, enabled: boolean) {
      this.loading = true
      try {
        const updated = await adminJourneyApi.setKnowledgeEnabled(documentId, enabled)
        this.knowledgeDocuments = this.knowledgeDocuments.map((item) => item.id === documentId ? { ...item, ...updated } : item)
        if (this.knowledgeDocument?.id === documentId) {
          this.knowledgeDocument = { ...this.knowledgeDocument, ...updated }
        }
        this.lastAction = 'knowledge-enabled'
      } finally {
        this.loading = false
      }
    },
    async runPromptTemplateManagement() {
      this.loading = true
      try {
        this.promptTemplates = await adminJourneyApi.listPromptTemplates()
        this.promptTemplate = await adminJourneyApi.createPromptTemplate({
          scene: this.promptForm.scene,
          name: this.promptForm.name,
          variables: this.promptForm.variables.split(',').map((item) => item.trim()).filter(Boolean),
          outputSchema: { type: 'object', required: ['summary', 'reviewRequired'] },
          safetyRules: this.promptForm.safetyRules.split(',').map((item) => item.trim()).filter(Boolean),
          content: this.promptForm.content,
          versionNote: 'frontend admin prompt template',
        })
        const published = await adminJourneyApi.publishPromptTemplate(this.promptTemplate.id as string | number, 'v1')
        this.promptTemplate = published
        this.promptTemplates = [published, ...this.promptTemplates]
        await this.loadPromptTemplateVersions(published.id as string | number)
        this.lastAction = 'prompt-template'
      } finally {
        this.loading = false
      }
    },
    async selectPromptTemplate(template: Record<string, unknown>) {
      this.promptTemplate = template
      const templateId = template.id as string | number | undefined
      if (templateId) {
        await this.loadPromptTemplateVersions(templateId)
      }
    },
    async loadPromptTemplateVersions(templateId: string | number = this.promptTemplateId!) {
      if (!templateId) return []
      this.promptVersions = await adminJourneyApi.listPromptTemplateVersions(templateId)
      const firstVersion = this.promptVersions[0]
      if (firstVersion) {
        this.selectedPromptVersion = String(firstVersion.version ?? this.selectedPromptVersion)
      }
      this.lastAction = 'prompt-versions-load'
      return this.promptVersions
    },
    async patchPromptTemplate() {
      const templateId = this.promptTemplateId
      if (!templateId) throw new Error('missing prompt template id')
      this.loading = true
      try {
        const updated = await adminJourneyApi.patchPromptTemplate(templateId, {
          baseVersion: String(this.promptTemplate?.latestVersion ?? this.promptTemplate?.activeVersion ?? this.selectedPromptVersion),
          name: this.promptForm.name,
          variables: this.promptForm.variables.split(',').map((item) => item.trim()).filter(Boolean),
          outputSchema: { type: 'object', required: ['summary', 'reviewRequired'] },
          safetyRules: this.promptForm.safetyRules.split(',').map((item) => item.trim()).filter(Boolean),
          content: this.promptForm.content,
          editNote: this.promptForm.editNote,
        })
        this.promptTemplate = updated
        this.promptTemplates = upsertRecord(this.promptTemplates, updated)
        await this.loadPromptTemplateVersions(templateId)
        this.lastAction = 'prompt-patch'
      } finally {
        this.loading = false
      }
    },
    async rollbackPromptTemplate() {
      const templateId = this.promptTemplateId
      if (!templateId || !this.selectedPromptVersion) throw new Error('missing prompt template version')
      this.loading = true
      try {
        const updated = await adminJourneyApi.rollbackPromptTemplate(
          templateId,
          this.selectedPromptVersion,
          this.promptForm.rollbackReason,
        )
        this.promptTemplate = updated
        this.promptTemplates = upsertRecord(this.promptTemplates, updated)
        await this.loadPromptTemplateVersions(templateId)
        this.lastAction = 'prompt-rollback'
      } finally {
        this.loading = false
      }
    },
    async disablePromptTemplate(templateId: string | number) {
      this.loading = true
      try {
        const updated = await adminJourneyApi.disablePromptTemplate(templateId)
        this.promptTemplates = this.promptTemplates.map((item) => item.id === templateId ? { ...item, ...updated } : item)
        if (this.promptTemplate?.id === templateId) {
          this.promptTemplate = { ...this.promptTemplate, ...updated }
        }
        this.lastAction = 'prompt-disable'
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
        const items = this.scheduleSuggestion.items as Array<Record<string, unknown>> | undefined
        const itemId = items?.[0]?.id as string | number | undefined
        if (itemId) {
          this.scheduleSuggestion = await adminJourneyApi.updateScheduleSuggestionItem(this.scheduleSuggestion.id as string | number, itemId, {
            totalQuota: this.scheduleForm.totalQuota,
            registrationFee: this.scheduleForm.registrationFee,
            timeSlot: this.scheduleForm.timeSlot,
            excluded: this.scheduleForm.excluded,
            aiReason: this.scheduleForm.aiReason,
          })
        }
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
