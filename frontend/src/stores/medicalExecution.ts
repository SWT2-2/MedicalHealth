import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

export const useMedicalExecutionStore = defineStore('medicalExecution', {
  state: () => ({
    loading: false,
    actionLoading: {} as Record<string, boolean>,
    error: '',
    medicalTechTasks: [] as Array<Record<string, unknown>>,
    treatmentTasks: [] as Array<Record<string, unknown>>,
    aiReportId: '',
    imageAnalysisId: '',
    finalResultId: '',
    executionRecordId: '',
    selectedMedicalTechTaskId: '',
    selectedTreatmentTaskId: '',
  }),
  getters: {
    activeMedicalTechTask(state) {
      return state.medicalTechTasks.find((item) => idOf(item, 'taskId', 'id') === state.selectedMedicalTechTaskId) || state.medicalTechTasks[0]
    },
    activeTreatmentTask(state) {
      return state.treatmentTasks.find((item) => idOf(item, 'taskId', 'id') === state.selectedTreatmentTaskId) || state.treatmentTasks[0]
    },
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async loadMedicalTechTasks() {
      this.loading = true
      try {
        const result = await apiRequest<Array<Record<string, unknown>>>({ method: 'get', url: apiPaths.medicalTechMine })
        this.medicalTechTasks = result
        if (!this.selectedMedicalTechTaskId && result[0]) this.selectedMedicalTechTaskId = idOf(result[0], 'taskId', 'id')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '医技任务加载失败'
      } finally {
        this.loading = false
      }
    },
    async loadTreatmentTasks() {
      this.loading = true
      try {
        const result = await apiRequest<Array<Record<string, unknown>>>({ method: 'get', url: apiPaths.treatmentMine })
        this.treatmentTasks = result
        if (!this.selectedTreatmentTaskId && result[0]) this.selectedTreatmentTaskId = idOf(result[0], 'taskId', 'id')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处置任务加载失败'
      } finally {
        this.loading = false
      }
    },
    async runMedicalTechStep(step: 'accept' | 'collect' | 'start', taskId?: string) {
      const id = taskId || this.selectedMedicalTechTaskId
      if (!id) {
        ElMessage.warning('暂无医技任务')
        return null
      }
      const path = step === 'accept'
        ? apiPaths.medicalTechAccept
        : step === 'collect'
          ? apiPaths.medicalTechCollect
          : apiPaths.medicalTechStart
      this.setAction(step, true)
      try {
        const task = await apiRequest<Record<string, unknown>>({ method: 'post', url: path.replace('{taskId}', id), data: {} })
        await this.loadMedicalTechTasks()
        ElMessage.success(step === 'accept' ? '任务已接收' : step === 'collect' ? '采样/采集已确认' : '任务已开始')
        return task
      } catch (error) {
        this.error = error instanceof Error ? error.message : '医技任务操作失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction(step, false)
      }
    },
    async generateAiReport(taskId?: string) {
      const id = taskId || this.selectedMedicalTechTaskId
      if (!id) {
        ElMessage.warning('暂无医技任务')
        return null
      }
      this.setAction('aiReport', true)
      try {
        const report = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicalTechAiReportGenerate.replace('{taskId}', id),
          data: { extraInput: { clinicalContext: '门诊检查检验结果辅助判读' } },
        })
        this.aiReportId = idOf(report, 'reportId', 'id')
        ElMessage.success('AI 初步报告已生成，等待人工复核')
        return report
      } catch (error) {
        this.error = error instanceof Error ? error.message : 'AI 初步报告生成失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('aiReport', false)
      }
    },
    async requestImageAnalysis(taskId?: string) {
      const id = taskId || this.selectedMedicalTechTaskId
      if (!id) {
        ElMessage.warning('暂无影像任务')
        return null
      }
      this.setAction('imageAnalysis', true)
      try {
        const analysis = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicalTechImageAnalysis.replace('{taskId}', id),
          data: { extraInput: { imageId: `IMG-${id}`, imageType: 'CHEST_XRAY' } },
        })
        this.imageAnalysisId = idOf(analysis, 'analysisId', 'id')
        ElMessage.success('影像 AI 分析已生成，等待人工复核')
        return analysis
      } catch (error) {
        this.error = error instanceof Error ? error.message : '影像 AI 分析失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('imageAnalysis', false)
      }
    },
    async saveFinalResult(taskId?: string, resultContent = '结果已由医技医生复核确认。') {
      const id = taskId || this.selectedMedicalTechTaskId
      if (!id) {
        ElMessage.warning('暂无医技任务')
        return null
      }
      this.setAction('finalResult', true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicalTechFinalResult.replace('{taskId}', id),
          data: { resultContent, conclusion: resultContent },
        })
        this.finalResultId = idOf(result, 'finalResultId', 'id')
        ElMessage.success('最终结果已回流门诊')
        return result
      } catch (error) {
        this.error = error instanceof Error ? error.message : '最终结果确认失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('finalResult', false)
      }
    },
    async runTreatmentStep(step: 'accept' | 'start', taskId?: string) {
      const id = taskId || this.selectedTreatmentTaskId
      if (!id) {
        ElMessage.warning('暂无处置任务')
        return null
      }
      const path = step === 'accept' ? apiPaths.treatmentAccept : apiPaths.treatmentStart
      this.setAction(`treatment-${step}`, true)
      try {
        const task = await apiRequest<Record<string, unknown>>({ method: 'post', url: path.replace('{taskId}', id), data: {} })
        await this.loadTreatmentTasks()
        ElMessage.success(step === 'accept' ? '处置任务已接收' : '处置任务已开始')
        return task
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处置任务操作失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction(`treatment-${step}`, false)
      }
    },
    async addExecutionRecord(taskId?: string, executionContent = '已完成门诊处置，患者耐受良好。') {
      const id = taskId || this.selectedTreatmentTaskId
      if (!id) {
        ElMessage.warning('暂无处置任务')
        return null
      }
      if (!executionContent.trim()) {
        ElMessage.warning('请先填写处置执行记录')
        return null
      }
      this.setAction('executionRecord', true)
      try {
        const record = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.treatmentExecutionRecords.replace('{taskId}', id),
          data: { executionContent, materialsUsed: '一次性雾化管路或敷料按项目记录' },
        })
        this.executionRecordId = idOf(record, 'recordId', 'id')
        ElMessage.success('处置执行记录已保存')
        return record
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处置记录保存失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('executionRecord', false)
      }
    },
    async loadExecutionRecords(taskId?: string) {
      const id = taskId || this.selectedTreatmentTaskId
      if (!id) {
        ElMessage.warning('暂无处置任务')
        return []
      }
      try {
        const records = await apiRequest<Array<Record<string, unknown>>>({
          method: 'get',
          url: apiPaths.treatmentExecutionRecords.replace('{taskId}', id),
        })
        const active = records.find((record) => String(record.recordStatus || record.status || '') === 'CONFIRMED') || records[0]
        if (active) this.executionRecordId = idOf(active, 'recordId', 'id')
        return records
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处置记录加载失败'
        ElMessage.error(this.error)
        return []
      }
    },
    async correctExecutionRecord(taskId?: string, executionContent = '处置记录已复核更正。') {
      const id = taskId || this.selectedTreatmentTaskId
      if (!id) {
        ElMessage.warning('暂无处置任务')
        return null
      }
      if (!executionContent.trim()) {
        ElMessage.warning('请先填写更正后的处置记录')
        return null
      }
      this.setAction('correctExecutionRecord', true)
      try {
        let recordId = this.executionRecordId
        if (!recordId) {
          const records = await this.loadExecutionRecords(id)
          const active = records.find((record) => String(record.recordStatus || record.status || '') === 'CONFIRMED') || records[0]
          recordId = active ? idOf(active, 'recordId', 'id') : ''
        }
        if (!recordId) {
          ElMessage.warning('请先保存处置执行记录')
          return null
        }
        const record = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.treatmentExecutionRecordCorrect.replace('{recordId}', recordId),
          data: {
            executionContent,
            materialsUsed: '按更正后的处置记录登记',
            reason: '执行人员复核后更正记录内容',
          },
        })
        this.executionRecordId = idOf(record, 'recordId', 'id')
        ElMessage.success('处置记录已更正')
        return record
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处置记录更正失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('correctExecutionRecord', false)
      }
    },
    async resolveManualReview(taskId?: string) {
      const id = taskId || this.selectedTreatmentTaskId
      if (!id) {
        ElMessage.warning('暂无处置任务')
        return null
      }
      this.setAction('manualReview', true)
      try {
        const review = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.treatmentManualReviewResolve.replace('{taskId}', id),
          data: {
            resolution: 'MANUAL_REVIEW_PASSED',
            reason: '处置执行记录、费用状态与患者反馈已人工复核闭合',
            financialReference: 'treatment-desk',
            allowArchive: true,
          },
        })
        await this.loadTreatmentTasks()
        ElMessage.success('处置人工复核已闭合')
        return review
      } catch (error) {
        this.error = error instanceof Error ? error.message : '人工复核闭合失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('manualReview', false)
      }
    },
    async completeTreatment(taskId?: string, summary = '处置完成，患者无明显不适。') {
      const id = taskId || this.selectedTreatmentTaskId
      if (!id) {
        ElMessage.warning('暂无处置任务')
        return null
      }
      this.setAction('completeTreatment', true)
      try {
        const task = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.treatmentComplete.replace('{taskId}', id),
          data: { executionSummary: summary, materialsUsed: '门诊材料按处置记录扣减' },
        })
        await this.loadTreatmentTasks()
        ElMessage.success('处置已完成并通知门诊医生')
        return task
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处置完成失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('completeTreatment', false)
      }
    },
  },
})
