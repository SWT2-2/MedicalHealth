import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'
import type { AiRecordItem, AiStreamFragment, PromptTemplateItem } from '../types'

function toArray<T>(value: unknown): T[] {
  if (Array.isArray(value)) return value as T[]
  if (value && typeof value === 'object') {
    const source = value as Record<string, unknown>
    for (const key of ['records', 'content', 'items', 'list']) {
      if (Array.isArray(source[key])) return source[key] as T[]
    }
  }
  return []
}

function normalizeRecord(raw: Record<string, unknown>): AiRecordItem {
  return {
    id: String(raw.aiRecordNo || raw.recordNo || raw.aiRecordId || raw.id || ''),
    scene: String(raw.scene || ''),
    businessObjectType: String(raw.businessObjectType || ''),
    businessObjectId: String(raw.businessObjectId || ''),
    promptVersion: String(raw.promptVersion || raw.templateVersion || ''),
    mode: String(raw.mode || ''),
    status: String(raw.status || ''),
    ragHit: Boolean(raw.ragHit),
    completedAt: String(raw.completedAt || raw.updatedAt || ''),
    streamSessionNo: raw.streamSessionNo ? String(raw.streamSessionNo) : undefined,
  }
}

function normalizeTemplate(raw: Record<string, unknown>): PromptTemplateItem {
  return {
    id: String(raw.id || raw.templateId || ''),
    scenario: String(raw.scenario || ''),
    templateVersion: String(raw.templateVersion || ''),
    title: String(raw.title || ''),
    active: Boolean(raw.active),
    status: String(raw.status || ''),
    activeVersion: String(raw.activeVersion || ''),
    latestVersion: String(raw.latestVersion || ''),
    owner: String(raw.owner || ''),
    updatedAt: String(raw.updatedAt || ''),
    versionNote: String(raw.versionNote || ''),
  }
}

function normalizeFragment(raw: Record<string, unknown>): AiStreamFragment {
  return {
    sequenceNo: Number(raw.sequenceNo || 0),
    eventType: String(raw.eventType || 'message'),
    content: String(raw.content || ''),
    finalChunk: Boolean(raw.finalChunk),
    checksum: raw.checksum ? String(raw.checksum) : undefined,
  }
}

export const useAiStore = defineStore('ai', {
  state: () => ({
    initialized: false,
    loading: false,
    error: '',
    actionLoading: {} as Record<string, boolean>,
    records: [] as AiRecordItem[],
    promptTemplates: [] as PromptTemplateItem[],
    streamSessionNo: '',
    streamState: '',
    streamAccessToken: '',
    nextSequence: 0,
    terminalState: '',
    finalResult: '',
    failureReason: '',
    fragmentItems: [] as AiStreamFragment[],
  }),
  getters: {
    status: (state) => {
      if (state.error) return '状态异常'
      if (state.streamState) return state.streamState
      return '未建立流式会话'
    },
    degraded: (state) => Boolean(state.error || ['FAILED', 'CANCELLED'].includes(state.streamState || state.terminalState)),
    promptVersion: (state) => state.records[0]?.promptVersion || state.promptTemplates.find((item) => item.active)?.activeVersion || '-',
    ragHit: (state) => Boolean(state.records[0]?.ragHit),
    fragments: (state) => state.fragmentItems.map((item) => `${item.sequenceNo} ${item.eventType} ${item.content}`),
    latestRecord: (state) => state.records[0] || null,
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async initialize() {
      if (this.initialized || this.loading) return
      this.loading = true
      this.error = ''
      try {
        const [records, templates] = await Promise.allSettled([
          this.loadRecords(),
          this.loadPromptTemplates(),
        ])
        if (records.status === 'rejected') this.error = records.reason instanceof Error ? records.reason.message : 'AI记录加载失败'
        if (templates.status === 'rejected' && !this.error) this.error = templates.reason instanceof Error ? templates.reason.message : 'Prompt模板加载失败'
        this.initialized = true
      } finally {
        this.loading = false
      }
    },
    async loadRecords() {
      const result = await apiRequest<unknown>({ method: 'get', url: apiPaths.aiRecords, params: { size: 20 } })
      this.records = toArray<Record<string, unknown>>(result).map(normalizeRecord)
      const sessionNo = this.records.find((item) => item.streamSessionNo)?.streamSessionNo
      if (sessionNo && !this.streamSessionNo) {
        this.streamSessionNo = sessionNo
        await this.loadStream(sessionNo)
      }
    },
    async loadPromptTemplates() {
      const result = await apiRequest<unknown>({ method: 'get', url: apiPaths.promptTemplates })
      this.promptTemplates = toArray<Record<string, unknown>>(result).map(normalizeTemplate)
    },
    async publishLatestPromptTemplate(templateId?: string) {
      const target = templateId
        ? this.promptTemplates.find((item) => item.id === templateId)
        : this.promptTemplates.find((item) => item.latestVersion && item.latestVersion !== item.activeVersion)
          || this.promptTemplates.find((item) => item.latestVersion)
      if (!target?.id || !target.latestVersion) {
        ElMessage.warning('暂无可发布的 Prompt 模板版本')
        return null
      }
      this.setAction('publishTemplate', true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.promptTemplatePublish.replace('{templateId}', target.id),
          data: {
            version: target.latestVersion,
            publishNote: '管理端审核后发布最新 Prompt 模板版本',
            publishedBy: 'admin-console',
          },
        })
        await this.loadPromptTemplates()
        ElMessage.success('Prompt 模板已发布')
        return result
      } catch (error) {
        this.error = error instanceof Error ? error.message : 'Prompt 模板发布失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('publishTemplate', false)
      }
    },
    async loadStream(sessionNo?: string) {
      const targetSessionNo = sessionNo || this.streamSessionNo
      if (!targetSessionNo) {
        this.error = '暂无可同步的流式会话'
        this.fragmentItems = []
        return
      }
      this.error = ''
      const [session, fragments] = await Promise.all([
        apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.streamSession.replace('{sessionNo}', targetSessionNo) }),
        apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.streamFragments.replace('{sessionNo}', targetSessionNo), params: { includePayload: true } }),
      ])
      this.streamSessionNo = String(session.streamSessionNo || targetSessionNo)
      this.streamState = String(session.status || '')
      this.streamAccessToken = String(session.streamAccessToken || '')
      this.nextSequence = Number(fragments.nextSequence || session.nextSequence || 0)
      this.terminalState = String(fragments.terminalStatus || '')
      this.finalResult = String(session.finalResult || '')
      this.failureReason = String(session.failureReason || '')
      this.fragmentItems = toArray<Record<string, unknown>>((fragments as { fragments?: unknown }).fragments).map(normalizeFragment)
    },
    async syncStream() {
      if (!this.streamSessionNo) {
        ElMessage.warning('暂无可同步的流式会话')
        return
      }
      this.setAction('stream', true)
      try {
        await this.loadStream(this.streamSessionNo)
        ElMessage.success('流式状态已刷新')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '流式状态刷新失败'
        ElMessage.error(this.error)
      } finally {
        this.setAction('stream', false)
      }
    },
    async renewReadToken() {
      if (!this.streamSessionNo) {
        ElMessage.warning('暂无可续期的流式会话')
        return
      }
      this.setAction('readToken', true)
      try {
        const session = await apiRequest<Record<string, unknown>>({ method: 'post', url: apiPaths.streamReadToken.replace('{sessionNo}', this.streamSessionNo), data: {} })
        this.streamAccessToken = String(session.streamAccessToken || '')
        this.streamState = String(session.status || this.streamState)
        ElMessage.success('读取令牌已续期')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '读取令牌续期失败'
        ElMessage.error(this.error)
      } finally {
        this.setAction('readToken', false)
      }
    },
  },
})
