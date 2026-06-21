import { describe, expect, it } from 'vitest'
import type { ChargeBill } from '@/api/types'
import { chargeBillStatusLabel, isChargeBillPaid, isChargeBillPayable } from '../chargeBillStatus'

function bill(overrides: Partial<ChargeBill>): ChargeBill {
  return {
    id: overrides.id ?? 'bill',
    businessType: overrides.businessType,
    status: overrides.status,
    paidAt: overrides.paidAt,
  }
}

describe('patient charge bill status helpers', () => {
  it('marks all supported pending statuses as payable', () => {
    for (const status of ['UNPAID', 'PENDING', 'PENDING_PAYMENT', 'TO_PAY', 'WAITING_PAY', 'CREATED']) {
      const row = bill({ status })

      expect(isChargeBillPayable(row)).toBe(true)
      expect(isChargeBillPaid(row)).toBe(false)
      expect(chargeBillStatusLabel(row)).toBe('待支付')
    }
  })

  it('decides payment action by bill status instead of business type', () => {
    const payableBills = [
      bill({ id: 'exam', businessType: 'EXAMINATION', status: 'UNPAID' }),
      bill({ id: 'treatment', businessType: 'TREATMENT', status: 'PENDING_PAYMENT' }),
      bill({ id: 'prescription', businessType: 'PRESCRIPTION', status: 'CREATED' }),
    ]

    expect(payableBills.map((row) => isChargeBillPayable(row))).toEqual([true, true, true])
  })

  it('marks paid bills by paid status or paidAt and hides payment action', () => {
    const paidByStatus = bill({ status: 'PAID', businessType: 'PRESCRIPTION' })
    const paidByTime = bill({ status: 'UNPAID', paidAt: '2026-06-21T12:30:00Z' })

    expect(isChargeBillPaid(paidByStatus)).toBe(true)
    expect(isChargeBillPayable(paidByStatus)).toBe(false)
    expect(chargeBillStatusLabel(paidByStatus)).toBe('已支付')
    expect(isChargeBillPaid(paidByTime)).toBe(true)
    expect(isChargeBillPayable(paidByTime)).toBe(false)
    expect(chargeBillStatusLabel(paidByTime)).toBe('已支付')
  })

  it('keeps unknown statuses non-payable and preserves the backend label', () => {
    const row = bill({ status: 'REVIEWING', businessType: 'TREATMENT' })

    expect(isChargeBillPaid(row)).toBe(false)
    expect(isChargeBillPayable(row)).toBe(false)
    expect(chargeBillStatusLabel(row)).toBe('REVIEWING')
  })
})
