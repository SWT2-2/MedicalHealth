import { defineStore } from 'pinia'

interface AiDomainState {
  scene?: string
  aiRecordId?: string | number
  streamSessionNo?: string
  promptVersion?: string
  ragHit: boolean
  streaming: boolean
  degraded: boolean
  status: string
  content: string
}

export const useAiStore = defineStore('aiDomain', {
  state: (): AiDomainState => ({
    ragHit: false,
    streaming: false,
    degraded: false,
    status: 'IDLE',
    content: '',
  }),
  actions: {
    start(scene: string, streamSessionNo?: string) {
      this.scene = scene
      this.streamSessionNo = streamSessionNo
      this.streaming = true
      this.status = 'STREAMING'
      this.content = ''
    },
    appendChunk(chunk: string) {
      this.content += chunk
    },
    complete(payload: { aiRecordId?: string | number; promptVersion?: string; ragHit?: boolean; degraded?: boolean }) {
      this.aiRecordId = payload.aiRecordId
      this.promptVersion = payload.promptVersion
      this.ragHit = Boolean(payload.ragHit)
      this.degraded = Boolean(payload.degraded)
      this.streaming = false
      this.status = 'COMPLETED'
    },
    fail(degraded = true) {
      this.degraded = degraded
      this.streaming = false
      this.status = 'FAILED'
    },
  },
})
