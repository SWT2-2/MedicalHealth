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

    expect(requestMock).toHaveBeenCalledWith({ url: '/api/treatment/tasks/mine', method: 'get' })
  })

  it('loads patient charge bills from the billing service patient endpoint', async () => {
    requestMock.mockResolvedValueOnce([])
    const { patientJourneyApi } = await import('../modules')

    await patientJourneyApi.listChargeBills()

    expect(requestMock).toHaveBeenCalledWith({ url: '/api/billing/charge-bills', method: 'get' })
  })

  it('loads patient medical record detail through the compatible detail endpoint', async () => {
    requestMock.mockResolvedValueOnce({ id: 'mr1' })
    const { patientJourneyApi } = await import('../modules')

    await patientJourneyApi.getMedicalRecord('mr1')

    expect(requestMock).toHaveBeenCalledWith({ url: '/api/medical-record/detail', method: 'get', params: { recordId: 'mr1' } })
  })

  it('loads patient doctor detail through the traditional doctor detail endpoint', async () => {
    requestMock.mockResolvedValueOnce({ doctorProfileId: 'doc1', doctorName: '李医生' })
    const { patientJourneyApi } = await import('../modules')

    await patientJourneyApi.getDoctor('doc1')

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/doctor/detail',
      method: 'get',
      params: { doctorProfileId: 'doc1' },
    })
  })

  it('loads doctor medical record detail from the canonical record endpoint', async () => {
    requestMock.mockResolvedValueOnce({ id: 'mr1' })
    const { doctorJourneyApi } = await import('../modules')

    await doctorJourneyApi.getMedicalRecord('mr1')

    expect(requestMock).toHaveBeenCalledWith({ url: '/api/medical-records/mr1', method: 'get' })
  })

  it('queries cashier settlement records with date range filters', async () => {
    requestMock.mockResolvedValueOnce([])
    const { billingJourneyApi } = await import('../modules')

    await billingJourneyApi.listSettlements({
      dateFrom: '2026-06-17',
      dateTo: '2026-06-18',
      status: 'CONFIRMED',
    })

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/billing/settlements',
      method: 'get',
      params: {
        dateFrom: '2026-06-17',
        dateTo: '2026-06-18',
        status: 'CONFIRMED',
      },
    })
  })

  it('updates admin staff through the catalog staff endpoint', async () => {
    requestMock.mockResolvedValueOnce({ id: 's1' })
    const { adminJourneyApi } = await import('../modules')

    await adminJourneyApi.updateStaff('s1', 'd1', {
      name: '王护士',
      staffRole: 'NURSE',
      title: '主管护师',
      phone: '13911111111',
      status: 'ACTIVE',
    })

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/catalog/staff/s1',
      method: 'put',
      data: expect.objectContaining({
        name: '王护士',
        staffRole: 'NURSE',
        departmentId: 'd1',
        title: '主管护师',
        phone: '13911111111',
        status: 'ACTIVE',
      }),
    })
  })

  it('loads admin doctors with optional department filter', async () => {
    requestMock.mockResolvedValueOnce([])
    const { adminJourneyApi } = await import('../modules')

    await adminJourneyApi.listDoctors('d1')

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/catalog/doctors',
      method: 'get',
      params: { departmentId: 'd1' },
    })
  })

  it('loads admin doctor detail through the catalog doctor endpoint', async () => {
    requestMock.mockResolvedValueOnce({ doctorProfileId: 'doc1' })
    const { adminJourneyApi } = await import('../modules')

    await adminJourneyApi.getDoctor('doc1')

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/catalog/doctors/doc1',
      method: 'get',
    })
  })

  it('disables admin departments through the department update endpoint', async () => {
    requestMock.mockResolvedValueOnce({ id: 'd1', status: 'DISABLED' })
    const { adminJourneyApi } = await import('../modules')

    await adminJourneyApi.disableDepartment('d1', {
      code: 'RESP',
      name: '呼吸内科',
      departmentType: 'CLINICAL',
      location: 'A1',
      triageKeywords: '咳嗽',
    })

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/catalog/departments/d1',
      method: 'put',
      data: expect.objectContaining({
        code: 'RESP',
        name: '呼吸内科',
        departmentType: 'CLINICAL',
        location: 'A1',
        triageKeywords: '咳嗽',
        status: 'DISABLED',
      }),
    })
  })

  it('disables admin doctors through the doctor update endpoint while preserving known fields', async () => {
    requestMock.mockResolvedValueOnce({ doctorProfileId: 'doc1', canRegister: false, status: 'DISABLED' })
    const { adminJourneyApi } = await import('../modules')

    await adminJourneyApi.disableDoctor('doc1', {
      doctorName: '李医生',
      departmentId: 'd1',
      title: '主任医师',
      specialty: '呼吸',
      registrationFee: 30,
      consultationCapacity: 12,
    })

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/catalog/staff/doctors/doc1',
      method: 'put',
      data: expect.objectContaining({
        name: '李医生',
        departmentId: 'd1',
        title: '主任医师',
        specialty: '呼吸',
        registrationFee: 30,
        consultationCapacity: 12,
        canRegister: false,
        status: 'DISABLED',
      }),
    })
  })

  it('toggles admin doctor registerable flag through the doctor update endpoint', async () => {
    requestMock.mockResolvedValueOnce({ doctorProfileId: 'doc1', canRegister: false })
    const { adminJourneyApi } = await import('../modules')

    await adminJourneyApi.toggleDoctorRegisterable('doc1', false, {
      name: '李医生',
      departmentId: 'd1',
      title: '主任医师',
      specialty: '呼吸',
      registrationFee: 30,
      consultationCapacity: 12,
      status: 'ACTIVE',
    })

    expect(requestMock).toHaveBeenCalledWith({
      url: '/api/catalog/staff/doctors/doc1',
      method: 'put',
      data: expect.objectContaining({
        name: '李医生',
        departmentId: 'd1',
        title: '主任医师',
        specialty: '呼吸',
        registrationFee: 30,
        consultationCapacity: 12,
        canRegister: false,
        status: 'ACTIVE',
      }),
    })
  })
})
