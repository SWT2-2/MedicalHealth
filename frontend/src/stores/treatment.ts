import { defineStore } from 'pinia'
import { treatmentJourneyApi } from '@/api/modules'
import type { TreatmentExecutionRecord, TreatmentManualReview, TreatmentTask } from '@/api/types'

interface TreatmentState {
  loading: boolean
  tasks: TreatmentTask[]
  mine: TreatmentTask[]
  selectedTask?: TreatmentTask
  executionRecords: TreatmentExecutionRecord[]
  selectedRecord?: TreatmentExecutionRecord
  manualReviews: TreatmentManualReview[]
  executionContent: string
  materialsUsed: string
  completionSummary: string
  correctionContent: string
  correctionMaterials: string
  correctionReason: string
  manualResolution: string
  manualReason: string
  manualFinancialReference: string
  manualAllowArchive: boolean
  taskId?: string | number
  taskStatus: string
  executionRecordIds: Array<string | number>
  manualReviewStatus?: string
  lastAction?: string
}

export const useTreatmentStore = defineStore('treatmentDomain', {
  state: (): TreatmentState => ({
    loading: false,
    tasks: [],
    mine: [],
    executionRecords: [],
    manualReviews: [],
    executionContent: '完成雾化/换药等门诊处置，过程平稳，患者无明显不适。',
    materialsUsed: '雾化面罩 1 个；生理盐水 1 支',
    completionSummary: '处置已执行完成，材料已核对，执行记录已确认。',
    correctionContent: '更正后的处置执行记录：材料批号和执行过程已复核。',
    correctionMaterials: '雾化面罩 1 个；生理盐水 1 支',
    correctionReason: '补充材料批号或修正执行记录描述',
    manualResolution: '人工复核通过并闭合处置任务',
    manualReason: '费用、执行和归档状态已核对一致',
    manualFinancialReference: 'TREATMENT-MANUAL-CLOSE',
    manualAllowArchive: true,
    taskStatus: 'WAITING',
    executionRecordIds: [],
  }),
  getters: {
    selectedTaskId: (state) => state.selectedTask?.id ?? state.taskId,
    selectedTaskStatus: (state) => state.selectedTask?.status ?? state.taskStatus,
    selectedRecordId: (state) => state.selectedRecord?.id ?? state.executionRecordIds.at(-1),
    manualReviewId: (state) => state.manualReviews[0]?.id,
  },
  actions: {
    async load() {
      this.loading = true
      try {
        this.tasks = await treatmentJourneyApi.listByType('TREATMENT')
        this.mine = await treatmentJourneyApi.listMine()
        this.selectedTask = this.tasks[0] ?? this.mine[0]
        this.taskId = this.selectedTask?.id
        this.taskStatus = this.selectedTask?.status ?? 'WAITING'
        if (this.selectedTask) {
          await this.refreshRecords(this.selectedTask.id)
        }
        this.lastAction = 'load'
      } finally {
        this.loading = false
      }
    },
    async refreshRecords(taskId: string | number) {
      this.executionRecords = await treatmentJourneyApi.listExecutionRecords(taskId)
      this.manualReviews = await treatmentJourneyApi.listManualReviews(taskId)
      this.selectedRecord = this.executionRecords[0] ?? this.selectedRecord
      this.executionRecordIds = this.executionRecords.map((record) => record.id)
      if (this.manualReviews.length) {
        this.manualReviewStatus = 'RESOLVED'
      }
    },
    async selectTask(task: TreatmentTask) {
      this.selectedTask = task
      this.taskId = task.id
      this.taskStatus = task.status ?? 'WAITING'
      await this.refreshRecords(task.id)
    },
    async runTaskLifecycle() {
      if (!this.selectedTask) {
        await this.load()
      }
      if (!this.selectedTask) throw new Error('missing treatment task')
      this.loading = true
      try {
        const taskId = this.selectedTask.id
        if (this.selectedTask.status === 'CREATED' || !this.selectedTask.status) {
          this.selectedTask = await treatmentJourneyApi.accept(taskId)
        }
        if (this.selectedTask.status === 'ACCEPTED') {
          this.selectedTask = await treatmentJourneyApi.start(taskId)
        }
        this.taskId = this.selectedTask.id
        this.taskStatus = this.selectedTask.status ?? 'IN_PROGRESS'
        this.lastAction = 'task-lifecycle'
      } finally {
        this.loading = false
      }
    },
    async createExecutionRecordFromDraft() {
      if (!this.selectedTask) throw new Error('missing treatment task')
      this.loading = true
      try {
        const record = await treatmentJourneyApi.createExecutionRecord(this.selectedTask.id, {
          executionContent: this.executionContent.trim() || '处置已执行，记录由处置人员确认。',
          materialsUsed: this.materialsUsed.trim() || undefined,
        })
        this.selectedRecord = record
        this.executionRecords = [record, ...this.executionRecords]
        this.executionRecordIds = this.executionRecords.map((item) => item.id)
        this.lastAction = 'execution-record'
      } finally {
        this.loading = false
      }
    },
    async completeFromDraft() {
      if (!this.selectedTask) throw new Error('missing treatment task')
      this.loading = true
      try {
        this.selectedTask = await treatmentJourneyApi.complete(this.selectedTask.id, {
          executionSummary: this.completionSummary.trim() || this.executionContent.trim() || '处置已执行完成。',
          materialsUsed: this.materialsUsed.trim() || undefined,
        })
        this.taskId = this.selectedTask.id
        this.taskStatus = this.selectedTask.status ?? 'COMPLETED'
        await this.refreshRecords(this.selectedTask.id)
        this.lastAction = 'complete'
      } finally {
        this.loading = false
      }
    },
    async correctSelectedRecord() {
      if (!this.selectedRecordId) throw new Error('missing treatment execution record')
      this.loading = true
      try {
        const record = await treatmentJourneyApi.correctExecutionRecord(this.selectedRecordId, {
          executionContent: this.correctionContent.trim() || this.executionContent.trim() || '处置执行记录已更正。',
          materialsUsed: this.correctionMaterials.trim() || this.materialsUsed.trim() || undefined,
          reason: this.correctionReason.trim() || '人工更正处置执行记录',
        })
        this.selectedRecord = record
        this.executionRecords = [record, ...this.executionRecords]
        this.executionRecordIds = this.executionRecords.map((item) => item.id)
        this.lastAction = 'correct-record'
      } finally {
        this.loading = false
      }
    },
    async resolveManualReviewFromDraft() {
      if (!this.selectedTask) throw new Error('missing treatment task')
      this.loading = true
      try {
        const review = await treatmentJourneyApi.resolveManualReview(this.selectedTask.id, {
          resolution: this.manualResolution.trim() || '人工复核闭合',
          reason: this.manualReason.trim() || '人工核对处置、费用与归档状态',
          financialReference: this.manualFinancialReference.trim() || undefined,
          allowArchive: this.manualAllowArchive,
        })
        this.manualReviews = [review, ...this.manualReviews]
        this.manualReviewStatus = 'RESOLVED'
        this.selectedTask = {
          ...this.selectedTask,
          status: 'MANUAL_CLOSED',
        }
        this.taskStatus = 'MANUAL_CLOSED'
        this.lastAction = 'manual-review'
      } finally {
        this.loading = false
      }
    },
    accept(taskId: string | number) {
      this.taskId = taskId
      this.taskStatus = 'ACCEPTED'
    },
    start() {
      this.taskStatus = 'IN_PROGRESS'
    },
    addExecutionRecord(recordId: string | number) {
      this.executionRecordIds.push(recordId)
    },
    complete() {
      this.taskStatus = 'COMPLETED'
    },
    resolveManualReview() {
      this.manualReviewStatus = 'RESOLVED'
    },
  },
})
