import { defineStore } from 'pinia'
import { billingJourneyApi } from '@/api/modules'
import type { ChargeBill, InvoiceRecord, PaymentRecord, RefundRecord, SettlementRecord } from '@/api/types'

interface CashierState {
  loading: boolean
  bills: ChargeBill[]
  selectedBill?: ChargeBill
  payment?: PaymentRecord
  refunds: RefundRecord[]
  approvedRefund?: RefundRecord
  rejectedRefund?: RefundRecord
  manualClosedRefund?: RefundRecord
  invoice?: InvoiceRecord
  invoices: InvoiceRecord[]
  settlement?: SettlementRecord
  settlementDetail?: SettlementRecord
  lastAction?: string
}

export const useCashierStore = defineStore('cashier', {
  state: (): CashierState => ({
    loading: false,
    bills: [],
    refunds: [],
    invoices: [],
  }),
  getters: {
    chargeBillId: (state) => state.selectedBill?.id,
    billStatus: (state) => state.selectedBill?.status ?? '-',
    paymentRecordId: (state) => state.payment?.paymentRecordId,
    refundId: (state) => state.approvedRefund?.id,
    invoiceId: (state) => state.invoice?.id,
    settlementId: (state) => state.settlement?.id,
  },
  actions: {
    async load() {
      this.loading = true
      try {
        this.bills = await billingJourneyApi.listBills()
        this.selectedBill = this.bills[0]
        if (this.selectedBill) {
          this.selectedBill = await billingJourneyApi.getBill(this.selectedBill.id)
        }
        this.lastAction = 'load'
      } finally {
        this.loading = false
      }
    },
    async runPaymentInvoiceFlow() {
      if (!this.selectedBill) {
        await this.load()
      }
      if (!this.selectedBill) throw new Error('missing charge bill')
      this.loading = true
      try {
        this.payment = await billingJourneyApi.pay(this.selectedBill.id)
        this.selectedBill = {
          ...this.selectedBill,
          status: 'PAID',
          paidAmount: this.payment.amount,
          paidAt: this.payment.paidAt,
        }
        this.invoice = await billingJourneyApi.issueInvoice(this.selectedBill.id)
        this.invoices = await billingJourneyApi.listInvoices(this.selectedBill.id)
        this.invoice = await billingJourneyApi.reprintInvoice(this.invoice.id)
        this.lastAction = 'payment-invoice'
      } finally {
        this.loading = false
      }
    },
    async runRefundFlow() {
      if (!this.selectedBill) throw new Error('missing charge bill')
      this.loading = true
      try {
        const applied = await billingJourneyApi.applyRefund(this.selectedBill.id)
        this.approvedRefund = await billingJourneyApi.approveRefund(applied.id)
        const rejectApplied = await billingJourneyApi.applyRefund(this.selectedBill.id, 1)
        this.rejectedRefund = await billingJourneyApi.rejectRefund(rejectApplied.id)
        const failedApplied = await billingJourneyApi.applyRefund(this.selectedBill.id, 1)
        const failed = await billingJourneyApi.approveRefund(failedApplied.id, true)
        this.manualClosedRefund = await billingJourneyApi.manualCloseRefund(failed.id)
        this.refunds = await billingJourneyApi.listRefunds(this.selectedBill.id)
        this.lastAction = 'refund'
      } finally {
        this.loading = false
      }
    },
    async runSettlementFlow() {
      this.loading = true
      try {
        const today = new Date().toISOString().slice(0, 10)
        this.settlement = await billingJourneyApi.createSettlement(today)
        this.settlement = await billingJourneyApi.confirmSettlementAdjustment(this.settlement.id)
        this.settlement = await billingJourneyApi.confirmSettlement(this.settlement.id)
        this.settlement = await billingJourneyApi.exportSettlement(this.settlement.id)
        this.settlementDetail = await billingJourneyApi.getSettlement(this.settlement.id)
        this.lastAction = 'settlement'
      } finally {
        this.loading = false
      }
    },
  },
})
