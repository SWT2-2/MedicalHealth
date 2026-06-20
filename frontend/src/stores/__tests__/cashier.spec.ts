import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useCashierStore } from '../cashier'
import { billingJourneyApi } from '@/api/modules'

vi.mock('@/api/modules', () => ({
  billingJourneyApi: {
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
    expect(store.settlement?.exportFormat).toBe('CSV')
    expect(store.settlementDetail?.status).toBe('CONFIRMED')
    expect(store.settlementDetail?.totalPaidAmount).toBe(128)
    expect(store.lastAction).toBe('settlement')
  })
})
