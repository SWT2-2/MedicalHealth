import { defineStore } from 'pinia'

interface PrescriptionTemplateState {
  templateId?: string | number
  prescriptionId?: string | number
  aiReviewId?: string | number
  prescriptionStatus: string
}

export const usePrescriptionTemplateStore = defineStore('prescriptionTemplate', {
  state: (): PrescriptionTemplateState => ({ prescriptionStatus: 'EMPTY' }),
  actions: {
    applyTemplate(templateId: string | number) {
      this.templateId = templateId
      this.prescriptionStatus = 'DRAFT'
    },
    bindPrescription(prescriptionId: string | number) {
      this.prescriptionId = prescriptionId
      this.prescriptionStatus = 'CREATED'
    },
    bindAiReview(aiReviewId: string | number) {
      this.aiReviewId = aiReviewId
      this.prescriptionStatus = 'AI_REVIEWED'
    },
    confirm() {
      this.prescriptionStatus = 'CONFIRMED'
    },
  },
})
