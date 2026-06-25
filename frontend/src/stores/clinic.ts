import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import type { FlowStep, MedicalOrder, PatientProfile, PrescriptionItem, QueueTicket, TriageResult } from '../types'
import { apiPaths, apiRequest } from '../services/api'
import { useAuthStore } from './auth'

const emptyPatient: PatientProfile = {
  id: '',
  name: '',
  gender: '',
  age: 0,
  phone: '',
  allergy: '',
}

const emptyTriage: TriageResult = {
  recordId: '',
  sessionId: '',
  departmentId: '',
  department: '',
  urgency: '',
  reason: '',
  recommendedDoctor: '',
  recommendedDoctors: [],
  ragHits: [],
  aiStatus: '',
}

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

function normalizeQueueTicket(raw: Record<string, unknown>): QueueTicket {
  const id = idOf(raw, 'id', 'ticketId', 'queueTicketId')
  const queueNo = raw.queueNo || raw.no || id
  return {
    id,
    no: String(raw.no || raw.ticketNo || (queueNo ? `Q${String(queueNo).padStart(3, '0')}` : '-')),
    patient: String(raw.patient || raw.patientName || (raw.patientId ? `患者 ${raw.patientId}` : '待接诊患者')),
    department: String(raw.department || raw.departmentName || ''),
    status: String(raw.status || ''),
    eta: String(raw.eta || raw.appointmentDate || ''),
  }
}

function compactStrings(value: unknown): string[] {
  if (!value) return []
  if (Array.isArray(value)) {
    return value
      .map((item) => {
        if (typeof item === 'string') return item
        if (item && typeof item === 'object') {
          const row = item as Record<string, unknown>
          return String(row.doctorName || row.name || row.summary || row.reason || row.title || '').trim()
        }
        return String(item || '').trim()
      })
      .filter(Boolean)
  }
  return String(value)
    .split(/[，,；;、\n]/)
    .map((item) => item.trim())
    .filter(Boolean)
}

function normalizeTriageResult(raw: unknown): TriageResult {
  const row = (raw && typeof raw === 'object' ? raw : {}) as Record<string, unknown>
  const recommendedDoctors = compactStrings(row.recommendedDoctors || row.recommendedDoctor || row.doctors)
  const ragHits = compactStrings(row.ragHitSummary || row.ragHits || row.ragHit || row.evidenceSummary)
  return {
    recordId: idOf(row, 'recordId', 'triageRecordId', 'aiRecordId', 'sessionId', 'id'),
    sessionId: idOf(row, 'sessionId', 'preConsultationSessionId'),
    departmentId: idOf(row, 'departmentId', 'recommendedDepartmentId'),
    department: String(row.departmentName || row.department || row.recommendedDepartment || ''),
    urgency: String(row.urgency || row.urgencyLevel || '') as TriageResult['urgency'],
    reason: String(row.reason || row.recommendReason || row.summary || '已生成分诊建议，请结合线下医生判断。'),
    recommendedDoctor: recommendedDoctors[0] || String(row.recommendedDoctor || row.doctorName || ''),
    recommendedDoctors,
    ragHits,
    aiStatus: String(row.aiStatus || row.status || (row.aiRecordId ? 'AI_COMPLETED' : '')),
  }
}

export const useClinicStore = defineStore('clinic', {
  state: () => ({
    loading: false,
    error: '',
    actionLoading: {} as Record<string, boolean>,
    patient: { ...emptyPatient },
    chiefComplaint: '',
    triage: { ...emptyTriage },
    registration: {
      id: '',
      chargeBillId: '',
      payment: 'UNPAID',
      department: '',
      doctor: '',
      time: '',
    },
    queue: [] as QueueTicket[],
    visitCaseId: '',
    activeTicket: null as QueueTicket | null,
    initialConsultation: '',
    diagnosis: '',
    aiSuggestion: {
      id: '',
      differential: [] as string[],
      orders: [] as string[],
      treatments: [] as string[],
      note: '',
    },
    orders: [] as MedicalOrder[],
    prescription: {
      id: '',
      template: '',
      status: '',
      aiReviewId: '',
      risk: '',
      items: [] as PrescriptionItem[],
    },
    medicalTechTask: {
      id: '',
      status: '',
      collectionStatus: '',
      aiReport: '',
      finalResult: '',
      imageAnalysis: '',
    },
    treatmentTask: {
      id: '',
      status: '',
      record: '',
      manualReview: '',
    },
    bill: {
      total: 0,
      paid: 0,
      invoiceNo: '',
      settlement: '',
      refund: '',
    },
    pharmacy: {
      orderId: '',
      status: '',
      prepareLine: '',
      returnStatus: '',
    },
    archive: {
      status: '',
      readiness: '',
      warnings: [] as string[],
      recordId: '',
    },
  }),
  getters: {
    hasCase: (state) => Boolean(state.visitCaseId || state.patient.id),
    flowSteps(state): FlowStep[] {
      return [
        { key: 'triage', label: 'AI预问诊', status: state.triage.recordId ? 'finish' : 'wait' },
        { key: 'register', label: '挂号缴费', status: state.registration.payment === 'PAID' ? 'finish' : 'wait' },
        { key: 'queue', label: '候诊接诊', status: state.activeTicket ? 'finish' : 'process' },
        { key: 'orders', label: '检查检验处置', status: state.orders.length && state.orders.every((item) => item.payment === 'PAID') ? 'finish' : 'wait' },
        { key: 'rx', label: '处方审核', status: state.prescription.aiReviewId ? 'finish' : 'wait' },
        { key: 'pharmacy', label: '发药', status: state.pharmacy.status === 'DISPENSED' ? 'finish' : 'wait' },
        { key: 'archive', label: '病案归档', status: state.archive.status === 'ARCHIVED' ? 'finish' : 'wait' },
      ]
    },
    completionScore(state): number {
      const done = [
        state.triage.recordId,
        state.registration.payment === 'PAID',
        state.orders.length && state.orders.every((item) => item.status.includes('READY') || item.status === 'COMPLETED'),
        state.prescription.status === 'CONFIRMED',
        state.pharmacy.status === 'DISPENSED',
        state.archive.status === 'ARCHIVED',
      ].filter(Boolean).length
      return Math.round((done / 6) * 100)
    },
  },
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    setError(error: unknown, message: string) {
      this.error = error instanceof Error ? error.message : message
      ElMessage.error(this.error)
    },
    async initialize() {
      this.loading = true
      this.error = ''
      const auth = useAuthStore()
      const doctorProfileId = auth.activeRole === 'DOCTOR' ? auth.session?.user.profileId : undefined
      const canReadPatient = auth.activeRole === 'PATIENT' && auth.hasPermission('patient:portal')
      const canReadDoctor = auth.activeRole === 'DOCTOR' && auth.hasPermission('outpatient:visit')
      const canReadBilling = auth.activeRole === 'CASHIER' && auth.hasPermission('billing:cashier')
      const canReadPharmacy = auth.activeRole === 'PHARMACY' && auth.hasPermission('pharmacy:dispense')
      const canReadMedicalTech = auth.hasPermission('medical-tech:task')
      const canReadTreatment = auth.activeRole === 'TREATMENT' && auth.hasPermission('treatment:task')
      const queueRequest = doctorProfileId
        ? apiRequest<QueueTicket[]>({ method: 'get', url: apiPaths.queue, params: { doctorProfileId } })
        : Promise.resolve([] as QueueTicket[])
      try {
        const [patient, overview, queue, bills, pharmacy, medicalTech, treatment] = await Promise.allSettled([
          canReadPatient
            ? apiRequest<Partial<PatientProfile>>({ method: 'get', url: apiPaths.patientProfile })
            : Promise.resolve(null),
          canReadDoctor
            ? apiRequest<Record<string, unknown>>({ method: 'get', url: apiPaths.doctorVisitOverviews })
            : Promise.resolve(null),
          queueRequest,
          canReadBilling
            ? apiRequest<unknown[]>({ method: 'get', url: apiPaths.chargeBills })
            : Promise.resolve([]),
          canReadPharmacy
            ? apiRequest<unknown[]>({ method: 'get', url: apiPaths.pharmacyQueue })
            : Promise.resolve([]),
          canReadMedicalTech
            ? apiRequest<unknown[]>({ method: 'get', url: apiPaths.medicalTechMine })
            : Promise.resolve([]),
          canReadTreatment
            ? apiRequest<unknown[]>({ method: 'get', url: apiPaths.treatmentMine })
            : Promise.resolve([]),
        ])
        if (patient.status === 'fulfilled' && patient.value) {
          this.patient = { ...emptyPatient, ...patient.value }
        }
        if (overview.status === 'fulfilled' && overview.value) {
          this.applyOverview(overview.value)
        }
        if (queue.status === 'fulfilled') {
          this.queue = Array.isArray(queue.value)
            ? queue.value.map((item) => normalizeQueueTicket(item as unknown as Record<string, unknown>))
            : []
          this.activeTicket = this.queue.find((item) => ['CALLED', 'IN_CONSULTATION', 'ACCEPTED'].includes(item.status)) || null
        }
        if (bills.status === 'fulfilled') {
          this.applyBills(bills.value)
        }
        if (pharmacy.status === 'fulfilled') {
          this.applyPharmacy(pharmacy.value)
        }
        if (medicalTech.status === 'fulfilled') {
          this.applyMedicalTech(medicalTech.value)
        }
        if (treatment.status === 'fulfilled') {
          this.applyTreatment(treatment.value)
        }
      } catch (error) {
        this.error = error instanceof Error ? error.message : '业务数据加载失败'
      } finally {
        this.loading = false
      }
    },
    applyOverview(data: Record<string, unknown>) {
      const first = Array.isArray(data) ? data[0] as Record<string, unknown> : data
      this.visitCaseId = String(first.visitCaseId || first.id || this.visitCaseId || '')
      this.patient = { ...this.patient, ...(first.patient as PatientProfile || {}) }
      this.chiefComplaint = String(first.chiefComplaint || first.preConsultationSummary || this.chiefComplaint || '')
      this.initialConsultation = String(first.initialConsultation || this.initialConsultation || '')
      this.diagnosis = String(first.diagnosis || this.diagnosis || '')
      this.orders = ((first.orders || first.medicalOrders || []) as MedicalOrder[])
      this.registration = {
        ...this.registration,
        ...((first.registration || first.registrationInfo || {}) as typeof this.registration),
        chargeBillId: String((first.registration as { chargeBillId?: string })?.chargeBillId || (first.chargeBill as { id?: string })?.id || this.registration.chargeBillId || ''),
      }
      this.prescription = { ...this.prescription, ...(first.prescription as typeof this.prescription || {}) }
      this.triage = normalizeTriageResult(first.triage || this.triage)
      this.archive = { ...this.archive, ...(first.archive as typeof this.archive || {}) }
    },
    applyBills(data: unknown) {
      const rows = Array.isArray(data) ? data as Array<Record<string, unknown>> : []
      const paid = rows.reduce((sum, row) => sum + Number(row.amount || row.paidAmount || 0), 0)
      this.bill = {
        total: paid,
        paid,
        invoiceNo: String(rows[0]?.invoiceNo || ''),
        settlement: String(rows[0]?.settlementStatus || ''),
        refund: String(rows[0]?.refundStatus || ''),
      }
      if (rows[0]?.id || rows[0]?.chargeBillId) {
        this.registration.chargeBillId = String(rows[0].id || rows[0].chargeBillId)
      }
    },
    applyPharmacy(data: unknown) {
      const row = Array.isArray(data) ? data[0] as Record<string, unknown> | undefined : data as Record<string, unknown>
      if (!row) return
      this.pharmacy = {
        orderId: String(row.orderId || row.id || ''),
        status: String(row.status || ''),
        prepareLine: String(row.prepareLine || row.prepareStatus || ''),
        returnStatus: String(row.returnStatus || ''),
      }
      this.prescription.items = (row.items || this.prescription.items || []) as PrescriptionItem[]
    },
    applyMedicalTech(data: unknown) {
      const row = Array.isArray(data) ? data[0] as Record<string, unknown> | undefined : data as Record<string, unknown>
      if (!row) return
      this.medicalTechTask = {
        id: String(row.id || row.taskId || ''),
        status: String(row.status || ''),
        collectionStatus: String(row.collectionStatus || ''),
        aiReport: String(row.aiReport || row.aiPreliminaryReport || ''),
        finalResult: String(row.finalResult || ''),
        imageAnalysis: String(row.imageAnalysis || ''),
      }
    },
    applyTreatment(data: unknown) {
      const row = Array.isArray(data) ? data[0] as Record<string, unknown> | undefined : data as Record<string, unknown>
      if (!row) return
      this.treatmentTask = {
        id: String(row.id || row.taskId || ''),
        status: String(row.status || ''),
        record: String(row.record || row.executionRecord || ''),
        manualReview: String(row.manualReview || ''),
      }
    },
    async runTriage() {
      if (!this.chiefComplaint.trim()) {
        ElMessage.warning('请先录入主诉')
        return
      }
      this.setAction('triage', true)
      try {
        const result = await apiRequest<unknown>({ method: 'post', url: apiPaths.triage, data: { chiefComplaint: this.chiefComplaint } })
        this.triage = normalizeTriageResult(result)
        ElMessage.success('分诊提交成功')
      } catch (error) {
        this.setError(error, '分诊提交失败')
      } finally {
        this.setAction('triage', false)
      }
    },
    async callNext() {
      this.setAction('callNext', true)
      try {
        const doctorProfileId = useAuthStore().session?.user.profileId
        if (!doctorProfileId) {
          ElMessage.warning('当前医生账号未绑定医生档案，无法叫号')
          return
        }
        const next = await apiRequest<QueueTicket>({
          method: 'post',
          url: '/api/registrations/queue/call-next',
          params: { doctorProfileId },
        })
        this.activeTicket = normalizeQueueTicket(next as unknown as Record<string, unknown>)
        await this.initialize()
        ElMessage.success('已呼叫下一位患者')
      } catch (error) {
        this.setError(error, '叫号失败')
      } finally {
        this.setAction('callNext', false)
      }
    },
    async handleQueueTicket(ticket: QueueTicket) {
      if (!ticket.id) {
        ElMessage.warning('候诊票据缺少编号')
        return
      }
      if (['IN_CONSULTATION', 'ACCEPTED', 'DONE', 'COMPLETED'].includes(ticket.status)) {
        this.activeTicket = ticket
        ElMessage.success('已切换当前候诊记录')
        return
      }
      const shouldAccept = ticket.status === 'CALLED'
      const action = shouldAccept ? 'acceptQueueTicket' : 'callQueueTicket'
      const path = shouldAccept ? apiPaths.queueAccept : apiPaths.queueCall
      this.setAction(action, true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: path.replace('{ticketId}', ticket.id),
          data: {},
        })
        this.activeTicket = normalizeQueueTicket(result)
        await this.initialize()
        ElMessage.success(shouldAccept ? '患者已接诊' : '已呼叫该患者')
      } catch (error) {
        this.setError(error, shouldAccept ? '接诊失败' : '呼叫失败')
      } finally {
        this.setAction(action, false)
      }
    },
    async acceptVisit() {
      if (!this.visitCaseId) {
        ElMessage.warning('暂无可接诊的就诊记录')
        return
      }
      this.setAction('acceptVisit', true)
      try {
        await apiRequest({
          method: 'put',
          url: apiPaths.initialConsultation.replace('{visitCaseId}', this.visitCaseId),
          data: {
            chiefComplaint: this.chiefComplaint || '患者未填写主诉',
            presentIllness: this.initialConsultation || '初诊记录待补充',
            physicalExam: this.diagnosis || '体格检查待补充',
          },
        })
        ElMessage.success('接诊信息已保存')
      } catch (error) {
        this.setError(error, '接诊信息保存失败')
      } finally {
        this.setAction('acceptVisit', false)
      }
    },
    async confirmOrders() {
      if (!this.visitCaseId) {
        ElMessage.warning('暂无可确认医嘱的就诊记录')
        return
      }
      this.setAction('confirmOrders', true)
      try {
        const target = this.orders[0] || {
          type: 'LAB_TEST',
          name: '血常规 + CRP',
          payment: 'UNPAID',
          status: 'DRAFT',
        }
        const order = await apiRequest<MedicalOrder>({
          method: 'post',
          url: apiPaths.confirmOrders.replace('{visitCaseId}', this.visitCaseId),
          data: {
            orderType: target.type,
            itemName: target.name,
            quantity: 1,
            instructions: this.aiSuggestion.note || '医生人工确认后执行',
          },
        })
        const existingIndex = this.orders.findIndex((item) => item.id === order.id)
        if (existingIndex >= 0) this.orders.splice(existingIndex, 1, order)
        else this.orders.push(order)
        await this.initialize()
        ElMessage.success('医嘱已确认')
      } catch (error) {
        this.setError(error, '医嘱确认失败')
      } finally {
        this.setAction('confirmOrders', false)
      }
    },
    async generateAiSuggestion() {
      if (!this.visitCaseId) {
        ElMessage.warning('暂无可生成建议的就诊记录')
        return
      }
      this.setAction('aiSuggestion', true)
      try {
        const result = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.aiSuggestions.replace('{visitCaseId}', this.visitCaseId),
          data: {
            suggestionType: 'DIAGNOSIS',
            contentJson: JSON.stringify({
              chiefComplaint: this.chiefComplaint,
              initialConsultation: this.initialConsultation,
              diagnosis: this.diagnosis,
            }),
            source: 'DOCTOR_WORKBENCH',
          },
        })
        const contentJson = String(result.contentJson || '{}')
        const content = JSON.parse(contentJson) as Record<string, unknown>
        this.aiSuggestion = {
          id: String(result.id || ''),
          differential: Array.isArray(content.differential) ? content.differential.map(String) : [],
          orders: Array.isArray(content.orders) ? content.orders.map(String) : [],
          treatments: Array.isArray(content.treatments) ? content.treatments.map(String) : [],
          note: String(content.note || content.summary || contentJson),
        }
        ElMessage.success('辅助建议已生成')
      } catch (error) {
        this.setError(error, '辅助建议生成失败')
      } finally {
        this.setAction('aiSuggestion', false)
      }
    },
    async completeMedicalTech() {
      if (!this.medicalTechTask.id) {
        ElMessage.warning('暂无可确认的医技任务')
        return
      }
      this.setAction('medicalTech', true)
      try {
        await apiRequest({
          method: 'post',
          url: apiPaths.medicalTechFinalResult.replace('{taskId}', this.medicalTechTask.id),
          data: {
            resultContent: this.medicalTechTask.finalResult || '未见明显异常，结合临床复核。',
            conclusion: this.medicalTechTask.finalResult || '结果已由医技医生确认',
          },
        })
        await this.initialize()
        ElMessage.success('医技结果已确认')
      } catch (error) {
        this.setError(error, '医技结果确认失败')
      } finally {
        this.setAction('medicalTech', false)
      }
    },
    async startTreatment() {
      if (!this.treatmentTask.id) {
        ElMessage.warning('暂无可执行的处置任务')
        return
      }
      this.setAction('startTreatment', true)
      try {
        await apiRequest({ method: 'post', url: apiPaths.treatmentStart.replace('{taskId}', this.treatmentTask.id) })
        await this.initialize()
        ElMessage.success('处置已开始')
      } catch (error) {
        this.setError(error, '处置开始失败')
      } finally {
        this.setAction('startTreatment', false)
      }
    },
    async completeTreatment() {
      if (!this.treatmentTask.id) {
        ElMessage.warning('暂无可完成的处置任务')
        return
      }
      this.setAction('treatment', true)
      try {
        await apiRequest({
          method: 'post',
          url: apiPaths.treatmentComplete.replace('{taskId}', this.treatmentTask.id),
          data: {
            executionSummary: this.treatmentTask.record,
            materialsUsed: '按门诊处置项目登记',
          },
        })
        await this.initialize()
        ElMessage.success('处置已完成')
      } catch (error) {
        this.setError(error, '处置完成失败')
      } finally {
        this.setAction('treatment', false)
      }
    },
    async reviewPrescription() {
      if (!this.prescription.id) {
        ElMessage.warning('暂无可审核的处方')
        return
      }
      this.setAction('reviewPrescription', true)
      try {
        const result = await apiRequest<Record<string, string>>({
          method: 'post',
          url: apiPaths.prescriptionReview.replace('{prescriptionId}', this.prescription.id),
          data: {
            prescriptionId: this.prescription.id,
            riskLevel: this.prescription.risk || 'LOW',
            medicationSuggestions: '结合诊断、过敏史和相互作用完成 AI 辅助审核。',
            interactionWarnings: this.patient.allergy ? `需避开过敏史：${this.patient.allergy}` : '未见明确相互作用风险',
            rawResult: 'AI_REVIEW_COMPLETED',
          },
        })
        this.prescription.aiReviewId = String(result.aiReviewRecordId || result.recordId || result.id || '')
        this.prescription.risk = String(result.riskLevel || result.risk || this.prescription.risk || 'LOW')
        ElMessage.success('处方审核完成')
      } catch (error) {
        this.setError(error, '处方审核失败')
      } finally {
        this.setAction('reviewPrescription', false)
      }
    },
    async confirmCharge() {
      if (!this.registration.chargeBillId) {
        ElMessage.warning('暂无可确认的收费单')
        return
      }
      this.setAction('charge', true)
      try {
        await apiRequest({
          method: 'post',
          url: apiPaths.payChargeBill.replace('{chargeBillId}', this.registration.chargeBillId),
          data: { paymentMethod: 'SIMULATED_CASH', operatorSource: 'cashier-demo', traceId: localStorage.getItem('cloudclinic.traceId') || undefined },
        })
        this.registration.payment = 'PAID'
        await this.initialize()
        ElMessage.success('缴费已完成，请查看候诊提示并等待叫号')
      } catch (error) {
        this.setError(error, '收费确认失败')
      } finally {
        this.setAction('charge', false)
      }
    },
    async dispense() {
      if (!this.pharmacy.orderId) {
        ElMessage.warning('暂无可发药的处方')
        return
      }
      this.setAction('dispense', true)
      try {
        await apiRequest({
          method: 'post',
          url: apiPaths.pharmacyDispense.replace('{orderId}', this.pharmacy.orderId),
          data: { remarks: '窗口核对后发药' },
        })
        await this.initialize()
        ElMessage.success('发药已确认')
      } catch (error) {
        this.setError(error, '发药确认失败')
      } finally {
        this.setAction('dispense', false)
      }
    },
    async archiveCase() {
      if (!this.visitCaseId) {
        ElMessage.warning('暂无可归档的就诊记录')
        return
      }
      this.setAction('archive', true)
      try {
        const result = await apiRequest<typeof this.archive>({ method: 'post', url: apiPaths.archive, data: { visitCaseId: this.visitCaseId } })
        this.archive = { ...this.archive, ...result }
        ElMessage.success('病历已归档')
      } catch (error) {
        this.setError(error, '病历归档失败')
      } finally {
        this.setAction('archive', false)
      }
    },
    departmentText() {
      return this.registration.department || this.patient.name || '当前队列'
    },
  },
})
