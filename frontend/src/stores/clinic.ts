import { defineStore } from 'pinia'
import type { FlowStep, MedicalOrder, PatientProfile, PrescriptionItem, QueueTicket, TriageResult } from '../types'
import { apiRequest } from '../services/api'
import { useNotificationStore } from './notifications'

export const useClinicStore = defineStore('clinic', {
  state: () => ({
    patient: {
      id: 'P-20260622-001',
      name: '林晓雨',
      gender: '女',
      age: 31,
      phone: '138****1022',
      allergy: '头孢类过敏',
    } as PatientProfile,
    chiefComplaint: '咽痛伴发热 2 天，夜间咳嗽明显，既往有头孢过敏史。',
    triage: {
      recordId: 'AI-TRIAGE-8842',
      department: '呼吸与感染门诊',
      urgency: 'MEDIUM',
      reason: '症状集中在上呼吸道感染相关表现，需排除细菌感染并关注过敏用药风险。',
      recommendedDoctor: '陈岚 主任医师',
      ragHits: ['上呼吸道感染分诊规则', '成人发热初筛路径', '抗菌药物过敏问询模板'],
    } as TriageResult,
    registration: {
      id: 'REG-240622-0912',
      chargeBillId: 'BILL-REG-9012',
      payment: 'PAID',
      department: '呼吸与感染门诊',
      doctor: '陈岚 主任医师',
      time: '2026-06-22 09:30',
    },
    queue: [
      { id: 'QT-001', no: 'A019', patient: '林晓雨', department: '呼吸与感染门诊', status: 'WAITING', eta: '约 8 分钟' },
      { id: 'QT-002', no: 'A020', patient: '周明', department: '呼吸与感染门诊', status: 'WAITING', eta: '约 18 分钟' },
      { id: 'QT-003', no: 'A021', patient: '何月', department: '呼吸与感染门诊', status: 'WAITING', eta: '约 29 分钟' },
    ] as QueueTicket[],
    visitCaseId: 'VISIT-20260622-3008',
    activeTicket: null as QueueTicket | null,
    initialConsultation: '咽部充血，体温 38.2℃，肺部听诊未闻及明显湿啰音。',
    diagnosis: '急性上呼吸道感染，需结合血常规与 CRP 进一步判断。',
    aiSuggestion: {
      id: 'AI-DX-1208',
      differential: ['病毒性上呼吸道感染', '急性扁桃体炎', '支原体感染待排'],
      orders: ['血常规', 'C反应蛋白', '咽拭子病原体检测'],
      treatments: ['雾化吸入', '补液观察', '退热指导'],
      note: 'AI 建议仅作为医生审核参考，所有医嘱需要人工确认。',
    },
    orders: [
      { id: 'ORD-EX-001', type: 'EXAMINATION', name: '胸部 DR', payment: 'PAID', status: 'RESULT_READY' },
      { id: 'ORD-LAB-002', type: 'LAB_TEST', name: '血常规 + CRP', payment: 'PAID', status: 'RESULT_READY' },
      { id: 'ORD-TR-003', type: 'TREATMENT', name: '雾化吸入', payment: 'PAID', status: 'COMPLETED' },
    ] as MedicalOrder[],
    prescription: {
      id: 'RX-20260622-1180',
      template: '上呼吸道感染非头孢模板',
      status: 'CONFIRMED',
      aiReviewId: 'AI-RX-3391',
      risk: 'MEDIUM',
      items: [
        { name: '阿奇霉素片', dose: '0.5g', frequency: '每日一次', days: 3 },
        { name: '布洛芬缓释胶囊', dose: '0.3g', frequency: '必要时', days: 2 },
        { name: '氯雷他定片', dose: '10mg', frequency: '每晚一次', days: 5 },
      ] as PrescriptionItem[],
    },
    medicalTechTask: {
      id: 'MT-CRP-8812',
      status: 'FINAL_RESULT_CONFIRMED',
      sample: '已采样',
      aiReport: 'CRP 轻度升高，白细胞接近正常，支持病毒感染可能性较高。',
      finalResult: '血常规未见明显细菌感染证据，CRP 12mg/L。',
      imageAnalysis: '肺纹理稍增多，未见明确实变影。AI overlay 置信度 0.78。',
    },
    treatmentTask: {
      id: 'TRT-NEB-6621',
      status: 'COMPLETED',
      record: '雾化吸入 15 分钟，患者耐受可，无明显不良反应。',
      manualReview: '无需人工异常闭合',
    },
    bill: {
      total: 286.5,
      paid: 286.5,
      invoiceNo: 'INV-20260622-00091',
      settlement: 'SETTLED',
      refund: 'NONE',
    },
    pharmacy: {
      orderId: 'DSP-20260622-088',
      status: 'DISPENSED',
      prepareLine: '自动配药 3/3 已完成',
      returnStatus: 'NONE',
    },
    archive: {
      status: 'ARCHIVED',
      readiness: 'READY_WITH_WARNINGS',
      warnings: ['RAG 命中包含教学样例知识库', '通知 WebSocket 可由 REST 补拉兜底'],
      recordId: 'MR-20260622-5591',
    },
  }),
  getters: {
    flowSteps(state): FlowStep[] {
      return [
        { key: 'triage', label: 'AI预问诊', status: state.triage.recordId ? 'finish' : 'process' },
        { key: 'register', label: '挂号缴费', status: state.registration.payment === 'PAID' ? 'finish' : 'process' },
        { key: 'queue', label: '候诊接诊', status: state.activeTicket ? 'finish' : 'process' },
        { key: 'orders', label: '检查检验处置', status: state.orders.every((item) => item.payment === 'PAID') ? 'finish' : 'warning' },
        { key: 'rx', label: '处方审核', status: state.prescription.aiReviewId ? 'finish' : 'warning' },
        { key: 'pharmacy', label: '发药', status: state.pharmacy.status === 'DISPENSED' ? 'finish' : 'process' },
        { key: 'archive', label: '病案归档', status: state.archive.status === 'ARCHIVED' ? 'finish' : 'warning' },
      ]
    },
    completionScore(state): number {
      const done = [
        state.triage.recordId,
        state.registration.payment === 'PAID',
        state.orders.every((item) => item.status.includes('READY') || item.status === 'COMPLETED'),
        state.prescription.status === 'CONFIRMED',
        state.pharmacy.status === 'DISPENSED',
        state.archive.status === 'ARCHIVED',
      ].filter(Boolean).length
      return Math.round((done / 6) * 100)
    },
  },
  actions: {
    async runTriage() {
      const result = await apiRequest({ method: 'post', url: '/api/triage/consult', data: { chiefComplaint: this.chiefComplaint } }, this.triage)
      this.triage = result
      useNotificationStore().push({
        type: 'TRIAGE_COMPLETED',
        title: 'AI分诊完成',
        content: `推荐 ${this.triage.department}，医生 ${this.triage.recommendedDoctor}`,
        role: 'PATIENT',
        severity: 'success',
      })
    },
    callNext() {
      const next = this.queue.find((ticket) => ticket.status === 'WAITING')
      if (next) {
        next.status = 'CALLED'
        this.activeTicket = next
        useNotificationStore().push({
          type: 'QUEUE_CHANGED',
          title: `叫号 ${next.no}`,
          content: `${next.patient} 已进入 ${this.departmentText()} 接诊队列。`,
          role: 'DOCTOR',
          severity: 'info',
        })
      }
    },
    acceptVisit() {
      if (this.activeTicket) {
        this.activeTicket.status = 'ACCEPTED'
      }
    },
    confirmOrders() {
      this.orders.forEach((order) => {
        order.payment = 'PAID'
        order.status = order.type === 'TREATMENT' ? 'READY_TO_EXECUTE' : 'READY_TO_PROCESS'
      })
      useNotificationStore().push({
        type: 'MEDICAL_ORDER_CONFIRMED',
        title: '医嘱已确认并生成费用',
        content: '检查、检验和处置订单已进入收费与执行链路。',
        role: 'CASHIER',
        severity: 'warning',
      })
    },
    completeMedicalTech() {
      this.medicalTechTask.status = 'FINAL_RESULT_CONFIRMED'
      this.orders.filter((order) => order.type !== 'TREATMENT').forEach((order) => {
        order.status = 'RESULT_READY'
      })
      useNotificationStore().push({
        type: 'MEDICAL_RESULT_COMPLETED',
        title: '医技结果完成',
        content: this.medicalTechTask.finalResult,
        role: 'DOCTOR',
        severity: 'success',
      })
    },
    completeTreatment() {
      this.treatmentTask.status = 'COMPLETED'
      this.orders.filter((order) => order.type === 'TREATMENT').forEach((order) => {
        order.status = 'COMPLETED'
      })
    },
    reviewPrescription() {
      this.prescription.aiReviewId = 'AI-RX-3391'
      this.prescription.risk = 'MEDIUM'
      useNotificationStore().push({
        type: 'AI_HIGH_RISK',
        title: '处方审核返回风险提示',
        content: '检测到过敏史相关风险，已改用非头孢模板并等待医生确认。',
        role: 'DOCTOR',
        severity: 'danger',
      })
    },
    dispense() {
      this.pharmacy.status = 'DISPENSED'
      useNotificationStore().push({
        type: 'DISPENSE_COMPLETED',
        title: '药房完成发药',
        content: '患者可在移动端查看取药状态和处方明细。',
        role: 'PATIENT',
        severity: 'success',
      })
    },
    archiveCase() {
      this.archive.status = 'ARCHIVED'
      useNotificationStore().push({
        type: 'CASE_ARCHIVE_READY',
        title: '病案已归档',
        content: `正式病历 ${this.archive.recordId} 已关联完整就诊资料。`,
        role: 'DOCTOR',
        severity: 'success',
      })
    },
    departmentText() {
      return this.registration.department
    },
  },
})
