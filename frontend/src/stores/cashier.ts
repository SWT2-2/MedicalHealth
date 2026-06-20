import { defineStore } from 'pinia'
import { billingJourneyApi } from '@/api/modules'
import type { ChargeBill, InvoiceRecord, PaymentRecord, RefundRecord, RegistrationRecord, ScheduleSnapshot, SettlementRecord } from '@/api/types'

interface CashierState {
  loading: boolean
  bills: ChargeBill[]
  selectedBill?: ChargeBill
  schedules: ScheduleSnapshot[]
  offlineRegistration?: RegistrationRecord
  cancelledRegistration?: RegistrationRecord
  payment?: PaymentRecord
  refunds: RefundRecord[]
  approvedRefund?: RefundRecord
  rejectedRefund?: RefundRecord
  manualClosedRefund?: RefundRecord
  invoice?: InvoiceRecord
  invoices: InvoiceRecord[]
  settlement?: SettlementRecord
  settlementDetail?: SettlementRecord
  settlements: SettlementRecord[]
  offlineRegistrationForm: {
    patientId: string
    doctorProfileId: string
    cancelReason: string
  }
  lastAction?: string
}

export const useCashierStore = defineStore('cashier', {
  state: (): CashierState => ({
    loading: false,
    bills: [],
    schedules: [],
    refunds: [],
    invoices: [],
    settlements: [],
    offlineRegistrationForm: {
      patientId: '700001',
      doctorProfileId: '1',
      cancelReason: '收费员线下退号',
    },
  }),
  getters: {
    chargeBillId: (state) => state.selectedBill?.id,
    billStatus: (state) => state.selectedBill?.status ?? '-',
    paymentRecordId: (state) => state.payment?.paymentRecordId,
    offlineRegistrationId: (state) => state.offlineRegistration?.id,
    cancelledRegistrationId: (state) => state.cancelledRegistration?.id,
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
    async runOfflineRegistrationFlow() {
      this.loading = true
      try {
        this.schedules = await billingJourneyApi.listAvailableSchedules(this.offlineRegistrationForm.doctorProfileId)
        const schedule = this.schedules[0]
        if (!schedule) throw new Error('missing available schedule')
        this.offlineRegistration = await billingJourneyApi.createOfflineRegistration({
          patientId: Number(this.offlineRegistrationForm.patientId),
          scheduleId: schedule.scheduleId,
          departmentId: schedule.departmentId,
          departmentName: schedule.departmentName,
          doctorProfileId: schedule.doctorProfileId,
          doctorStaffId: schedule.staffId,
          doctorName: schedule.doctorName,
          doctorTitle: '主任医师',
          appointmentDate: schedule.scheduleDate ?? schedule.appointmentDate,
          timeSlot: schedule.timeSlot,
          registrationFee: schedule.registrationFee ?? 0,
        })
        this.selectedBill = this.offlineRegistration.chargeBillId
          ? await billingJourneyApi.getBill(this.offlineRegistration.chargeBillId)
          : this.selectedBill
        this.lastAction = 'offline-registration'
      } finally {
        this.loading = false
      }
    },
    async cancelOfflineRegistration() {
      const registrationId = this.offlineRegistration?.id
      if (!registrationId) throw new Error('missing offline registration')
      this.loading = true
      try {
        this.cancelledRegistration = await billingJourneyApi.cancelOfflineRegistration(
          registrationId,
          this.offlineRegistrationForm.cancelReason,
        )
        this.offlineRegistration = this.cancelledRegistration
        this.lastAction = 'offline-registration-cancel'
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
        this.settlements = await billingJourneyApi.listSettlements({
          dateFrom: today,
          dateTo: today,
        })
        this.lastAction = 'settlement'
      } finally {
        this.loading = false
      }
    },
  },
})
