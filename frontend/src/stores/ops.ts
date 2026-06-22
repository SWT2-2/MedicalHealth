import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'
import type { OpsAggregate, OpsServiceEventResult } from '../types'

function toArray<T>(value: unknown): T[] {
  if (Array.isArray(value)) return value as T[]
  if (value && typeof value === 'object') {
    const source = value as Record<string, unknown>
    for (const key of ['services', 'records', 'content', 'items', 'list']) {
      if (Array.isArray(source[key])) return source[key] as T[]
    }
  }
  return []
}

function normalizeService(raw: Record<string, unknown>): OpsServiceEventResult {
  return {
    serviceName: String(raw.serviceName || raw.name || ''),
    stream: String(raw.stream || ''),
    status: String(raw.status || 'DISABLED') as OpsServiceEventResult['status'],
    message: String(raw.message || ''),
    data: raw.data,
  }
}

function normalizeAggregate(raw: Record<string, unknown>, stream: string): OpsAggregate {
  return {
    stream: String(raw.stream || stream),
    degraded: Boolean(raw.degraded),
    services: toArray<Record<string, unknown>>(raw.services).map(normalizeService),
  }
}

export const useOpsStore = defineStore('ops', {
  state: () => ({
    loading: false,
    error: '',
    actionLoading: {} as Record<string, boolean>,
    targets: [] as string[],
    outbox: { stream: 'OUTBOX', degraded: false, services: [] } as OpsAggregate,
    inbox: { stream: 'INBOX', degraded: false, services: [] } as OpsAggregate,
    deadLetters: { stream: 'DEAD_LETTER', degraded: false, services: [] } as OpsAggregate,
  }),
  getters: {
    targetCount: (state) => state.targets.length,
    unhealthyCount: (state) => [...state.outbox.services, ...state.inbox.services, ...state.deadLetters.services]
      .filter((item) => item.status !== 'OK').length,
    serviceRows: (state) => {
      const names = new Set([
        ...state.targets,
        ...state.outbox.services.map((item) => item.serviceName),
        ...state.inbox.services.map((item) => item.serviceName),
        ...state.deadLetters.services.map((item) => item.serviceName),
      ].filter(Boolean))
      return Array.from(names).map((name) => {
        const results = [state.outbox, state.inbox, state.deadLetters]
          .flatMap((aggregate) => aggregate.services)
          .filter((item) => item.serviceName === name)
        const degraded = results.find((item) => item.status !== 'OK')
        return {
          serviceName: name,
          status: degraded?.status || (results.length ? 'OK' : 'DISABLED'),
          message: degraded?.message || results[0]?.message || '等待目标服务返回',
        }
      })
    },
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async initialize() {
      if (this.loading) return
      this.loading = true
      this.error = ''
      try {
        const [targets, outbox, inbox, deadLetters] = await Promise.allSettled([
          apiRequest<unknown>({ method: 'get', url: apiPaths.opsTargets }),
          apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.opsOutbox }),
          apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.opsInbox }),
          apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.opsDeadLetters }),
        ])
        if (targets.status === 'fulfilled') this.targets = toArray<string>(targets.value).map(String)
        if (outbox.status === 'fulfilled') this.outbox = normalizeAggregate(outbox.value, 'OUTBOX')
        if (inbox.status === 'fulfilled') this.inbox = normalizeAggregate(inbox.value, 'INBOX')
        if (deadLetters.status === 'fulfilled') this.deadLetters = normalizeAggregate(deadLetters.value, 'DEAD_LETTER')
        const rejected = [targets, outbox, inbox, deadLetters].find((item) => item.status === 'rejected')
        if (rejected?.status === 'rejected') {
          this.error = rejected.reason instanceof Error ? rejected.reason.message : '运维聚合加载失败'
        }
      } finally {
        this.loading = false
      }
    },
    async refresh() {
      this.setAction('refresh', true)
      try {
        await this.initialize()
        if (!this.error) ElMessage.success('运维聚合已刷新')
      } finally {
        this.setAction('refresh', false)
      }
    },
    async refreshEventStreams() {
      this.setAction('events', true)
      try {
        const [outbox, inbox, deadLetters] = await Promise.allSettled([
          apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.opsOutbox }),
          apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.opsInbox }),
          apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.opsDeadLetters }),
        ])
        if (outbox.status === 'fulfilled') this.outbox = normalizeAggregate(outbox.value, 'OUTBOX')
        if (inbox.status === 'fulfilled') this.inbox = normalizeAggregate(inbox.value, 'INBOX')
        if (deadLetters.status === 'fulfilled') this.deadLetters = normalizeAggregate(deadLetters.value, 'DEAD_LETTER')
        const rejected = [outbox, inbox, deadLetters].find((item) => item.status === 'rejected')
        if (rejected?.status === 'rejected') {
          this.error = rejected.reason instanceof Error ? rejected.reason.message : '事件流操作失败'
          ElMessage.error(this.error)
          return null
        }
        ElMessage.success('事件流状态已刷新')
        return { outbox: this.outbox, inbox: this.inbox, deadLetters: this.deadLetters }
      } finally {
        this.setAction('events', false)
      }
    },
  },
})
