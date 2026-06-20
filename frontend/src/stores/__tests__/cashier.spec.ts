import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useCashierStore } from '../cashier'
import { billingJourneyApi } from '@/api/modules'

vi.mock('@/api/modules', () => ({
  billingJourneyApi: {
    listAvailableSchedules: vi.fn(async () => [{
      scheduleId: 'sch1',
      doctorProfileId: 'doc1',
      staffId: 'staff1',
      doctorName: '王医生',
      departmentId: 'dep1',
      departmentName: '呼吸内科',
      scheduleDate: '2026-06-20',
      timeSlot: 'MORNING',
      registrationFee: 25,
    }]),
    createOfflineRegistration: vi.fn(async (payload) => ({
      id: 'reg1',
      status: 'WAITING_PAYMENT',
      paymentStatus: 'UNPAID',
      chargeBillId: 'bill1',
      ...payload,
    })),
    cancelOfflineRegistration: vi.fn(async (registrationId) => ({
      id: registrationId,
      status: 'CANCELLED',
      paymentStatus: 'CANCELLED',
    })),
    getBill: vi.fn(async (chargeBillId) => ({
      id: chargeBillId,
      status: 'UNPAID',
      totalAmount: 25,
    })),
    createSettlement: vi.fn(async (settlementDate) => ({
      id: 'st1',
      settlementDate,
      status: 'GENERATED',
      totalPaidAmount: 128,
      refundCount: 1,
    })),
    confirmSettlementAdjustment: vi.fn(async (settlementId) => ({
      id: settlementId,
      status: 'GENERATED',
      adjustmentReason: 'balanced',
    })),
    confirmSettlement: vi.fn(async (settlementId) => ({
      id: settlementId,
      status: 'CONFIRMED',
    })),
    exportSettlement: vi.fn(async (settlementId) => ({
      id: settlementId,
      status: 'CONFIRMED',
      exportFormat: 'CSV',
      exportCount: 1,
    })),
    getSettlement: vi.fn(async (settlementId) => ({
      id: settlementId,
      status: 'CONFIRMED',
      totalPaidAmount: 128,
      refundCount: 1,
      invoiceCount: 1,
    })),
    listSettlements: vi.fn(async () => [{
      id: 'st1',
      settlementDate: '2026-06-20',
      status: 'CONFIRMED',
      totalPaidAmount: 128,
      refundCount: 1,
      exportCount: 1,
    }]),
  },
}))

describe('cashier store settlement query flow', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('queries the settlement after confirmation and export', async () => {
    const store = useCashierStore()

    await store.runSettlementFlow()

    expect(billingJourneyApi.createSettlement).toHaveBeenCalled()
    expect(billingJourneyApi.confirmSettlementAdjustment).toHaveBeenCalledWith('st1')
    expect(billingJourneyApi.confirmSettlement).toHaveBeenCalledWith('st1')
    expect(billingJourneyApi.exportSettlement).toHaveBeenCalledWith('st1')
    expect(billingJourneyApi.getSettlement).toHaveBeenCalledWith('st1')
    expect(billingJourneyApi.listSettlements).toHaveBeenCalledWith(expect.objectContaining({
      dateFrom: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
      dateTo: expect.stringMatching(/^\d{4}-\d{2}-\d{2}$/),
    }))
    expect(store.settlement?.exportFormat).toBe('CSV')
    expect(store.settlementDetail?.status).toBe('CONFIRMED')
    expect(store.settlementDetail?.totalPaidAmount).toBe(128)
    expect(store.settlements).toHaveLength(1)
    expect(store.lastAction).toBe('settlement')
  })

  it('creates and cancels offline registration for cashier workbench', async () => {
    const store = useCashierStore()
    store.offlineRegistrationForm.patientId = '700001'
    store.offlineRegistrationForm.doctorProfileId = 'doc1'

    await store.runOfflineRegistrationFlow()

    expect(billingJourneyApi.listAvailableSchedules).toHaveBeenCalledWith('doc1')
    expect(billingJourneyApi.createOfflineRegistration).toHaveBeenCalledWith(expect.objectContaining({
      patientId: 700001,
      scheduleId: 'sch1',
      doctorProfileId: 'doc1',
      doctorStaffId: 'staff1',
    }))
    expect(billingJourneyApi.getBill).toHaveBeenCalledWith('bill1')
    expect(store.offlineRegistrationId).toBe('reg1')
    expect(store.chargeBillId).toBe('bill1')

    await store.cancelOfflineRegistration()

    expect(billingJourneyApi.cancelOfflineRegistration).toHaveBeenCalledWith('reg1', '收费员线下退号')
    expect(store.cancelledRegistrationId).toBe('reg1')
    expect(store.offlineRegistration?.status).toBe('CANCELLED')
  })
})
