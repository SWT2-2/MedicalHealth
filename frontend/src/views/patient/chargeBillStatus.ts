import type { ChargeBill } from '@/api/types'

const paidChargeBillStatuses = new Set(['PAID', 'PAID_SUCCESS', 'SETTLED'])
const payableChargeBillStatuses = new Set(['UNPAID', 'PENDING', 'PENDING_PAYMENT', 'TO_PAY', 'WAITING_PAY', 'CREATED'])

function normalizedChargeBillStatus(row: ChargeBill) {
  return row.status?.trim().toUpperCase()
}

export function isChargeBillPaid(row: ChargeBill) {
  const status = normalizedChargeBillStatus(row)
  return Boolean(row.paidAt) || Boolean(status && paidChargeBillStatuses.has(status))
}

export function isChargeBillPayable(row: ChargeBill) {
  const status = normalizedChargeBillStatus(row)
  return !isChargeBillPaid(row) && Boolean(status && payableChargeBillStatuses.has(status))
}

export function chargeBillStatusLabel(row: ChargeBill) {
  if (isChargeBillPaid(row)) return '已支付'
  if (isChargeBillPayable(row)) return '待支付'
  return row.status || '-'
}
