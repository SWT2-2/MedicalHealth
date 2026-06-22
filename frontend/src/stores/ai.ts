import { defineStore } from 'pinia'

export const useAiStore = defineStore('ai', {
  state: () => ({
    streamSessionNo: 'AIS-20260622-0008',
    streamAccessToken: 'stream-demo-token',
    status: 'COMPLETED',
    degraded: false,
    ragHit: true,
    promptVersion: 'triage.v4.2 / record.v3.1 / rx-review.v5.0',
    fragments: [
      '已读取预问诊主诉、过敏史与本次初诊记录。',
      'RAG 命中：上呼吸道感染鉴别、头孢过敏替代用药、门诊雾化处置说明。',
      '生成建议：优先排除急性细菌感染，检查血常规与 CRP，处方需避开头孢类药物。',
    ],
    records: [
      { id: 'AI-TRIAGE-8842', scene: 'TRIAGE', status: 'SUCCESS', latency: '1.8s', rag: 3 },
      { id: 'AI-DX-1208', scene: 'DIAGNOSIS_ORDER', status: 'SUCCESS', latency: '2.4s', rag: 4 },
      { id: 'AI-RX-3391', scene: 'PRESCRIPTION_REVIEW', status: 'HIGH_RISK', latency: '1.1s', rag: 2 },
      { id: 'AI-MR-7750', scene: 'MEDICAL_RECORD_DRAFT', status: 'SUCCESS', latency: '3.7s', rag: 5 },
    ],
  }),
  actions: {
    restartStream() {
      this.status = 'STREAMING'
      this.fragments = ['正在建立 SSE 读取令牌...', '已连接 /api/ai/stream-sessions/{sessionNo}/events']
      window.setTimeout(() => {
        this.fragments.push('流式片段已补齐，最终结果写回业务草稿。')
        this.status = 'COMPLETED'
      }, 900)
    },
    toggleDegraded() {
      this.degraded = !this.degraded
      this.status = this.degraded ? 'DEGRADED_COMPLETED' : 'COMPLETED'
    },
  },
})
