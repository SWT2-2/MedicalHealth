import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useAdminStore } from '../admin'
import { adminJourneyApi, qualityFeedbackApi } from '@/api/modules'

vi.mock('@/api/modules', () => ({
  adminJourneyApi: {
    permissions: vi.fn(async () => ({ permissions: ['menu.admin'] })),
    listDepartments: vi.fn(async () => [{ id: 'd0', name: '呼吸内科', status: 'ENABLED' }]),
    createDepartment: vi.fn(async (payload) => ({ id: 'd1', code: 'ADM1', name: payload.name, triageKeywords: payload.triageKeywords, status: payload.status ?? 'ENABLED' })),
    updateDepartment: vi.fn(async (departmentId, payload) => ({ id: departmentId, code: 'ADM1', name: payload.name, triageKeywords: payload.triageKeywords, status: payload.status ?? 'ENABLED' })),
    disableDepartment: vi.fn(async (departmentId, current) => ({ ...current, id: departmentId, status: 'DISABLED' })),
    listStaff: vi.fn(async () => ({ records: [{ id: 's0', name: '老护士', staffRole: 'NURSE', departmentId: 'd0', status: 'ACTIVE' }] })),
    createStaff: vi.fn(async (departmentId, payload) => ({ id: 's1', departmentId, name: payload.name, staffRole: payload.staffRole, title: payload.title, phone: payload.phone, status: payload.status ?? 'ACTIVE' })),
    updateStaff: vi.fn(async (staffId, departmentId, payload) => ({ id: staffId, departmentId, name: payload.name, staffRole: payload.staffRole, title: payload.title, phone: payload.phone, status: payload.status ?? 'ACTIVE' })),
    disableStaff: vi.fn(async (staffId) => ({ id: staffId, status: 'DISABLED' })),
    listDoctors: vi.fn(async () => [{ id: 'doc0', doctorProfileId: 'doc0', name: '老医生', departmentId: 'd0', specialty: '呼吸', canRegister: true, status: 'ACTIVE' }]),
    getDoctor: vi.fn(async (doctorProfileId) => ({ id: doctorProfileId, doctorProfileId, name: '老医生详情', departmentId: 'd0', specialty: '呼吸详情', registrationFee: 20, consultationCapacity: 12, canRegister: true, status: 'ACTIVE' })),
    createDoctor: vi.fn(async (departmentId, payload) => ({ id: 'doc1', doctorProfileId: 'doc1', departmentId, name: payload.name, specialty: payload.specialty, registrationFee: payload.registrationFee, consultationCapacity: payload.consultationCapacity, canRegister: payload.canRegister, status: payload.status ?? 'ACTIVE' })),
    updateDoctor: vi.fn(async (doctorProfileId, departmentId, payload = {}) => ({ id: doctorProfileId, doctorProfileId, departmentId, name: payload.name ?? '管理端医生更新', specialty: payload.specialty, registrationFee: payload.registrationFee, consultationCapacity: payload.consultationCapacity, canRegister: payload.canRegister ?? true, status: payload.status ?? 'ACTIVE' })),
    disableDoctor: vi.fn(async (doctorProfileId, current) => ({ ...current, id: doctorProfileId, doctorProfileId, status: 'DISABLED', canRegister: false })),
    toggleDoctorRegisterable: vi.fn(async (doctorProfileId, canRegister, current) => ({ ...current, id: doctorProfileId, doctorProfileId, canRegister })),
    listCatalogItems: vi.fn(async () => [
      { records: [{ id: 'm0', medicineCode: 'MED0', genericName: '旧药品', status: 'ENABLED' }] },
      { records: [{ id: 'i0', itemCode: 'ITM0', name: '旧项目', itemType: 'EXAMINATION', status: 'ENABLED' }] },
      { records: [{ id: 'tpl0', name: '旧模板', status: 'ENABLED' }] },
    ]),
    createMedicine: vi.fn(async (payload) => ({ id: 'm1', medicineCode: 'AMED1', genericName: payload.genericName, tradeName: payload.tradeName, status: 'ENABLED' })),
    updateMedicine: vi.fn(async (medicineId, payload) => ({ id: medicineId, medicineCode: 'AMED1', genericName: payload.genericName, tradeName: payload.tradeName, status: 'ENABLED' })),
    disableMedicine: vi.fn(async (medicineId) => ({ id: medicineId, status: 'DISABLED' })),
    createMedicalItem: vi.fn(async (payload) => ({ id: 'i1', itemCode: 'AITM1', name: payload.name, itemType: payload.itemType, status: 'ENABLED' })),
    updateMedicalItem: vi.fn(async (itemId, payload) => ({ id: itemId, itemCode: 'AITM1', name: payload.name, itemType: payload.itemType, status: 'ENABLED' })),
    disableMedicalItem: vi.fn(async (itemId) => ({ id: itemId, status: 'DISABLED' })),
    createPrescriptionTemplate: vi.fn(async () => ({ id: 'tpl1', name: '管理端常用退热处方模板', status: 'ENABLED' })),
    disablePrescriptionTemplate: vi.fn(async (templateId) => ({ id: templateId, status: 'DISABLED' })),
  },
  qualityFeedbackApi: {
    list: vi.fn(async () => [{
      id: 'qf1',
      feedbackNo: 'QF1',
      patientName: '陈晓',
      doctorName: '李医生',
      rating: 4,
      serviceRating: 4,
      diagnosisRating: 5,
      medicationRating: 4,
      waitingRating: 3,
      category: 'SUGGESTION',
      content: '希望优化候诊提醒。',
      contactAllowed: true,
      status: 'SUBMITTED',
      submittedAt: '2026-06-21T16:00:00.000Z',
    }]),
    handle: vi.fn(async (feedbackId, payload) => ({
      id: feedbackId,
      feedbackNo: 'QF1',
      patientName: '陈晓',
      doctorName: '李医生',
      rating: 4,
      serviceRating: 4,
      diagnosisRating: 5,
      medicationRating: 4,
      waitingRating: 3,
      category: 'SUGGESTION',
      content: '希望优化候诊提醒。',
      contactAllowed: true,
      status: 'HANDLED',
      submittedAt: '2026-06-21T16:00:00.000Z',
      handledAt: '2026-06-21T16:10:00.000Z',
      response: payload.response,
    })),
    submit: vi.fn(),
  },
}))

describe('admin store catalog maintenance', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  it('maintains medicines and medical items inside the admin catalog flow', async () => {
    const store = useAdminStore()
    store.catalogForm.medicineName = '测试布洛芬片'
    store.catalogForm.medicineTradeName = '测试退热片'
    store.catalogForm.medicalItemName = '测试胸部 CT'
    store.catalogForm.medicalItemType = 'EXAMINATION'

    await store.runCatalogManagement()

    expect(adminJourneyApi.createMedicine).toHaveBeenCalledWith(expect.objectContaining({
      genericName: '测试布洛芬片',
      tradeName: '测试退热片',
    }))
    expect(adminJourneyApi.updateMedicine).toHaveBeenCalledWith('m1', expect.objectContaining({
      genericName: '测试布洛芬片',
    }))
    expect(adminJourneyApi.createMedicalItem).toHaveBeenCalledWith(expect.objectContaining({
      name: '测试胸部 CT',
      itemType: 'EXAMINATION',
      departmentId: 'd1',
    }))
    expect(adminJourneyApi.updateMedicalItem).toHaveBeenCalledWith('i1', expect.objectContaining({
      name: '测试胸部 CT',
    }))
    expect(store.medicines[0].id).toBe('m1')
    expect(store.medicalItems[0].id).toBe('i1')
    expect(store.catalogCounts).toEqual({ medicines: 2, medicalItems: 2, templates: 2 })
    expect(store.lastAction).toBe('catalog')
  })

  it('disables catalog medicines and medical items from admin lists', async () => {
    const store = useAdminStore()
    store.medicine = { id: 'm1', genericName: '测试布洛芬片', status: 'ENABLED' }
    store.medicalItem = { id: 'i1', name: '测试胸部 CT', status: 'ENABLED' }
    store.medicines = [store.medicine]
    store.medicalItems = [store.medicalItem]

    await store.disableMedicine('m1')
    await store.disableMedicalItem('i1')

    expect(adminJourneyApi.disableMedicine).toHaveBeenCalledWith('m1')
    expect(adminJourneyApi.disableMedicalItem).toHaveBeenCalledWith('i1')
    expect(store.medicines[0].status).toBe('DISABLED')
    expect(store.medicalItems[0].status).toBe('DISABLED')
    expect(store.medicine?.status).toBe('DISABLED')
    expect(store.medicalItem?.status).toBe('DISABLED')
    expect(store.lastAction).toBe('catalog-medical-item-disable')
  })

  it('loads catalog foundation without creating or updating records', async () => {
    const store = useAdminStore()

    await store.loadCatalogFoundation()

    expect(adminJourneyApi.listDepartments).toHaveBeenCalledTimes(1)
    expect(adminJourneyApi.listStaff).toHaveBeenCalledTimes(1)
    expect(adminJourneyApi.listDoctors).toHaveBeenCalledTimes(1)
    expect(adminJourneyApi.createDepartment).not.toHaveBeenCalled()
    expect(adminJourneyApi.updateDepartment).not.toHaveBeenCalled()
    expect(adminJourneyApi.createStaff).not.toHaveBeenCalled()
    expect(adminJourneyApi.updateStaff).not.toHaveBeenCalled()
    expect(adminJourneyApi.createDoctor).not.toHaveBeenCalled()
    expect(adminJourneyApi.updateDoctor).not.toHaveBeenCalled()
    expect(store.departments).toHaveLength(1)
    expect(store.staffList).toHaveLength(1)
    expect(store.doctors).toHaveLength(1)
    expect(store.lastAction).toBe('catalog-foundation-load')
  })

  it('creates edits and disables departments through independent actions', async () => {
    const store = useAdminStore()
    store.departments = [{ id: 'd1', name: '旧科室', status: 'ENABLED' }]
    store.departmentForm.name = '新科室'
    store.departmentForm.triageKeywords = '发热'

    await store.saveDepartment()

    expect(adminJourneyApi.createDepartment).toHaveBeenCalledWith(expect.objectContaining({
      name: '新科室',
      triageKeywords: '发热',
    }))
    expect(store.departments[0]).toMatchObject({ id: 'd1', name: '新科室' })

    store.editDepartment({ id: 'd1', name: '编辑科室', triageKeywords: '咳嗽', status: 'ENABLED' })
    store.departmentForm.name = '编辑后科室'
    await store.saveDepartment()
    await store.disableDepartment('d1')

    expect(adminJourneyApi.updateDepartment).toHaveBeenCalledWith('d1', expect.objectContaining({
      name: '编辑后科室',
    }))
    expect(adminJourneyApi.disableDepartment).toHaveBeenCalledWith('d1', expect.objectContaining({
      name: '编辑后科室',
    }))
    expect(store.departments).toHaveLength(1)
    expect(store.departments[0].status).toBe('DISABLED')
    expect(store.lastAction).toBe('catalog-department-disable')
  })

  it('creates edits and disables staff through independent actions', async () => {
    const store = useAdminStore()
    store.department = { id: 'd1', name: '呼吸内科' }
    store.staffForm.name = '新护士'
    store.staffForm.staffRole = 'NURSE'
    store.staffForm.title = '主管护师'
    store.staffForm.phone = '13911111111'

    await store.saveStaff()

    expect(adminJourneyApi.createStaff).toHaveBeenCalledWith('d1', expect.objectContaining({
      name: '新护士',
      staffRole: 'NURSE',
    }))
    expect(store.staffList[0]).toMatchObject({ id: 's1', name: '新护士' })

    store.editStaff({ id: 's1', departmentId: 'd1', name: '旧护士', staffRole: 'NURSE', title: '护士', phone: '13900000000', status: 'ACTIVE' })
    store.staffForm.name = '编辑后护士'
    await store.saveStaff()
    await store.disableStaff('s1')

    expect(adminJourneyApi.updateStaff).toHaveBeenCalledWith('s1', 'd1', expect.objectContaining({
      name: '编辑后护士',
      departmentId: 'd1',
    }))
    expect(adminJourneyApi.disableStaff).toHaveBeenCalledWith('s1')
    expect(store.staffList).toHaveLength(1)
    expect(store.staffList[0].status).toBe('DISABLED')
    expect(store.lastAction).toBe('catalog-staff-disable')
  })

  it('loads views creates edits and disables doctors while preserving payload context', async () => {
    const store = useAdminStore()
    store.department = { id: 'd1', name: '呼吸内科' }

    await store.loadDoctors('d1')
    await store.viewDoctorDetail('doc0')

    expect(adminJourneyApi.listDoctors).toHaveBeenCalledWith('d1')
    expect(adminJourneyApi.getDoctor).toHaveBeenCalledWith('doc0')
    expect(store.selectedDoctorDetail).toMatchObject({ doctorProfileId: 'doc0', specialty: '呼吸详情' })

    store.doctorForm.doctorProfileId = undefined
    store.doctorForm.departmentId = 'd1'
    store.doctorForm.name = '新医生'
    store.doctorForm.specialty = '儿科'
    store.doctorForm.registrationFee = 30
    store.doctorForm.consultationCapacity = 9
    store.doctorForm.canRegister = true
    await store.saveDoctor()

    expect(adminJourneyApi.createDoctor).toHaveBeenCalledWith('d1', expect.objectContaining({
      name: '新医生',
      specialty: '儿科',
      registrationFee: 30,
      consultationCapacity: 9,
      canRegister: true,
    }))

    store.editDoctor({ doctorProfileId: 'doc1', departmentId: 'd1', name: '新医生', specialty: '儿科', registrationFee: 30, consultationCapacity: 9, canRegister: true, status: 'ACTIVE' })
    store.doctorForm.name = '编辑后医生'
    await store.saveDoctor()
    await store.toggleDoctorRegisterable('doc1', false)
    await store.disableDoctor('doc1')

    expect(adminJourneyApi.updateDoctor).toHaveBeenCalledWith('doc1', 'd1', expect.objectContaining({
      name: '编辑后医生',
      specialty: '儿科',
    }))
    expect(adminJourneyApi.toggleDoctorRegisterable).toHaveBeenCalledWith('doc1', false, expect.objectContaining({
      name: '编辑后医生',
      departmentId: 'd1',
      specialty: '儿科',
      registrationFee: 30,
      consultationCapacity: 9,
    }))
    expect(adminJourneyApi.disableDoctor).toHaveBeenCalledWith('doc1', expect.objectContaining({
      name: '编辑后医生',
      departmentId: 'd1',
      specialty: '儿科',
      registrationFee: 30,
      consultationCapacity: 9,
    }))
    expect(store.doctors.filter((doctor) => doctor.doctorProfileId === 'doc1')).toHaveLength(1)
    expect(store.doctors.find((doctor) => doctor.doctorProfileId === 'doc1')).toMatchObject({
      canRegister: false,
      status: 'DISABLED',
    })
    expect(store.selectedDoctorDetail).toMatchObject({ doctorProfileId: 'doc1', canRegister: false })
    expect(store.lastAction).toBe('catalog-doctor-disable')
  })

  it('loads and handles diagnosis quality feedback', async () => {
    const store = useAdminStore()

    await store.loadQualityFeedbacks()

    expect(qualityFeedbackApi.list).toHaveBeenCalled()
    expect(store.qualityFeedbacks).toHaveLength(1)
    expect(store.pendingQualityFeedbackCount).toBe(1)
    expect(store.averageQualityFeedbackRating).toBe(4)

    store.qualityFeedbackResponse = '已反馈给门诊团队优化候诊提醒。'
    await store.handleQualityFeedback('qf1')

    expect(qualityFeedbackApi.handle).toHaveBeenCalledWith('qf1', {
      response: '已反馈给门诊团队优化候诊提醒。',
    })
    expect(store.selectedQualityFeedback?.status).toBe('HANDLED')
    expect(store.pendingQualityFeedbackCount).toBe(0)
    expect(store.lastAction).toBe('quality-feedback-handled')
  })
})
