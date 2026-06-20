import { defineStore } from 'pinia'

interface RegistrationQueueState {
  patientId?: string | number
  registrationId?: string | number
  chargeBillId?: string | number
  queueTicketId?: string | number
  queueStatus: string
}

export const useRegistrationQueueStore = defineStore('registrationQueue', {
  state: (): RegistrationQueueState => ({ queueStatus: 'EMPTY' }),
  actions: {
    captureRegistration(payload: Partial<RegistrationQueueState>) {
      this.patientId = payload.patientId ?? this.patientId
      this.registrationId = payload.registrationId ?? this.registrationId
      this.chargeBillId = payload.chargeBillId ?? this.chargeBillId
      this.queueTicketId = payload.queueTicketId ?? this.queueTicketId
      this.queueStatus = payload.queueStatus ?? this.queueStatus
    },
    markPaid(queueTicketId: string | number) {
      this.queueTicketId = queueTicketId
      this.queueStatus = 'WAITING'
    },
    markAccepted() {
      this.queueStatus = 'ACCEPTED'
    },
  },
})
