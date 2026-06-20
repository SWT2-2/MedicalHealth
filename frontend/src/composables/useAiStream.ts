import { ref } from 'vue'
import { aiApi } from '@/api/modules'
import { gatewayUrl } from '@/api/client'
import type { AiScenario, AiStreamCreatePayload } from '@/api/types'

export function useAiStream() {
  const streaming = ref(false)
  const content = ref('')
  const error = ref('')
  const status = ref<'idle' | 'running' | 'completed' | 'error' | 'cancelled'>('idle')
  let eventSource: EventSource | undefined

  async function start(scenarioOrPayload: AiScenario | AiStreamCreatePayload, prompt?: string) {
    streaming.value = true
    content.value = ''
    error.value = ''
    status.value = 'running'
    try {
      const payload: AiStreamCreatePayload = typeof scenarioOrPayload === 'string'
        ? {
            scenario: scenarioOrPayload,
            businessType: 'FRONTEND_AI_STREAM',
            businessId: `${scenarioOrPayload}-${Date.now()}`,
            input: { prompt: prompt ?? '' },
          }
        : scenarioOrPayload
      const session = await aiApi.createStream(payload)
      const url = gatewayUrl(session.sseUrl)
      eventSource = new EventSource(url)
      eventSource.onmessage = (event) => {
        content.value += event.data
      }
      eventSource.addEventListener('chunk', (event) => {
        content.value += (event as MessageEvent<string>).data
      })
      eventSource.addEventListener('final', (event) => {
        content.value += (event as MessageEvent<string>).data
      })
      eventSource.addEventListener('complete', (event) => {
        const finalResult = (event as MessageEvent<string>).data
        if (finalResult) {
          content.value = finalResult
        }
        finish('completed')
      })
      eventSource.onerror = () => {
        void refreshFinalResult(session.streamSessionNo)
      }
    } catch (err) {
      error.value = err instanceof Error ? err.message : 'AI 流式会话创建失败'
      streaming.value = false
      status.value = 'error'
    }
  }

  async function refreshFinalResult(sessionNo: string) {
    try {
      const latest = await aiApi.streamStatus(sessionNo)
      if (latest.finalResult) {
        content.value = latest.finalResult
      }
      if (latest.status === 'COMPLETED') {
        finish('completed')
        return
      }
      if (latest.status === 'FAILED') {
        error.value = 'AI 流式会话已失败。'
      } else {
        error.value = 'AI 流式连接中断，最终结果尚未完成。'
      }
      finish('error')
    } catch (err) {
      error.value = err instanceof Error ? err.message : 'AI 流式连接中断，最终结果补拉失败'
      finish('error')
    }
  }

  function finish(nextStatus: 'completed' | 'error' | 'cancelled') {
    eventSource?.close()
    eventSource = undefined
    streaming.value = false
    status.value = nextStatus
  }

  function stop() {
    finish('cancelled')
  }

  return { streaming, content, error, status, start, stop }
}
