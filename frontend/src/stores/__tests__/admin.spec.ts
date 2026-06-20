import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useAdminStore } from '../admin'
import { adminJourneyApi } from '@/api/modules'

vi.mock('@/api/modules', () => ({
  adminJourneyApi: {
    permissions: vi.fn(async () => ({ permissions: ['menu.admin'] })),
    listDepartments: vi.fn(async () => [{ id: 'd0', name: '呼吸内科', status: 'ENABLED' }]),
    createDepartment: vi.fn(async (payload) => ({ id: 'd1', code: 'ADM1', name: payload.name, status: 'ENABLED' })),
    updateDepartment: vi.fn(async (departmentId, payload) => ({ id: departmentId, code: 'ADM1', name: payload.name, status: 'ENABLED' })),
    listStaff: vi.fn(async () => ({ records: [] })),
    createStaff: vi.fn(async () => ({ id: 's1', name: '管理端护士', status: 'ACTIVE' })),
    disableStaff: vi.fn(async (staffId) => ({ id: staffId, status: 'DISABLED' })),
    createDoctor: vi.fn(async () => ({ id: 'doc1', doctorProfileId: 'doc1', name: '管理端医生' })),
    updateDoctor: vi.fn(async (doctorProfileId) => ({ id: doctorProfileId, doctorProfileId, name: '管理端医生更新' })),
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
})
