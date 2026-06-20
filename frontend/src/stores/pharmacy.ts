import { defineStore } from 'pinia'
import { pharmacyJourneyApi } from '@/api/modules'
import type { DispenseOrder, PharmacyReturn } from '@/api/types'

interface PharmacyState {
  loading: boolean
  statusFilter: string
  orders: DispenseOrder[]
  mine: DispenseOrder[]
  selectedOrder?: DispenseOrder
  returns: PharmacyReturn[]
  returnRecord?: PharmacyReturn
  inventory: Array<{ drugName: string; stock: number; locked: number; unit: string }>
  lastAction?: string
}

export const usePharmacyStore = defineStore('pharmacy', {
  state: (): PharmacyState => ({
    loading: false,
    statusFilter: 'WAITING',
    orders: [],
    mine: [],
    returns: [],
    inventory: [
      { drugName: 'Ibuprofen Tablet', stock: 420, locked: 1, unit: '盒' },
      { drugName: 'Amoxicillin Capsule', stock: 280, locked: 0, unit: '盒' },
      { drugName: 'Nebulization Saline', stock: 96, locked: 0, unit: '支' },
    ],
  }),
  getters: {
    dispenseOrderId: (state) => state.selectedOrder?.id,
    dispenseStatus: (state) => state.selectedOrder?.status ?? '-',
    returnStatus: (state) => state.returnRecord?.status ?? state.selectedOrder?.returnStatus ?? '-',
    returnId: (state) => state.returnRecord?.id,
    refundRecordId: (state) => state.returnRecord?.refundRecordId,
  },
  actions: {
    async load(status = this.statusFilter) {
      this.loading = true
      try {
        this.statusFilter = status
        this.orders = await pharmacyJourneyApi.queue(status)
        this.mine = await pharmacyJourneyApi.listMine()
        this.selectedOrder = this.orders[0] ?? this.mine[0]
        if (this.selectedOrder) {
          this.selectedOrder = await pharmacyJourneyApi.getOrder(this.selectedOrder.id)
        }
        this.lastAction = 'load'
      } finally {
        this.loading = false
      }
    },
    async runDispenseFlow() {
      if (!this.selectedOrder) {
        await this.load('WAITING')
      }
      if (!this.selectedOrder) throw new Error('missing dispense order')
      this.loading = true
      try {
        this.selectedOrder = await pharmacyJourneyApi.prepare(this.selectedOrder.id)
        this.selectedOrder = await pharmacyJourneyApi.dispense(this.selectedOrder.id)
        this.lastAction = 'dispense'
      } finally {
        this.loading = false
      }
    },
    async runReturnFlow() {
      if (!this.selectedOrder) throw new Error('missing dispense order')
      this.loading = true
      try {
        this.returnRecord = await pharmacyJourneyApi.requestReturn(this.selectedOrder.id)
        this.returns = await pharmacyJourneyApi.listReturns(this.selectedOrder.id)
        this.returnRecord = this.returns.find((item) => String(item.id) === String(this.returnRecord?.id)) ?? this.returnRecord
        if (this.returnRecord?.id) {
          this.returnRecord = await pharmacyJourneyApi.completeReturn(this.returnRecord.id)
        }
        this.selectedOrder = {
          ...this.selectedOrder,
          returnStatus: this.returnRecord?.status ?? this.selectedOrder.returnStatus,
        }
        this.lastAction = 'return'
      } finally {
        this.loading = false
      }
    },
  },
})
