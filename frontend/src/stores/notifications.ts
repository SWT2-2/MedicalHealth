import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest, resolveAppUrl, tokenStorage } from '../services/api'
import type { NotificationItem } from '../types'

let socket: WebSocket | null = null

declare global {
  interface Window {
    __CLOUDCLINIC_DISABLE_WS__?: boolean
  }
}

function normalizeSeverity(value: unknown): NotificationItem['severity'] {
  const severity = String(value || 'INFO').toLowerCase()
  if (['success', 'warning', 'danger', 'info'].includes(severity)) return severity as NotificationItem['severity']
  if (severity === 'error') return 'danger'
  return 'info'
}

function displayTime(value: unknown) {
  if (!value) return ''
  const date = new Date(String(value))
  if (Number.isNaN(date.getTime())) return String(value)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

function normalizeNotification(raw: Record<string, unknown>): NotificationItem {
  const topics = Array.isArray(raw.topics) ? raw.topics.map(String) : []
  const cursor = Number(raw.cursor || raw.notificationId || raw.id || 0)
  return {
    id: String(raw.notificationId || raw.id || cursor || ''),
    cursor,
    type: String(raw.businessType || raw.type || ''),
    title: String(raw.title || ''),
    content: String(raw.content || ''),
    role: String(raw.primaryTopic || topics[0] || ''),
    time: displayTime(raw.createdAt || raw.time),
    unread: String(raw.status || '').toUpperCase() !== 'READ' && raw.unread !== false,
    severity: normalizeSeverity(raw.severity),
  }
}

function toArray<T>(value: unknown): T[] {
  if (Array.isArray(value)) return value as T[]
  if (value && typeof value === 'object') {
    const source = value as Record<string, unknown>
    for (const key of ['notifications', 'records', 'content', 'items', 'list']) {
      if (Array.isArray(source[key])) return source[key] as T[]
    }
  }
  return []
}

function wsUrl(token: string) {
  const url = new URL(resolveAppUrl(apiPaths.notificationWs))
  url.protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
  url.searchParams.set('access_token', token)
  return url.toString()
}

export const useNotificationStore = defineStore('notifications', {
  state: () => ({
    loading: false,
    error: '',
    connected: false,
    reconnecting: false,
    cursor: 0,
    hasMore: false,
    lastEventId: '',
    items: [] as NotificationItem[],
    actionLoading: {} as Record<string, boolean>,
  }),
  getters: {
    unreadCount: (state) => state.items.filter((item) => item.unread).length,
    cursorText: (state) => state.cursor ? String(state.cursor) : '-',
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    mergeItems(nextItems: NotificationItem[]) {
      const map = new Map(this.items.map((item) => [item.id, item]))
      nextItems.forEach((item) => {
        map.set(item.id, { ...map.get(item.id), ...item })
      })
      this.items = Array.from(map.values()).sort((a, b) => (b.cursor || 0) - (a.cursor || 0))
      this.cursor = Math.max(this.cursor, ...this.items.map((item) => item.cursor || 0), 0)
    },
    async loadNotifications() {
      this.loading = true
      this.error = ''
      try {
        const result = await apiRequest<unknown>({ method: 'get', url: apiPaths.notifications, params: { size: 20 } })
        this.items = toArray<Record<string, unknown>>(result).map(normalizeNotification)
        this.cursor = Math.max(...this.items.map((item) => item.cursor || 0), 0)
      } catch (error) {
        this.error = error instanceof Error ? error.message : '通知加载失败'
      } finally {
        this.loading = false
      }
    },
    async pullNotifications() {
      this.setAction('pull', true)
      this.error = ''
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'get',
          url: apiPaths.notificationPull,
          params: { afterCursor: this.cursor || 0, size: 50 },
        })
        this.hasMore = Boolean(result.hasMore)
        this.cursor = Number(result.nextCursor || this.cursor || 0)
        this.mergeItems(toArray<Record<string, unknown>>(result.notifications).map(normalizeNotification))
        this.lastEventId = this.cursor ? String(this.cursor) : this.lastEventId
      } catch (error) {
        this.error = error instanceof Error ? error.message : '通知补拉失败'
        ElMessage.error(this.error)
      } finally {
        this.setAction('pull', false)
      }
    },
    async markAllRead() {
      const unreadIds = this.items.filter((item) => item.unread).map((item) => Number(item.id)).filter(Boolean)
      if (!unreadIds.length) return
      this.setAction('markRead', true)
      this.error = ''
      try {
        const result = await apiRequest<unknown>({ method: 'patch', url: apiPaths.notificationRead, data: { notificationIds: unreadIds } })
        this.mergeItems(toArray<Record<string, unknown>>(result).map(normalizeNotification))
        this.items = this.items.map((item) => unreadIds.includes(Number(item.id)) ? { ...item, unread: false } : item)
        ElMessage.success('通知已标记为已读')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '通知已读提交失败'
        ElMessage.error(this.error)
      } finally {
        this.setAction('markRead', false)
      }
    },
    connectChannel() {
      if (window.__CLOUDCLINIC_DISABLE_WS__) {
        this.connected = false
        this.reconnecting = false
        return
      }
      const token = tokenStorage.readAccessToken()
      if (!token) {
        this.connected = false
        this.error = '缺少访问令牌，无法建立通知通道'
        return
      }
      if (socket) {
        socket.close()
        socket = null
      }
      this.error = ''
      socket = new WebSocket(wsUrl(token))
      socket.onopen = () => {
        this.connected = true
        this.reconnecting = false
      }
      socket.onmessage = (event) => {
        try {
          const payload = JSON.parse(event.data)
          const notification = payload.notification || payload
          const item = normalizeNotification(notification)
          if (item.id) {
            this.mergeItems([item])
            this.lastEventId = item.cursor ? String(item.cursor) : this.lastEventId
          }
        } catch {
          this.lastEventId = String(Date.now())
        }
      }
      socket.onerror = () => {
        this.connected = false
        this.error = '通知通道连接异常'
      }
      socket.onclose = () => {
        this.connected = false
        this.reconnecting = false
      }
    },
    async reconnectChannel() {
      this.reconnecting = true
      this.connected = false
      this.setAction('connection', true)
      try {
        await this.pullNotifications()
        this.connectChannel()
      } finally {
        this.setAction('connection', false)
      }
    },
    closeChannel() {
      socket?.close()
      socket = null
      this.connected = false
    },
  },
})
