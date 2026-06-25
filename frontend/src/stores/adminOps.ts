import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

function rowsOf(payload: unknown): Array<Record<string, unknown>> {
  if (Array.isArray(payload)) return payload as Array<Record<string, unknown>>
  if (payload && typeof payload === 'object' && Array.isArray((payload as Record<string, unknown>).records)) {
    return (payload as Record<string, unknown>).records as Array<Record<string, unknown>>
  }
  if (payload && typeof payload === 'object' && Array.isArray((payload as Record<string, unknown>).content)) {
    return (payload as Record<string, unknown>).content as Array<Record<string, unknown>>
  }
  return []
}

export const useAdminOpsStore = defineStore('adminOps', {
  state: () => ({
    loading: false,
    actionLoading: {} as Record<string, boolean>,
    error: '',
    departments: [] as Array<Record<string, unknown>>,
    medicines: [] as Array<Record<string, unknown>>,
    medicalItems: [] as Array<Record<string, unknown>>,
    staffMembers: [] as Array<Record<string, unknown>>,
    authRoles: [] as Array<Record<string, unknown>>,
    authPermissions: [] as Array<Record<string, unknown>>,
    templates: [] as Array<Record<string, unknown>>,
    knowledgeDocuments: [] as Array<Record<string, unknown>>,
    vectorIndexes: [] as Array<Record<string, unknown>>,
    ragHits: [] as Array<Record<string, unknown>>,
    scheduleDrafts: [] as Array<Record<string, unknown>>,
    selectedDocumentId: '',
    selectedJobNo: '',
    selectedIndexVersion: '',
    selectedDraftId: '',
  }),
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async initialize() {
      this.loading = true
      try {
        const [departments, medicines, medicalItems, staffMembers, roles, permissions, templates, documents, indexes, drafts] = await Promise.allSettled([
          apiRequest<unknown>({ method: 'get', url: apiPaths.departments }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.medicines }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.medicalItems }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.staff }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.adminRoles }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.adminPermissions }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.prescriptionTemplates }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.knowledgeDocuments }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.vectorIndexes }),
          apiRequest<unknown>({ method: 'get', url: apiPaths.scheduleSuggestions }),
        ])
        if (departments.status === 'fulfilled') this.departments = rowsOf(departments.value)
        if (medicines.status === 'fulfilled') this.medicines = rowsOf(medicines.value)
        if (medicalItems.status === 'fulfilled') this.medicalItems = rowsOf(medicalItems.value)
        if (staffMembers.status === 'fulfilled') this.staffMembers = rowsOf(staffMembers.value)
        if (roles.status === 'fulfilled') this.authRoles = rowsOf(roles.value)
        if (permissions.status === 'fulfilled') this.authPermissions = rowsOf(permissions.value)
        if (templates.status === 'fulfilled') this.templates = rowsOf(templates.value)
        if (documents.status === 'fulfilled') this.knowledgeDocuments = rowsOf(documents.value)
        if (indexes.status === 'fulfilled') this.vectorIndexes = rowsOf(indexes.value)
        if (drafts.status === 'fulfilled') this.scheduleDrafts = rowsOf(drafts.value)
      } finally {
        this.loading = false
      }
    },
    async createStaffAccount(payload: Record<string, unknown>) {
      this.setAction('staffAccount', true)
      try {
        const departmentId = Number(payload.departmentId || idOf(this.departments[0] || {}, 'id', 'departmentId'))
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.staff,
          data: {
            staffNo: payload.staffNo,
            name: payload.name,
            staffRole: payload.staffRole,
            departmentId,
            title: payload.title || '',
            phone: payload.phone || '',
            status: 'ACTIVE',
            accountUsername: payload.accountUsername,
            accountPassword: payload.accountPassword,
            roles: payload.roles,
            defaultRole: payload.defaultRole,
            tenant: payload.tenant || 'default',
          },
        })
        this.staffMembers = [response, ...this.staffMembers]
        ElMessage.success('院内账号已创建')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '院内账号创建失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('staffAccount', false)
      }
    },
    async createDepartment() {
      this.setAction('department', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.departments,
          data: {
            code: `DEPT${Date.now().toString().slice(-5)}`,
            name: '呼吸与感染门诊',
            departmentType: 'CLINICAL',
            location: '门诊楼 3F',
            triageEnabled: true,
            triageKeywords: '咳嗽,发热,胸闷',
            description: '支撑 AI 分诊推荐和门诊挂号。',
            sortOrder: 10,
            status: 'ENABLED',
          },
        })
        this.departments = [response, ...this.departments]
        ElMessage.success('科室资料已维护')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '科室维护失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('department', false)
      }
    },
    async createMedicine() {
      this.setAction('medicine', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicines,
          data: {
            medicineCode: `MED${Date.now().toString().slice(-5)}`,
            genericName: '氨溴索口服液',
            tradeName: '沐舒坦',
            specification: '100ml/瓶',
            dosageForm: '口服液',
            unit: '瓶',
            price: 28.5,
            stockUnit: '瓶',
            status: 'ENABLED',
          },
        })
        this.medicines = [response, ...this.medicines]
        ElMessage.success('药品目录已维护')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '药品维护失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('medicine', false)
      }
    },
    async createMedicalItem(itemType: 'EXAMINATION' | 'LAB_TEST' | 'TREATMENT') {
      this.setAction(`medicalItem-${itemType}`, true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicalItems,
          data: {
            itemCode: `${itemType.slice(0, 3)}${Date.now().toString().slice(-5)}`,
            name: itemType === 'LAB_TEST' ? '血常规 + CRP' : itemType === 'EXAMINATION' ? '胸片正侧位' : '雾化吸入',
            itemType,
            price: itemType === 'TREATMENT' ? 36 : 58,
            executionDepartmentName: itemType === 'TREATMENT' ? '门诊处置室' : '医技中心',
            sampleRequirement: itemType === 'LAB_TEST' ? '静脉血' : '',
            bodyPart: itemType === 'EXAMINATION' ? '胸部' : '',
            treatmentInstruction: itemType === 'TREATMENT' ? '按医嘱执行并记录材料使用' : '',
            status: 'ENABLED',
          },
        })
        this.medicalItems = [response, ...this.medicalItems]
        ElMessage.success('检查/检验/处置项目已维护')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '项目维护失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction(`medicalItem-${itemType}`, false)
      }
    },
    async importKnowledge() {
      this.setAction('knowledge', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.knowledgeDocuments,
          data: {
            title: '成人急性咳嗽门诊路径',
            scenario: 'TRIAGE',
            sourceType: 'COURSE_SAMPLE',
            sourceKey: `COUGH-${Date.now().toString().slice(-4)}`,
            versionLabel: '2026A',
            keywords: ['咳嗽', '发热', 'CRP', '呼吸门诊'],
            content: '成人咳嗽伴低热超过三天时，优先评估生命体征、呼吸困难、肺部听诊和炎症指标；普通感冒不建议直接开具 CT。',
          },
        })
        this.selectedDocumentId = idOf(response, 'documentId', 'id')
        this.knowledgeDocuments = [response, ...this.knowledgeDocuments]
        ElMessage.success('知识库文档已导入')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '知识库导入失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('knowledge', false)
      }
    },
    async createEmbeddingJob(documentId?: string) {
      const id = documentId || this.selectedDocumentId
      if (!id) {
        ElMessage.warning('请先选择或导入知识文档')
        return null
      }
      this.setAction('embedding', true)
      try {
        const job = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.knowledgeEmbeddingJobs.replace('{documentId}', id),
          data: {},
        })
        this.selectedJobNo = String(job.jobNo || '')
        ElMessage.success('向量化任务已创建')
        return job
      } catch (error) {
        this.error = error instanceof Error ? error.message : '向量化任务创建失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('embedding', false)
      }
    },
    async executeEmbedding(jobNo?: string) {
      const id = jobNo || this.selectedJobNo
      if (!id) {
        ElMessage.warning('暂无向量化任务')
        return null
      }
      this.setAction('embeddingRun', true)
      try {
        const job = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.knowledgeEmbeddingJobExecute.replace('{jobNo}', id),
          data: {},
        })
        this.selectedIndexVersion = String(job.indexVersion || this.selectedIndexVersion || '')
        ElMessage.success('向量化任务已执行')
        return job
      } catch (error) {
        this.error = error instanceof Error ? error.message : '向量化执行失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('embeddingRun', false)
      }
    },
    async runRagQuery() {
      this.setAction('rag', true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.ragQuery,
          data: { scenario: 'TRIAGE', keyword: '咳嗽 低热 胸闷 分诊', topK: 5 },
        })
        this.ragHits = rowsOf((result.hits || result.chunks || []) as unknown)
        ElMessage.success('RAG 检索已完成')
        return result
      } catch (error) {
        this.error = error instanceof Error ? error.message : 'RAG 检索失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('rag', false)
      }
    },
    async createScheduleSuggestion() {
      this.setAction('schedule', true)
      try {
        const start = new Date()
        start.setDate(start.getDate() + 7)
        const end = new Date(start)
        end.setDate(end.getDate() + 6)
        const draft = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.scheduleSuggestions,
          data: {
            departmentId: Number(idOf(this.departments[0] || {}, 'departmentId', 'id')) || undefined,
            startDate: start.toISOString().slice(0, 10),
            endDate: end.toISOString().slice(0, 10),
            constraints: {
              historicalVolume: '门诊上午号源偏高，下午保留复诊号',
              fairness: '连续坐诊不超过 3 天',
            },
            stream: false,
          },
        })
        this.selectedDraftId = idOf(draft, 'draftId', 'id')
        this.scheduleDrafts = [draft, ...this.scheduleDrafts]
        ElMessage.success('AI 排班草稿已生成')
        return draft
      } catch (error) {
        this.error = error instanceof Error ? error.message : 'AI 排班生成失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('schedule', false)
      }
    },
    async checkScheduleConflict(draftId?: string) {
      const id = draftId || this.selectedDraftId
      if (!id) {
        ElMessage.warning('暂无排班草稿')
        return null
      }
      this.setAction('scheduleConflict', true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.scheduleSuggestionConflict.replace('{draftId}', id),
          data: {},
        })
        ElMessage.success('排班冲突检查已完成')
        return result
      } catch (error) {
        this.error = error instanceof Error ? error.message : '冲突检查失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('scheduleConflict', false)
      }
    },
    async applyScheduleSuggestion(draftId?: string) {
      const id = draftId || this.selectedDraftId
      if (!id) {
        ElMessage.warning('暂无可应用排班草稿')
        return null
      }
      this.setAction('scheduleApply', true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.scheduleSuggestionApply.replace('{draftId}', id),
          data: { applyReason: '管理员审核 AI 排班建议后生效', applyAll: true },
        })
        ElMessage.success('AI 排班建议已应用')
        return result
      } catch (error) {
        this.error = error instanceof Error ? error.message : '排班应用失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('scheduleApply', false)
      }
    },
  },
})
