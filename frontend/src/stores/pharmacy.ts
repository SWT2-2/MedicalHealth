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
  inventory: Array<Record<string, unknown>>
  inventoryForm: {
    drugId: number
    drugName: string
    stockQuantity: number
    lockedQuantity: number
    unit: string
    autoDispenseEnabled: boolean
  }
  lastAction?: string
}

export const usePharmacyStore = defineStore('pharmacy', {
  state: (): PharmacyState => ({
    loading: false,
    statusFilter: 'WAITING',
    orders: [],
    mine: [],
    returns: [],
    inventory: [],
    inventoryForm: {
      drugId: 9001,
      drugName: 'Dispense Demo Medicine',
      stockQuantity: 120,
      lockedQuantity: 0,
      unit: '盒',
      autoDispenseEnabled: true,
    },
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
        this.inventory = await pharmacyJourneyApi.inventory()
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
        this.inventory = await pharmacyJourneyApi.inventory()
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
    async saveInventory() {
      this.loading = true
      try {
        const saved = await pharmacyJourneyApi.createInventory({
          ...this.inventoryForm,
          status: 'ACTIVE',
        })
        this.inventory = [saved, ...this.inventory]
        this.lastAction = 'inventory-save'
      } finally {
        this.loading = false
      }
    },
    async disableInventory(item: Record<string, unknown>) {
      const id = item.id as string | number | undefined
      if (!id) return
      this.loading = true
      try {
        const updated = await pharmacyJourneyApi.disableInventory(id)
        this.inventory = this.inventory.map((existing) => existing.id === id ? { ...existing, ...updated } : existing)
        this.lastAction = 'inventory-disable'
      } finally {
        this.loading = false
      }
    },
  },
})
