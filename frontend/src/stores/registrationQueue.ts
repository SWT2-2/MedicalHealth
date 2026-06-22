import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'

export interface ScheduleOption {
  scheduleId: string
  doctorProfileId: string
  staffId: string
  doctorName: string
  departmentId: string
  departmentName: string
  scheduleDate: string
  timeSlot: string
  remainingQuota: number
  registrationFee: number
}

export interface RegistrationRow {
  id: string
  registrationId?: string
  chargeBillId?: string
  paymentStatus?: string
  status?: string
  departmentName?: string
  doctorName?: string
  appointmentDate?: string
  timeSlot?: string
}

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

function normalizeSchedule(raw: Record<string, unknown>): ScheduleOption {
  return {
    scheduleId: idOf(raw, 'scheduleId', 'id'),
    doctorProfileId: idOf(raw, 'doctorProfileId'),
    staffId: idOf(raw, 'staffId', 'doctorStaffId'),
    doctorName: String(raw.doctorName || '未命名医生'),
    departmentId: idOf(raw, 'departmentId'),
    departmentName: String(raw.departmentName || '未分配科室'),
    scheduleDate: String(raw.scheduleDate || raw.appointmentDate || ''),
    timeSlot: String(raw.timeSlot || ''),
    remainingQuota: Number(raw.remainingQuota || 0),
    registrationFee: Number(raw.registrationFee || 0),
  }
}

function normalizeRegistration(raw: Record<string, unknown>): RegistrationRow {
  return {
    id: idOf(raw, 'registrationId', 'id'),
    registrationId: idOf(raw, 'registrationId', 'id'),
    chargeBillId: idOf(raw, 'chargeBillId'),
    paymentStatus: String(raw.paymentStatus || raw.payment || ''),
    status: String(raw.status || ''),
    departmentName: String(raw.departmentName || raw.department || ''),
    doctorName: String(raw.doctorName || raw.doctor || ''),
    appointmentDate: String(raw.appointmentDate || raw.scheduleDate || ''),
    timeSlot: String(raw.timeSlot || ''),
  }
}

export const useRegistrationQueueStore = defineStore('registrationQueue', {
  state: () => ({
    loading: false,
    actionLoading: {} as Record<string, boolean>,
    error: '',
    schedules: [] as ScheduleOption[],
    registrations: [] as RegistrationRow[],
    selectedScheduleId: '',
    patientIdInput: '',
  }),
  getters: {
    selectedSchedule(state) {
      return state.schedules.find((item) => item.scheduleId === state.selectedScheduleId) || state.schedules[0]
    },
    latestRegistration(state) {
      return state.registrations[0]
    },
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async loadSchedules(params: Record<string, unknown> = {}) {
      this.loading = true
      this.error = ''
      try {
        const result = await apiRequest<unknown[]>({ method: 'get', url: apiPaths.availableSchedules, params })
        this.schedules = result.map((item) => normalizeSchedule(item as Record<string, unknown>))
        if (!this.selectedScheduleId && this.schedules[0]) this.selectedScheduleId = this.schedules[0].scheduleId
      } catch (error) {
        this.error = error instanceof Error ? error.message : '可挂号排班加载失败'
      } finally {
        this.loading = false
      }
    },
    async loadRegistrations() {
      try {
        const result = await apiRequest<unknown[]>({ method: 'get', url: apiPaths.registrations })
        this.registrations = result.map((item) => normalizeRegistration(item as Record<string, unknown>))
      } catch (error) {
        this.error = error instanceof Error ? error.message : '挂号记录加载失败'
      }
    },
    async createRegistration(fallbackPatientId?: string) {
      const schedule = this.selectedSchedule
      if (!schedule?.scheduleId) {
        ElMessage.warning('请先选择可用排班')
        return null
      }
      const patientId = this.patientIdInput || fallbackPatientId
      this.setAction('create', true)
      try {
        const registration = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.registrations,
          data: {
            patientId: patientId ? Number(patientId) || undefined : undefined,
            scheduleId: Number(schedule.scheduleId),
            departmentId: Number(schedule.departmentId) || undefined,
            departmentName: schedule.departmentName,
            doctorProfileId: Number(schedule.doctorProfileId) || undefined,
            doctorStaffId: Number(schedule.staffId) || undefined,
            doctorName: schedule.doctorName,
            appointmentDate: schedule.scheduleDate,
            timeSlot: schedule.timeSlot,
            registrationFee: schedule.registrationFee,
          },
        })
        const row = normalizeRegistration(registration)
        this.registrations = [row, ...this.registrations.filter((item) => item.id !== row.id)]
        ElMessage.success('挂号已创建，请完成模拟缴费进入候诊')
        return row
      } catch (error) {
        this.error = error instanceof Error ? error.message : '挂号创建失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('create', false)
      }
    },
    async cancelRegistration(registrationId?: string) {
      const id = registrationId || this.latestRegistration?.id
      if (!id) {
        ElMessage.warning('暂无可取消挂号')
        return
      }
      this.setAction('cancel', true)
      try {
        await apiRequest({
          method: 'post',
          url: apiPaths.registrationCancel.replace('{registrationId}', id),
          data: { reason: '患者主动取消' },
        })
        await this.loadRegistrations()
        ElMessage.success('挂号已取消')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '退号失败'
        ElMessage.error(this.error)
      } finally {
        this.setAction('cancel', false)
      }
    },
  },
})
