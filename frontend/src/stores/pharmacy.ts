import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

export const usePharmacyStore = defineStore('pharmacy', {
  state: () => ({
    loading: false,
    actionLoading: {} as Record<string, boolean>,
    error: '',
    queue: [] as Array<Record<string, unknown>>,
    inventory: [] as Array<Record<string, unknown>>,
    returns: [] as Array<Record<string, unknown>>,
    selectedOrderId: '',
    selectedReturnId: '',
  }),
  getters: {
    activeOrder(state) {
      return state.queue.find((item) => idOf(item, 'orderId', 'id') === state.selectedOrderId) || state.queue[0]
    },
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async loadQueue() {
      this.loading = true
      try {
        const result = await apiRequest<Array<Record<string, unknown>>>({ method: 'get', url: apiPaths.pharmacyQueue })
        this.queue = result
        if (!this.selectedOrderId && result[0]) this.selectedOrderId = idOf(result[0], 'orderId', 'id')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '药房队列加载失败'
      } finally {
        this.loading = false
      }
    },
    async loadInventory() {
      try {
        this.inventory = await apiRequest<Array<Record<string, unknown>>>({ method: 'get', url: apiPaths.pharmacyInventory })
      } catch (error) {
        this.error = error instanceof Error ? error.message : '库存加载失败'
      }
    },
    async prepare(orderId?: string) {
      const id = orderId || this.selectedOrderId
      if (!id) {
        ElMessage.warning('暂无可配药发药单')
        return null
      }
      this.setAction('prepare', true)
      try {
        const order = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.pharmacyPrepare.replace('{orderId}', id),
          data: { remarks: '自动配药线已核对库存并打印标签' },
        })
        await this.loadQueue()
        ElMessage.success('已进入配药状态')
        return order
      } catch (error) {
        this.error = error instanceof Error ? error.message : '配药失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('prepare', false)
      }
    },
    async dispense(orderId?: string) {
      const id = orderId || this.selectedOrderId
      if (!id) {
        ElMessage.warning('暂无可发药单')
        return null
      }
      this.setAction('dispense', true)
      try {
        const order = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.pharmacyDispense.replace('{orderId}', id),
          data: { remarks: '药师核对患者身份、处方和用药交代后发药' },
        })
        await this.loadQueue()
        ElMessage.success('发药完成')
        return order
      } catch (error) {
        this.error = error instanceof Error ? error.message : '发药失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('dispense', false)
      }
    },
    async requestReturn(orderId?: string) {
      const id = orderId || this.selectedOrderId
      if (!id) {
        ElMessage.warning('暂无可退药发药单')
        return null
      }
      this.setAction('return', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.pharmacyReturns.replace('{orderId}', id),
          data: { reason: '患者未取药或医生撤方后的模拟退药' },
        })
        this.selectedReturnId = idOf(response, 'returnId', 'id')
        this.returns = [response, ...this.returns]
        ElMessage.success('退药申请已创建')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '退药申请失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('return', false)
      }
    },
    async completeReturn(returnId?: string) {
      const id = returnId || this.selectedReturnId
      if (!id) {
        ElMessage.warning('暂无退药申请')
        return null
      }
      this.setAction('completeReturn', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.pharmacyReturnComplete.replace('{returnId}', id),
          data: { remarks: '药师回收入库并通知收费端退费' },
        })
        ElMessage.success('退药已完成')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '退药完成失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('completeReturn', false)
      }
    },
    async createInventory() {
      this.setAction('inventory', true)
      try {
        const item = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.pharmacyInventory,
          data: {
            drugId: Date.now() % 100000,
            drugName: '示例急诊备用药',
            stockQuantity: 120,
            lockedQuantity: 0,
            unit: '盒',
            autoDispenseEnabled: true,
            status: 'ENABLED',
          },
        })
        this.inventory = [item, ...this.inventory]
        ElMessage.success('药库示例药品已维护')
        return item
      } catch (error) {
        this.error = error instanceof Error ? error.message : '药库维护失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('inventory', false)
      }
    },
  },
})
