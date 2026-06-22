import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

export const useBillingPaymentStore = defineStore('billingPayment', {
  state: () => ({
    loading: false,
    actionLoading: {} as Record<string, boolean>,
    error: '',
    bills: [] as Array<Record<string, unknown>>,
    invoices: [] as Array<Record<string, unknown>>,
    refunds: [] as Array<Record<string, unknown>>,
    settlements: [] as Array<Record<string, unknown>>,
    selectedBillId: '',
    selectedInvoiceId: '',
    selectedRefundId: '',
    selectedSettlementId: '',
  }),
  getters: {
    activeBill(state) {
      return state.bills.find((item) => idOf(item, 'chargeBillId', 'id') === state.selectedBillId) || state.bills[0]
    },
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async loadBills() {
      this.loading = true
      try {
        const result = await apiRequest<Array<Record<string, unknown>>>({ method: 'get', url: apiPaths.chargeBills })
        this.bills = result
        if (!this.selectedBillId && result[0]) this.selectedBillId = idOf(result[0], 'chargeBillId', 'id')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '收费单加载失败'
      } finally {
        this.loading = false
      }
    },
    async payBill(chargeBillId?: string) {
      const id = chargeBillId || this.selectedBillId
      if (!id) {
        ElMessage.warning('暂无可收费单据')
        return null
      }
      this.setAction('pay', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.payChargeBill.replace('{chargeBillId}', id),
          data: { paymentMethod: 'SIMULATED_CASHIER', operatorSource: 'cashier-desk', traceId: localStorage.getItem('cloudclinic.traceId') || undefined },
        })
        await this.loadBills()
        ElMessage.success('模拟收费完成')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '收费失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('pay', false)
      }
    },
    async issueInvoice(chargeBillId?: string) {
      const id = chargeBillId || this.selectedBillId
      if (!id) {
        ElMessage.warning('暂无可开票单据')
        return null
      }
      this.setAction('invoice', true)
      try {
        const invoice = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.invoices.replace('{chargeBillId}', id),
          data: { operatorId: 'cashier-demo' },
        })
        this.selectedInvoiceId = idOf(invoice, 'invoiceId', 'id')
        this.invoices = [invoice, ...this.invoices]
        ElMessage.success('模拟发票已开具')
        return invoice
      } catch (error) {
        this.error = error instanceof Error ? error.message : '发票开具失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('invoice', false)
      }
    },
    async reprintInvoice(invoiceId?: string) {
      const id = invoiceId || this.selectedInvoiceId
      if (!id) {
        ElMessage.warning('暂无可补打发票')
        return null
      }
      this.setAction('reprint', true)
      try {
        const invoice = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.invoiceReprint.replace('{invoiceId}', id),
          data: {},
        })
        ElMessage.success('发票补打记录已生成')
        return invoice
      } catch (error) {
        this.error = error instanceof Error ? error.message : '发票补打失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('reprint', false)
      }
    },
    async applyRefund(chargeBillId?: string) {
      const id = chargeBillId || this.selectedBillId
      if (!id) {
        ElMessage.warning('暂无可退费单据')
        return null
      }
      this.setAction('refund', true)
      try {
        const refund = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.refunds.replace('{chargeBillId}', id),
          data: { amount: 1, reason: '患者申请退费，收费员发起复核', operatorId: 'cashier-demo', businessType: 'OUTPATIENT', businessId: Number(id) || undefined },
        })
        this.selectedRefundId = idOf(refund, 'refundId', 'id')
        this.refunds = [refund, ...this.refunds]
        ElMessage.success('退费申请已创建')
        return refund
      } catch (error) {
        this.error = error instanceof Error ? error.message : '退费申请失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('refund', false)
      }
    },
    async rejectRefund(refundId?: string) {
      const id = refundId || this.selectedRefundId
      if (!id) {
        ElMessage.warning('暂无退费申请')
        return null
      }
      this.setAction('rejectRefund', true)
      try {
        const refund = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.refundReject.replace('{refundId}', id),
          data: { rejectReason: '资料不完整，转人工复核', operatorId: 'cashier-demo' },
        })
        ElMessage.success('退费已驳回并留痕')
        return refund
      } catch (error) {
        this.error = error instanceof Error ? error.message : '退费驳回失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('rejectRefund', false)
      }
    },
    async createSettlement() {
      this.setAction('settlement', true)
      try {
        const today = new Date().toISOString().slice(0, 10)
        const settlement = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.settlements,
          data: { settlementDate: today },
        })
        this.selectedSettlementId = idOf(settlement, 'settlementId', 'id')
        this.settlements = [settlement, ...this.settlements]
        ElMessage.success('日结记录已创建')
        return settlement
      } catch (error) {
        this.error = error instanceof Error ? error.message : '日结创建失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('settlement', false)
      }
    },
    async confirmSettlement(settlementId?: string) {
      const id = settlementId || this.selectedSettlementId
      if (!id) {
        ElMessage.warning('暂无日结记录')
        return null
      }
      this.setAction('confirmSettlement', true)
      try {
        const settlement = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.settlementConfirm.replace('{settlementId}', id),
          data: { operatorId: 'cashier-demo' },
        })
        ElMessage.success('日结已确认')
        return settlement
      } catch (error) {
        this.error = error instanceof Error ? error.message : '日结确认失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('confirmSettlement', false)
      }
    },
    async exportSettlement(settlementId?: string) {
      const id = settlementId || this.selectedSettlementId
      if (!id) {
        ElMessage.warning('暂无可导出的日结记录')
        return null
      }
      this.setAction('exportSettlement', true)
      try {
        const settlement = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.settlementExport.replace('{settlementId}', id),
          data: { exportFormat: 'CSV', operatorId: 'cashier-demo' },
        })
        ElMessage.success('日结导出状态已更新')
        return settlement
      } catch (error) {
        this.error = error instanceof Error ? error.message : '日结导出失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('exportSettlement', false)
      }
    },
  },
})
