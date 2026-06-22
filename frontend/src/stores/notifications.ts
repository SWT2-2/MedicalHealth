import { defineStore } from 'pinia'
import type { NotificationItem } from '../types'

export const useNotificationStore = defineStore('notifications', {
  state: () => ({
    connected: true,
    reconnecting: false,
    cursor: 'CUR-20260622-0007',
    lastEventId: 'ws-41',
    items: [
      {
        id: 'N-1007',
        type: 'MEDICAL_RESULT_COMPLETED',
        title: '检验结果已回流',
        content: '血常规与 CRP 结果完成，门诊医生端已刷新。',
        role: 'DOCTOR',
        time: '09:42',
        unread: true,
        severity: 'success',
      },
      {
        id: 'N-1006',
        type: 'AI_HIGH_RISK',
        title: 'AI处方审核高风险',
        content: '阿奇霉素与既往过敏史存在冲突，请医生复核。',
        role: 'DOCTOR',
        time: '09:36',
        unread: true,
        severity: 'danger',
      },
      {
        id: 'N-1005',
        type: 'CASE_ARCHIVE_READY',
        title: '病案达到归档条件',
        content: '本次就诊资料完整，存在 RAG 未命中 warning，可确认归档。',
        role: 'DOCTOR',
        time: '09:30',
        unread: false,
        severity: 'warning',
      },
    ] as NotificationItem[],
  }),
  getters: {
    unreadCount: (state) => state.items.filter((item) => item.unread).length,
  },
  actions: {
    push(item: Omit<NotificationItem, 'id' | 'time' | 'unread'>) {
      this.items.unshift({
        ...item,
        id: `N-${Math.floor(Math.random() * 9000 + 1000)}`,
        time: new Date().toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' }),
        unread: true,
      })
      this.lastEventId = `ws-${Math.floor(Math.random() * 100)}`
    },
    markAllRead() {
      this.items.forEach((item) => {
        item.unread = false
      })
    },
    simulateReconnect() {
      this.connected = false
      this.reconnecting = true
      window.setTimeout(() => {
        this.connected = true
        this.reconnecting = false
        this.cursor = `CUR-${Date.now()}`
      }, 700)
    },
  },
})
