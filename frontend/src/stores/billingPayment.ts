import { defineStore } from 'pinia'

interface BillingPaymentState {
  chargeBillId?: string | number
  paymentRecordId?: string | number
  invoiceId?: string | number
  refundId?: string | number
  settlementId?: string | number
  billStatus: string
}

export const useBillingPaymentStore = defineStore('billingPayment', {
  state: (): BillingPaymentState => ({ billStatus: 'UNPAID' }),
  actions: {
    bindBill(chargeBillId: string | number) {
      this.chargeBillId = chargeBillId
      this.billStatus = 'UNPAID'
    },
    markPaid(paymentRecordId: string | number) {
      this.paymentRecordId = paymentRecordId
      this.billStatus = 'PAID'
    },
    bindInvoice(invoiceId: string | number) {
      this.invoiceId = invoiceId
    },
    bindRefund(refundId: string | number) {
      this.refundId = refundId
      this.billStatus = 'REFUNDING'
    },
    bindSettlement(settlementId: string | number) {
      this.settlementId = settlementId
    },
  },
})
