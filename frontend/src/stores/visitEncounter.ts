import { defineStore } from 'pinia'

interface VisitEncounterState {
  visitCaseId?: string | number
  patientId?: string | number
  encounterStatus: string
  diagnosis?: string
  medicalOrderIds: Array<string | number>
  medicalRecordId?: string | number
  archiveStatus?: string
}

export const useVisitEncounterStore = defineStore('visitEncounter', {
  state: (): VisitEncounterState => ({
    encounterStatus: 'WAITING',
    medicalOrderIds: [],
  }),
  actions: {
    acceptVisit(visitCaseId: string | number, patientId?: string | number) {
      this.visitCaseId = visitCaseId
      this.patientId = patientId
      this.encounterStatus = 'ACCEPTED'
    },
    saveDiagnosis(diagnosis: string) {
      this.diagnosis = diagnosis
      this.encounterStatus = 'DIAGNOSED'
    },
    addMedicalOrder(orderId: string | number) {
      this.medicalOrderIds.push(orderId)
    },
    archive(recordId: string | number) {
      this.medicalRecordId = recordId
      this.archiveStatus = 'ARCHIVED'
    },
  },
})
