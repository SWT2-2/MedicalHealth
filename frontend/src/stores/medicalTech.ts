import { defineStore } from 'pinia'
import { medicalTechJourneyApi } from '@/api/modules'
import type { AiPreliminaryReport, FinalResult, ImageAiAnalysis, MedicalTechTask, RoleCode } from '@/api/types'

type MedicalTechTaskKind = 'EXAMINATION' | 'LAB_TEST'

function taskTypeForRole(role: RoleCode): MedicalTechTaskKind | undefined {
  if (role === 'EXAM_DOCTOR') return 'EXAMINATION'
  if (role === 'LAB_DOCTOR') return 'LAB_TEST'
  return undefined
}

interface MedicalTechState {
  loading: boolean
  taskType: MedicalTechTaskKind
  tasks: MedicalTechTask[]
  mine: MedicalTechTask[]
  selectedTask?: MedicalTechTask
  aiReport?: AiPreliminaryReport
  imageAnalysis?: ImageAiAnalysis
  finalResult?: FinalResult
  aiReportDraft: string
  aiReportReviewComment: string
  imageFindingDraft: string
  imageOverlayDraft: string
  imageReviewComment: string
  finalResultDraft: string
  finalConclusionDraft: string
  lastAction?: string
}

export const useMedicalTechStore = defineStore('medicalTech', {
  state: (): MedicalTechState => ({
    loading: false,
    taskType: 'EXAMINATION',
    tasks: [],
    mine: [],
    aiReportDraft: 'AI 初报内容与任务表现基本一致，建议采纳并进入终报。',
    aiReportReviewComment: '已复核 AI 初报，未发现明显不一致。',
    imageFindingDraft: '影像复核：未见明显急性异常征象。',
    imageOverlayDraft: '{"checksum":"reviewed-by-tech","boxes":[{"x":120,"y":96,"w":240,"h":180}]}',
    imageReviewComment: '已核对影像叠加框和结论。',
    finalResultDraft: '检查/检验执行完成，AI 初报与人工复核一致，未见明显急性异常。',
    finalConclusionDraft: '未见明显急性异常',
  }),
  getters: {
    isExamination: (state) => state.taskType === 'EXAMINATION',
    taskId: (state) => state.selectedTask?.id,
    taskStatus: (state) => state.selectedTask?.status ?? '-',
    aiReportId: (state) => state.aiReport?.id,
    aiReportStatus: (state) => state.aiReport?.status ?? '-',
    imageAnalysisId: (state) => state.imageAnalysis?.id,
    imageReviewStatus: (state) => state.imageAnalysis?.reviewStatus ?? '-',
    imageOverlayBoxes: (state) => {
      const overlay = state.imageAnalysis?.overlayJson ?? state.imageOverlayDraft
      try {
        const parsed = JSON.parse(overlay || '{}') as { boxes?: Array<{ x?: number; y?: number; w?: number; h?: number }> }
        return (parsed.boxes ?? []).map((box) => ({
          left: `${Math.max(0, Math.min(100, ((box.x ?? 0) / 480) * 100))}%`,
          top: `${Math.max(0, Math.min(100, ((box.y ?? 0) / 360) * 100))}%`,
          width: `${Math.max(5, Math.min(100, ((box.w ?? 80) / 480) * 100))}%`,
          height: `${Math.max(5, Math.min(100, ((box.h ?? 80) / 360) * 100))}%`,
        }))
      } catch {
        return []
      }
    },
    finalResultId: (state) => state.finalResult?.id,
  },
  actions: {
    async load(taskType: MedicalTechTaskKind = this.taskType) {
      this.loading = true
      try {
        this.taskType = taskType
        this.aiReport = undefined
        this.imageAnalysis = undefined
        this.finalResult = undefined
        this.tasks = await medicalTechJourneyApi.listByType(taskType)
        this.mine = this.tasks
        this.selectedTask = this.tasks[0]
        this.lastAction = 'load'
      } finally {
        this.loading = false
      }
    },
    async loadForRole(role: RoleCode) {
      await this.load(taskTypeForRole(role) ?? this.taskType)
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
        this.aiReport = await medicalTechJourneyApi.reviewAiReport(this.aiReport.id, {
          action: this.aiReportDraft.trim() ? 'MODIFY' : 'ADOPT',
          approved: true,
          modifiedReportContent: this.aiReportDraft.trim() || undefined,
          reviewComment: this.aiReportReviewComment.trim() || '已完成人工复核',
        })
        if (this.selectedTask.taskType === 'EXAMINATION') {
          this.imageAnalysis = await medicalTechJourneyApi.requestImageAnalysis(this.selectedTask.id)
          this.imageAnalysis = await medicalTechJourneyApi.reviewImageAnalysis(this.imageAnalysis.id, {
            action: this.imageFindingDraft.trim() || this.imageOverlayDraft.trim() ? 'MODIFY' : 'ADOPT',
            modifiedFindingText: this.imageFindingDraft.trim() || undefined,
            modifiedOverlayJson: this.imageOverlayDraft.trim() || undefined,
            reviewComment: this.imageReviewComment.trim() || '已完成影像 AI 复核',
            version: 0,
          })
        } else {
          this.imageAnalysis = undefined
        }
        this.lastAction = 'ai-review'
      } finally {
        this.loading = false
      }
    },
    async runFinalResult() {
      if (!this.selectedTask) throw new Error('missing medical tech task')
      this.loading = true
      try {
        const resultContent = this.finalResultDraft.trim() || '检查/检验执行完成，结果已人工确认。'
        this.selectedTask = await medicalTechJourneyApi.complete(this.selectedTask.id, resultContent)
        this.finalResult = await medicalTechJourneyApi.confirmFinalResult(this.selectedTask.id, {
          resultContent,
          conclusion: this.finalConclusionDraft.trim() || undefined,
        })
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
