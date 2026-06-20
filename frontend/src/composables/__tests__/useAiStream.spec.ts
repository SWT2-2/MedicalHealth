import { beforeEach, describe, expect, it, vi } from 'vitest'
import { useAiStream } from '../useAiStream'
import { TestEventSource } from '@/test/setup'

const { aiApi } = vi.hoisted(() => ({
  aiApi: {
    createStream: vi.fn(),
    streamStatus: vi.fn(),
  },
}))

vi.mock('@/api/modules', () => ({
  aiApi,
}))

vi.mock('@/api/client', () => ({
  gatewayUrl: (path: string) => `http://gateway.test${path}`,
}))

describe('AI stream state machine contract', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    aiApi.createStream.mockReset()
    aiApi.streamStatus.mockReset()
  })

  it('completes from SSE complete event and closes the stream', async () => {
    aiApi.createStream.mockResolvedValueOnce({
      streamSessionNo: 's-1',
      status: 'OPEN',
      sseUrl: '/api/ai/stream-sessions/s-1/events',
      streamAccessToken: 'token',
    })

    const stream = useAiStream()
    await stream.start('MEDICAL_RECORD_DRAFT', 'prompt')
    TestEventSource.instances[0].emit('chunk', 'part-1')
    TestEventSource.instances[0].emit('complete', 'final result')

    expect(aiApi.createStream).toHaveBeenCalledWith(expect.objectContaining({
      scenario: 'MEDICAL_RECORD_DRAFT',
      input: { prompt: 'prompt' },
    }))
    expect(TestEventSource.instances[0].url).toBe('http://gateway.test/api/ai/stream-sessions/s-1/events')
    expect(stream.content.value).toBe('final result')
    expect(stream.status.value).toBe('completed')
    expect(stream.streaming.value).toBe(false)
    expect(TestEventSource.instances[0].close).toHaveBeenCalled()
  })

  it('pulls finalResult when SSE errors after backend completion', async () => {
    aiApi.createStream.mockResolvedValueOnce({
      streamSessionNo: 's-2',
      status: 'OPEN',
      sseUrl: '/api/ai/stream-sessions/s-2/events',
      streamAccessToken: 'token',
    })
    aiApi.streamStatus.mockResolvedValueOnce({
      streamSessionNo: 's-2',
      status: 'COMPLETED',
      sseUrl: '/events',
      streamAccessToken: 'token',
      finalResult: 'pulled final',
    })

    const stream = useAiStream()
    await stream.start('MEDICAL_RECORD_DRAFT', 'prompt')
    TestEventSource.instances[0].onerror?.()
    await Promise.resolve()

    expect(aiApi.streamStatus).toHaveBeenCalledWith('s-2')
    expect(stream.content.value).toBe('pulled final')
    expect(stream.status.value).toBe('completed')
  })

  it('treats mock stream tokens as ordinary SSE sessions when mock mode is disabled', async () => {
    aiApi.createStream.mockResolvedValueOnce({
      streamSessionNo: 'mock-1',
      status: 'OPEN',
      sseUrl: '/mock',
      streamAccessToken: 'mock-stream-token',
    })

    const stream = useAiStream()
    await stream.start('MEDICAL_RECORD_DRAFT', 'demo prompt')
    TestEventSource.instances[0].emit('complete', 'backend final')

    expect(stream.status.value).toBe('completed')
    expect(stream.content.value).toBe('backend final')
  })

  it('can cancel a running stream without marking it completed', async () => {
    aiApi.createStream.mockResolvedValueOnce({
      streamSessionNo: 's-3',
      status: 'OPEN',
      sseUrl: '/api/ai/stream-sessions/s-3/events',
      streamAccessToken: 'token',
    })

    const stream = useAiStream()
    await stream.start('MEDICAL_RECORD_DRAFT', 'prompt')
    stream.stop()

    expect(stream.status.value).toBe('cancelled')
    expect(stream.streaming.value).toBe(false)
    expect(TestEventSource.instances[0].close).toHaveBeenCalled()
  })
})
