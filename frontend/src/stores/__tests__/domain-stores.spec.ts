import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useAiStore } from '../ai'
import { useBillingPaymentStore } from '../billingPayment'
import { usePharmacyStore } from '../pharmacy'
import { usePrescriptionTemplateStore } from '../prescriptionTemplate'
import { useRegistrationQueueStore } from '../registrationQueue'
import { useTreatmentStore } from '../treatment'
import { useVisitEncounterStore } from '../visitEncounter'

vi.mock('@/api/modules', () => ({
  pharmacyJourneyApi: {
    createInventory: vi.fn(async (payload) => ({ id: 'inv1', ...payload })),
  },
}))

describe('domain stores state coverage', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  it('tracks registration and queue ids through payment and acceptance', () => {
    const store = useRegistrationQueueStore()
    store.captureRegistration({ patientId: 'p1', registrationId: 'r1', chargeBillId: 'b1' })
    store.markPaid('q1')
    store.markAccepted()

    expect(store.registrationId).toBe('r1')
    expect(store.chargeBillId).toBe('b1')
    expect(store.queueTicketId).toBe('q1')
    expect(store.queueStatus).toBe('ACCEPTED')
  })

  it('tracks visit encounter diagnosis, orders, and archive state', () => {
    const store = useVisitEncounterStore()
    store.acceptVisit('v1', 'p1')
    store.saveDiagnosis('acute URI')
    store.addMedicalOrder('o1')
    store.archive('mr1')

    expect(store.visitCaseId).toBe('v1')
    expect(store.diagnosis).toBe('acute URI')
    expect(store.medicalOrderIds).toEqual(['o1'])
    expect(store.archiveStatus).toBe('ARCHIVED')
  })

  it('tracks prescription template, AI review, and confirmation state', () => {
    const store = usePrescriptionTemplateStore()
    store.applyTemplate('tpl1')
    store.bindPrescription('rx1')
    store.bindAiReview('ai1')
    store.confirm()

    expect(store.templateId).toBe('tpl1')
    expect(store.prescriptionId).toBe('rx1')
    expect(store.aiReviewId).toBe('ai1')
    expect(store.prescriptionStatus).toBe('CONFIRMED')
  })

  it('tracks treatment execution and manual review state', () => {
    const store = useTreatmentStore()
    store.accept('trt1')
    store.start()
    store.addExecutionRecord('rec1')
    store.complete()
    store.resolveManualReview()

    expect(store.taskId).toBe('trt1')
    expect(store.taskStatus).toBe('COMPLETED')
    expect(store.executionRecordIds).toEqual(['rec1'])
    expect(store.manualReviewStatus).toBe('RESOLVED')
  })

  it('tracks billing payment, invoice, refund, and settlement state', () => {
    const store = useBillingPaymentStore()
    store.bindBill('cb1')
    store.markPaid('pay1')
    store.bindInvoice('inv1')
    store.bindRefund('rf1')
    store.bindSettlement('st1')

    expect(store.chargeBillId).toBe('cb1')
    expect(store.paymentRecordId).toBe('pay1')
    expect(store.invoiceId).toBe('inv1')
    expect(store.refundId).toBe('rf1')
    expect(store.settlementId).toBe('st1')
  })

  it('keeps pharmacy store inventory and return state available for role pages', async () => {
    const store = usePharmacyStore()
    store.selectedOrder = { id: 'd1', status: 'DISPENSED', returnStatus: 'NONE' }
    store.returnRecord = { id: 'ret1', status: 'RETURNED', refundRecordId: 'rf1' }
    await store.saveInventory()

    expect(store.dispenseOrderId).toBe('d1')
    expect(store.returnId).toBe('ret1')
    expect(store.refundRecordId).toBe('rf1')
    expect(store.inventory.length).toBeGreaterThan(0)
  })

  it('tracks AI streaming, RAG, completion, and degraded failure state', () => {
    const store = useAiStore()
    store.start('MEDICAL_RECORD_DRAFT', 's1')
    store.appendChunk('chunk')
    store.complete({ aiRecordId: 'ai1', promptVersion: 'v1', ragHit: true })

    expect(store.streaming).toBe(false)
    expect(store.content).toBe('chunk')
    expect(store.aiRecordId).toBe('ai1')
    expect(store.ragHit).toBe(true)

    store.start('TRIAGE')
    store.fail()
    expect(store.status).toBe('FAILED')
    expect(store.degraded).toBe(true)
  })
})
