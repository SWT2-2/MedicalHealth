import { defineStore } from 'pinia'

interface TreatmentState {
  taskId?: string | number
  taskStatus: string
  executionRecordIds: Array<string | number>
  manualReviewStatus?: string
}

export const useTreatmentStore = defineStore('treatmentDomain', {
  state: (): TreatmentState => ({
    taskStatus: 'WAITING',
    executionRecordIds: [],
  }),
  actions: {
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
