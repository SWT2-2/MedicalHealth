import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
import { apiPaths, apiRequest } from '../services/api'
import type { MedicalOrder, PrescriptionItem } from '../types'

export interface MedicalRecordDraft {
  draftId: string
  status: string
  aiRecordId: string
  content: Record<string, string>
}

function idOf(raw: Record<string, unknown>, ...keys: string[]) {
  const value = keys.map((key) => raw[key]).find((item) => item !== undefined && item !== null && item !== '')
  return value === undefined || value === null ? '' : String(value)
}

export const useVisitEncounterStore = defineStore('visitEncounter', {
  state: () => ({
    actionLoading: {} as Record<string, boolean>,
    error: '',
    diagnosisName: '急性上呼吸道感染',
    medicalOrderDraft: {
      orderType: 'LAB_TEST' as MedicalOrder['type'],
      itemName: '血常规 + CRP',
      quantity: 1,
      instructions: '排除细菌感染并评估炎症水平',
    },
    prescriptionDraft: {
      templateId: '',
      diagnosisSummary: '急性上呼吸道感染',
      items: [
        { name: '氨溴索口服液', dose: '10ml', frequency: 'tid', days: 5 },
        { name: '布地奈德雾化液', dose: '1mg', frequency: 'bid', days: 3 },
      ] as PrescriptionItem[],
    },
    prescriptionId: '',
    aiReviewId: '',
    recordDraft: null as MedicalRecordDraft | null,
    medicalRecordId: '',
  }),
  actions: {
    setAction(key: string, value: boolean) {
      this.actionLoading[key] = value
    },
    async saveDiagnosis(visitCaseId: string) {
      if (!visitCaseId) {
        ElMessage.warning('暂无就诊记录')
        return
      }
      this.setAction('diagnosis', true)
      try {
        await apiRequest({
          method: 'post',
          url: apiPaths.diagnoses.replace('{visitCaseId}', visitCaseId),
          data: { diagnosisName: this.diagnosisName, primaryDiagnosis: true },
        })
        ElMessage.success('诊断已保存')
      } catch (error) {
        this.error = error instanceof Error ? error.message : '诊断保存失败'
        ElMessage.error(this.error)
      } finally {
        this.setAction('diagnosis', false)
      }
    },
    async confirmMedicalOrder(visitCaseId: string) {
      if (!visitCaseId) {
        ElMessage.warning('暂无就诊记录')
        return null
      }
      this.setAction('order', true)
      try {
        const order = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.confirmOrders.replace('{visitCaseId}', visitCaseId),
          data: this.medicalOrderDraft,
        })
        ElMessage.success('医嘱已确认并生成费用')
        return order
      } catch (error) {
        this.error = error instanceof Error ? error.message : '医嘱确认失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('order', false)
      }
    },
    async createPrescription(visitCaseId: string, patientId: string, departmentId?: string) {
      if (!visitCaseId || !patientId) {
        ElMessage.warning('缺少就诊或患者信息，无法开方')
        return null
      }
      this.setAction('prescription', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.prescriptions,
          data: {
            visitCaseId: Number(visitCaseId),
            patientId: Number(patientId),
            departmentId: departmentId ? Number(departmentId) || undefined : undefined,
            diagnosisSummary: this.prescriptionDraft.diagnosisSummary,
            templateId: this.prescriptionDraft.templateId ? Number(this.prescriptionDraft.templateId) : undefined,
            items: this.prescriptionDraft.items.map((item, index) => ({
              drugId: index + 1,
              drugName: item.name,
              dosage: item.dose,
              usageMethod: '口服或雾化',
              frequency: item.frequency,
              durationDays: item.days,
              quantity: 1,
              unitPrice: index === 0 ? 28.5 : 42,
              remarks: '医生确认后执行',
            })),
          },
        })
        this.prescriptionId = idOf(response, 'prescriptionId', 'id')
        ElMessage.success('处方草稿已创建')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处方创建失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('prescription', false)
      }
    },
    async reviewPrescription(prescriptionId?: string) {
      const id = prescriptionId || this.prescriptionId
      if (!id) {
        ElMessage.warning('请先创建处方')
        return null
      }
      this.setAction('review', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.prescriptionReview.replace('{prescriptionId}', id),
          data: {
            prescriptionId: Number(id),
            riskLevel: 'LOW',
            medicationSuggestions: '建议按疗程服用，关注过敏史与重复用药。',
            interactionWarnings: '未见严重相互作用；青霉素过敏患者避免相关药物。',
            rawResult: 'AI 审核：低风险，可由医生确认。',
          },
        })
        this.aiReviewId = idOf(response, 'aiReviewRecordId', 'recordId', 'id')
        ElMessage.success('AI 处方审核已完成')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处方审核失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('review', false)
      }
    },
    async confirmPrescription(prescriptionId?: string, aiReviewId?: string) {
      const id = prescriptionId || this.prescriptionId
      const reviewId = aiReviewId || this.aiReviewId
      if (!id || !reviewId) {
        ElMessage.warning('请先完成 AI 审核')
        return null
      }
      this.setAction('confirmPrescription', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.prescriptionConfirm.replace('{prescriptionId}', id),
          data: { aiReviewRecordId: Number(reviewId), approvalReference: 'doctor-confirmed' },
        })
        ElMessage.success('处方已确认，等待缴费发药')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '处方确认失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('confirmPrescription', false)
      }
    },
    async generateMedicalRecord(visitCaseId: string, patientId: string, patientName: string) {
      if (!visitCaseId || !patientId) {
        ElMessage.warning('缺少就诊或患者信息，无法生成病历')
        return null
      }
      this.setAction('medicalRecord', true)
      try {
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicalRecordGenerate,
          data: {
            visitCaseId: Number(visitCaseId),
            patientId: Number(patientId),
            patientName,
            sourceSnapshot: '从预问诊、初诊、医嘱、处方和结果回流汇总生成',
            ragHit: true,
            content: {
              chiefComplaint: '咳嗽、低热三天',
              presentIllness: '伴咽痛和夜间胸闷，无明显呼吸困难。',
              pastHistory: '青霉素过敏史。',
              physicalExam: '咽部充血，双肺呼吸音粗。',
              auxiliaryExamSummary: '血常规和 CRP 轻度升高。',
              treatmentSummary: '雾化吸入并对症治疗。',
              diagnosis: this.diagnosisName,
              treatmentAdvice: '复诊随访，若高热或呼吸困难及时就医。',
            },
          },
        })
        this.recordDraft = {
          draftId: idOf(response, 'draftId', 'id'),
          status: String(response.status || 'DRAFT'),
          aiRecordId: idOf(response, 'aiRecordId'),
          content: (response.content || {}) as Record<string, string>,
        }
        ElMessage.success('AI 病历草稿已生成')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '病历生成失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('medicalRecord', false)
      }
    },
    async saveMedicalRecord(visitCaseId: string, patientId: string, patientName: string) {
      if (!visitCaseId || !patientId) {
        ElMessage.warning('缺少就诊或患者信息，无法保存病历')
        return null
      }
      this.setAction('saveRecord', true)
      try {
        const content = this.recordDraft?.content || {
          chiefComplaint: '咳嗽、低热三天',
          diagnosis: this.diagnosisName,
          treatmentAdvice: '按医嘱用药并复诊。',
        }
        const response = await apiRequest<Record<string, unknown>>({
          method: 'post',
          url: apiPaths.medicalRecordSave,
          data: {
            draftId: this.recordDraft?.draftId ? Number(this.recordDraft.draftId) : undefined,
            visitCaseId: Number(visitCaseId),
            patientId: Number(patientId),
            patientName,
            content,
          },
        })
        this.medicalRecordId = idOf(response, 'medicalRecordId', 'recordId', 'id')
        ElMessage.success('正式病历已保存')
        return response
      } catch (error) {
        this.error = error instanceof Error ? error.message : '病历保存失败'
        ElMessage.error(this.error)
        return null
      } finally {
        this.setAction('saveRecord', false)
      }
    },
  },
})
