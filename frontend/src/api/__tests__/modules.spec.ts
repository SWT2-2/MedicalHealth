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

  it('loads patient charge bills from the billing service patient endpoint', async () => {
    requestMock.mockResolvedValueOnce([])
    const { patientJourneyApi } = await import('../modules')

    await patientJourneyApi.listChargeBills()

    expect(requestMock).toHaveBeenCalledWith(
      { url: '/api/billing/charge-bills', method: 'get' },
      expect.any(Function),
    )
  })

  it('loads patient medical record detail through the compatible detail endpoint', async () => {
    requestMock.mockResolvedValueOnce({ id: 'mr1' })
    const { patientJourneyApi } = await import('../modules')

    await patientJourneyApi.getMedicalRecord('mr1')

    expect(requestMock).toHaveBeenCalledWith(
      { url: '/api/medical-record/detail', method: 'get', params: { recordId: 'mr1' } },
      expect.any(Function),
    )
  })

  it('loads doctor medical record detail from the canonical record endpoint', async () => {
    requestMock.mockResolvedValueOnce({ id: 'mr1' })
    const { doctorJourneyApi } = await import('../modules')

    await doctorJourneyApi.getMedicalRecord('mr1')

    expect(requestMock).toHaveBeenCalledWith(
      { url: '/api/medical-records/mr1', method: 'get' },
      expect.any(Function),
    )
  })

  it('queries cashier settlement records with date range filters', async () => {
    requestMock.mockResolvedValueOnce([])
    const { billingJourneyApi } = await import('../modules')

    await billingJourneyApi.listSettlements({
      dateFrom: '2026-06-17',
      dateTo: '2026-06-18',
      status: 'CONFIRMED',
    })

    expect(requestMock).toHaveBeenCalledWith(
      {
        url: '/api/billing/settlements',
        method: 'get',
        params: {
          dateFrom: '2026-06-17',
          dateTo: '2026-06-18',
          status: 'CONFIRMED',
        },
      },
      expect.any(Function),
    )
  })
})
