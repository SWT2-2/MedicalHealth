import { beforeEach, describe, expect, it, vi } from 'vitest'

const requestMock = vi.fn()

vi.mock('../client', () => ({
  gatewayUrl: (path: string) => `http://gateway.test${path}`,
  request: requestMock,
}))

describe('patient journey api routes', () => {
  beforeEach(() => {
    requestMock.mockReset()
  })

  it('loads patient treatment records from the patient mine endpoint', async () => {
    requestMock.mockResolvedValueOnce([])
    const { patientJourneyApi } = await import('../modules')

    await patientJourneyApi.listTreatmentRecords()

    expect(requestMock).toHaveBeenCalledWith(
      { url: '/api/treatment/tasks/mine', method: 'get' },
      expect.any(Function),
    )
  })
})
