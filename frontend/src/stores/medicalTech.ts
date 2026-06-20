import { defineStore } from 'pinia'
import { medicalTechJourneyApi } from '@/api/modules'
import type { AiPreliminaryReport, FinalResult, ImageAiAnalysis, MedicalTechTask } from '@/api/types'

interface MedicalTechState {
  loading: boolean
  taskType: 'EXAMINATION' | 'LAB_TEST'
  tasks: MedicalTechTask[]
  mine: MedicalTechTask[]
  selectedTask?: MedicalTechTask
  aiReport?: AiPreliminaryReport
  imageAnalysis?: ImageAiAnalysis
  finalResult?: FinalResult
  lastAction?: string
}

export const useMedicalTechStore = defineStore('medicalTech', {
  state: (): MedicalTechState => ({
    loading: false,
    taskType: 'EXAMINATION',
    tasks: [],
    mine: [],
  }),
  getters: {
    taskId: (state) => state.selectedTask?.id,
    taskStatus: (state) => state.selectedTask?.status ?? '-',
    aiReportId: (state) => state.aiReport?.id,
    aiReportStatus: (state) => state.aiReport?.status ?? '-',
    imageAnalysisId: (state) => state.imageAnalysis?.id,
    imageReviewStatus: (state) => state.imageAnalysis?.reviewStatus ?? '-',
    finalResultId: (state) => state.finalResult?.id,
  },
  actions: {
    async load(taskType: 'EXAMINATION' | 'LAB_TEST' = this.taskType) {
      this.loading = true
      try {
        this.taskType = taskType
        this.tasks = await medicalTechJourneyApi.listByType(taskType)
        this.mine = await medicalTechJourneyApi.listMine()
        this.selectedTask = this.tasks[0] ?? this.mine[0]
        this.lastAction = 'load'
      } finally {
        this.loading = false
      }
    },
    async runTaskLifecycle() {
      if (!this.selectedTask) {
        await this.load('EXAMINATION')
      }
      if (!this.selectedTask) throw new Error('missing medical tech task')
      this.loading = true
      try {
        const taskId = this.selectedTask.id
        if (this.selectedTask.taskType === 'LAB_TEST') {
          this.selectedTask = await medicalTechJourneyApi.collectSample(taskId)
        }
        this.selectedTask = await medicalTechJourneyApi.accept(taskId)
        this.selectedTask = await medicalTechJourneyApi.start(taskId)
        this.lastAction = 'task-lifecycle'
      } finally {
        this.loading = false
      }
    },
    async runAiReview() {
      if (!this.selectedTask) throw new Error('missing medical tech task')
      this.loading = true
      try {
        this.aiReport = await medicalTechJourneyApi.generateAiReport(this.selectedTask.id)
        this.aiReport = await medicalTechJourneyApi.reviewAiReport(this.aiReport.id)
        this.imageAnalysis = await medicalTechJourneyApi.requestImageAnalysis(this.selectedTask.id)
        this.imageAnalysis = await medicalTechJourneyApi.reviewImageAnalysis(this.imageAnalysis.id)
        this.lastAction = 'ai-review'
      } finally {
        this.loading = false
      }
    },
    async runFinalResult() {
      if (!this.selectedTask) throw new Error('missing medical tech task')
      this.loading = true
      try {
        this.selectedTask = await medicalTechJourneyApi.complete(this.selectedTask.id, 'Image captured and AI review completed')
        this.finalResult = await medicalTechJourneyApi.confirmFinalResult(this.selectedTask.id)
        this.selectedTask = {
          ...this.selectedTask,
          status: 'FINAL_RESULT_CONFIRMED',
        }
        this.lastAction = 'final-result'
      } finally {
        this.loading = false
      }
    },
  },
})
