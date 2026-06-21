<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  DocumentChecked,
  Files,
  FirstAidKit,
  MagicStick,
  Memo,
  Refresh,
  Tickets,
} from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { useClinicalStore } from '@/stores/clinical'

const auth = useAuthStore()
const clinical = useClinicalStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '叫号接诊', value: clinical.queueTicketId ? `queueTicketId ${clinical.queueTicketId}` : '待处理', icon: Tickets },
  { label: '初诊诊断', value: clinical.visitCaseId ? `visitCaseId ${clinical.visitCaseId}` : '待处理', icon: Memo },
  { label: 'AI 建议', value: clinical.aiSuggestion?.aiRecordId ? `aiRecordId ${clinical.aiSuggestion.aiRecordId}` : '待处理', icon: MagicStick },
  { label: '医嘱处方', value: clinical.prescriptionId ? `prescriptionId ${clinical.prescriptionId}` : '待处理', icon: DocumentChecked },
  { label: '病历归档', value: clinical.archiveStatus || '待处理', icon: Files },
])

const currentVisit = computed(() => clinical.visitCase ?? clinical.visitOverviews[0])
const activeAiStream = computed(() => clinical.activeAiStreamKey ? clinical.aiStreams[clinical.activeAiStreamKey] : undefined)
const medicalOrderReviewStatus = computed(() => {
  if (clinical.pendingMedicalOrders.length) return { label: 'AI 建议待复核', type: 'warning' as const }
  if (clinical.medicalOrders.length) return { label: '已确认医嘱', type: 'success' as const }
  return { label: '等待 AI 建议', type: 'info' as const }
})
const prescriptionReviewTag = computed(() => {
  if (clinical.prescriptionReviewState === 'REVIEWED') {
    return { label: 'AI 审核完成，待医生确认', type: 'success' as const }
  }
  if (clinical.prescriptionReviewState === 'STALE') {
    return { label: '审核已失效，请重新审核', type: 'danger' as const }
  }
  return { label: '待 AI 审核', type: 'info' as const }
})
const prescriptionReviewChangedMessage = computed(() => (
  clinical.prescriptionReviewState === 'STALE' ? '处方草稿已变更，请重新执行 AI 辅助审核。' : undefined
))
const medicalRecordWorkflowTag = computed(() => {
  if (clinical.archiveStatus) return { label: '就诊已归档', type: 'success' as const }
  if (clinical.medicalRecordId) return { label: '正式病历已保存', type: 'success' as const }
  if (clinical.medicalRecordDraftId) return { label: '草稿待确认', type: 'warning' as const }
  return { label: '待生成草稿', type: 'info' as const }
})

watch(
  () => clinical.prescriptionDraftSignature,
  (signature, previous) => {
    if (!previous || signature === previous) return
    if ((clinical.prescription || clinical.aiReview) && clinical.prescriptionReviewDraftSignature !== signature) {
      clinical.invalidatePrescriptionReview('draft-changed')
    }
  },
)

onMounted(() => {
  void clinical.loadPrescriptionTemplates()
})

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page doctor-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><FirstAidKit /></el-icon></span>
        <div>
          <h1>医生端</h1>
          <p>叫号、接诊、初诊、AI 辅助、医嘱、处方、病历和病案归档</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="clinical.runDoctorReception()">刷新队列</el-button>
        <el-button @click="router.push('/patient')">患者端</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="医生业务流程">
      <div v-for="step in flowSteps" :key="step.label" class="journey-step">
        <el-icon><component :is="step.icon" /></el-icon>
        <span>{{ step.label }}</span>
        <strong>{{ step.value }}</strong>
      </div>
    </section>

    <section class="role-layout">
      <div class="role-column">
        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Reception</span>
              <h2>候诊队列、叫号与接诊</h2>
            </div>
            <el-button
              data-testid="doctor-reception"
              type="primary"
              :loading="clinical.loading"
              @click="clinical.runDoctorReception()"
            >
              叫号接诊
            </el-button>
          </div>

          <el-table :data="clinical.queueTicket ? [clinical.queueTicket] : clinical.queue" empty-text="等待队列数据">
            <el-table-column prop="id" label="queueTicketId" width="138" />
            <el-table-column prop="registrationId" label="registrationId" width="138" />
            <el-table-column prop="patientId" label="patientId" width="120" />
            <el-table-column prop="queueNo" label="队号" width="80" />
            <el-table-column prop="status" label="状态" min-width="110" />
          </el-table>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Clinical Plan</span>
              <h2>初诊、诊断、AI 建议与医嘱</h2>
            </div>
            <el-button
              data-testid="doctor-clinical-plan"
              type="success"
              :disabled="!clinical.visitCaseId"
              :loading="clinical.loading"
              @click="clinical.runDoctorClinicalPlan()"
            >
              生成诊疗计划
            </el-button>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="visitCaseId"><span data-testid="doctor-visit-case-id">{{ clinical.visitCaseId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="patientId">{{ clinical.patientId || currentVisit?.patientId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="预问诊摘要">{{ clinical.triage?.summary || currentVisit?.triageSummary || '-' }}</el-descriptions-item>
            <el-descriptions-item label="AI 建议记录"><span data-testid="doctor-ai-record-id">{{ clinical.aiSuggestion?.aiRecordId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="医嘱状态">
              <el-tag :type="medicalOrderReviewStatus.type" effect="light">
                {{ medicalOrderReviewStatus.label }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="医嘱单号">{{ clinical.medicalOrders[0]?.medicalOrderId || clinical.medicalOrders[0]?.id || '-' }}</el-descriptions-item>
            <el-descriptions-item label="医嘱收费单">{{ clinical.medicalOrders[0]?.chargeBillId || '-' }}</el-descriptions-item>
          </el-descriptions>

          <div class="clinical-note">
            <strong>{{ clinical.aiSuggestion?.summary || '等待 AI 辅助诊断建议' }}</strong>
            <span>{{ clinical.aiSuggestion?.examinationSuggestions?.join('、') || 'AI 建议生成后需医生复核，确认后创建正式医嘱与收费单。' }}</span>
          </div>
          <div class="status-list mt-8">
            <div>
              <span>AI 建议待复核</span>
              <strong>{{ clinical.pendingMedicalOrders.length }}</strong>
            </div>
            <div>
              <span>已确认医嘱</span>
              <strong>{{ clinical.medicalOrders.length }}</strong>
            </div>
          </div>
          <el-table :data="clinical.pendingMedicalOrders" empty-text="等待 AI 建议">
            <el-table-column prop="orderType" label="类型" width="116" />
            <el-table-column label="项目" min-width="150">
              <template #default="{ row }">
                <el-input v-model="row.itemName" />
              </template>
            </el-table-column>
            <el-table-column label="数量" width="96">
              <template #default="{ row }">
                <el-input-number v-model="row.quantity" :min="1" controls-position="right" />
              </template>
            </el-table-column>
            <el-table-column label="医嘱说明" min-width="180">
              <template #default="{ row }">
                <el-input v-model="row.instructions" />
              </template>
            </el-table-column>
          </el-table>
          <el-button
            class="wide-action"
            text
            type="primary"
            :disabled="!clinical.pendingMedicalOrders.length"
            :loading="clinical.loading"
            @click="clinical.confirmPendingMedicalOrders()"
          >
            复核确认全部建议
          </el-button>
          <div class="panel-subhead">
            <strong>已确认医嘱</strong>
            <el-tag :type="clinical.medicalOrders.length ? 'success' : 'info'" effect="light">
              {{ clinical.medicalOrders.length ? '已确认' : '待确认' }}
            </el-tag>
          </div>
          <el-table :data="clinical.medicalOrders" empty-text="暂无已确认医嘱">
            <el-table-column prop="medicalOrderId" label="medicalOrderId" width="138" />
            <el-table-column prop="orderType" label="类型" width="116" />
            <el-table-column prop="itemName" label="项目" min-width="150" />
            <el-table-column prop="quantity" label="数量" width="80" />
            <el-table-column prop="status" label="状态" width="110" />
            <el-table-column prop="chargeBillId" label="收费单" width="110" />
          </el-table>
          <div class="panel-subhead">
            <strong>检查/检验结果回流</strong>
            <el-button text type="primary" :disabled="!clinical.visitCaseId" @click="clinical.loadMedicalTechResults()">刷新</el-button>
          </div>
          <el-table :data="clinical.medicalTechResults" empty-text="暂无检查/检验结果" data-testid="doctor-medical-tech-results">
            <el-table-column prop="taskType" label="类型" width="116" />
            <el-table-column prop="itemName" label="项目" min-width="140" />
            <el-table-column prop="status" label="状态" width="148" />
            <el-table-column label="终报结论" min-width="170">
              <template #default="{ row }">
                {{ row.finalResult?.conclusion || row.executionSummary || '-' }}
              </template>
            </el-table-column>
          </el-table>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Prescription</span>
              <h2>处方开具与 AI 审核</h2>
            </div>
            <div class="button-row">
              <el-button
                data-testid="doctor-prescription-review"
                type="warning"
                :disabled="!clinical.visitCaseId"
                :loading="clinical.loading"
                @click="clinical.runDoctorPrescriptionReview()"
              >
                AI 辅助审核
              </el-button>
              <el-button
                data-testid="doctor-prescription-confirm"
                type="success"
                :disabled="!clinical.canConfirmReviewedPrescription || clinical.loading"
                :loading="clinical.loading"
                @click="clinical.confirmReviewedPrescription()"
              >
                确认处方
              </el-button>
            </div>
          </div>
          <el-form label-position="top" class="inline-form">
            <el-form-item label="处方模板">
              <el-select
                data-testid="doctor-prescription-template"
                :model-value="clinical.selectedPrescriptionTemplate?.id"
                placeholder="选择常用模板"
                filterable
                @change="clinical.applyPrescriptionTemplate"
              >
                <el-option
                  v-for="template in clinical.prescriptionTemplates"
                  :key="String(template.id)"
                  :label="template.name || template.templateCode || String(template.id)"
                  :value="template.id"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="诊断结论">
              <el-input v-model="clinical.prescriptionDiagnosisSummary" data-testid="doctor-diagnosis-summary" />
            </el-form-item>
          </el-form>
          <el-table :data="clinical.prescriptionDraftItems" empty-text="选择模板或新增药品">
            <el-table-column label="药品" min-width="150">
              <template #default="{ row }">
                <el-input v-model="row.drugName" data-testid="doctor-rx-drug-name" />
              </template>
            </el-table-column>
            <el-table-column label="剂量" width="110">
              <template #default="{ row }">
                <el-input v-model="row.dosage" />
              </template>
            </el-table-column>
            <el-table-column label="用法" width="110">
              <template #default="{ row }">
                <el-input v-model="row.usageMethod" />
              </template>
            </el-table-column>
            <el-table-column label="频次" width="110">
              <template #default="{ row }">
                <el-input v-model="row.frequency" />
              </template>
            </el-table-column>
            <el-table-column label="数量" width="96">
              <template #default="{ row }">
                <el-input-number v-model="row.quantity" :min="1" controls-position="right" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="88">
              <template #default="{ $index }">
                <el-button text type="danger" @click="clinical.removePrescriptionItem($index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <div class="button-row">
            <el-button text type="primary" @click="clinical.addPrescriptionItem()">新增药品</el-button>
            <el-button
              text
              type="success"
              :disabled="!clinical.prescriptionDraftItems.length"
              @click="clinical.savePersonalPrescriptionTemplate()"
            >
              保存为个人模板
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>prescriptionId</dt><dd data-testid="doctor-prescription-id">{{ clinical.prescriptionId || '-' }}</dd></div>
            <div><dt>aiReviewId</dt><dd>{{ clinical.aiReview?.aiReviewId || clinical.aiReview?.id || '-' }}</dd></div>
            <div><dt>chargeBillId</dt><dd>{{ clinical.prescriptionBillId || '-' }}</dd></div>
            <div><dt>riskLevel</dt><dd>{{ clinical.aiReview?.riskLevel || '-' }}</dd></div>
          </dl>
          <div class="panel-subhead">
            <strong>AI 审核预览</strong>
            <el-tag :type="prescriptionReviewTag.type" effect="light">
              {{ prescriptionReviewTag.label }}
            </el-tag>
          </div>
          <el-alert
            v-if="prescriptionReviewChangedMessage"
            class="mb-12"
            type="warning"
            :closable="false"
            :title="prescriptionReviewChangedMessage"
          />
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="风险等级">{{ clinical.aiReview?.riskLevel || '-' }}</el-descriptions-item>
            <el-descriptions-item label="用药建议">{{ clinical.aiReview?.medicationSuggestions || '-' }}</el-descriptions-item>
            <el-descriptions-item label="相互作用">{{ clinical.aiReview?.interactionWarnings || '-' }}</el-descriptions-item>
            <el-descriptions-item label="原始结果">{{ clinical.aiReview?.rawResult || '-' }}</el-descriptions-item>
          </el-descriptions>
          <div class="panel-subhead">
            <strong>历史处方与 AI 审核</strong>
            <el-button text type="primary" @click="clinical.loadDoctorPrescriptionHistory()">刷新</el-button>
          </div>
          <el-table :data="clinical.doctorPrescriptions" empty-text="暂无历史处方" data-testid="doctor-prescription-history">
            <el-table-column prop="prescriptionNo" label="处方号" min-width="132" />
            <el-table-column prop="diagnosisSummary" label="诊断" min-width="126" />
            <el-table-column prop="status" label="状态" width="102" />
            <el-table-column label="风险" width="82">
              <template #default="{ row }">
                <el-tag size="small" :type="row.aiReview?.riskLevel === 'HIGH' || row.aiReview?.riskLevel === 'CRITICAL' ? 'danger' : 'success'">
                  {{ row.aiReview?.riskLevel || '-' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="审核结果" min-width="180">
              <template #default="{ row }">
                {{ row.aiReview?.interactionWarnings || row.aiReview?.medicationSuggestions || '-' }}
              </template>
            </el-table-column>
          </el-table>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">AI Stream</span>
              <h2>业务流式响应</h2>
            </div>
            <el-tag :type="activeAiStream?.status === 'COMPLETED' ? 'success' : activeAiStream?.status === 'FAILED' ? 'danger' : 'warning'" effect="light">
              {{ activeAiStream?.status || 'READY' }}
            </el-tag>
          </div>
          <dl class="id-list">
            <div><dt>场景</dt><dd>{{ activeAiStream?.title || '-' }}</dd></div>
            <div><dt>sessionNo</dt><dd data-testid="doctor-business-stream-session">{{ activeAiStream?.streamSessionNo || '-' }}</dd></div>
            <div><dt>aiRecordId</dt><dd>{{ activeAiStream?.aiRecordId || '-' }}</dd></div>
          </dl>
          <pre data-testid="doctor-business-stream-output" class="stream-output compact-stream">{{ activeAiStream?.content || activeAiStream?.error || '诊疗建议、处方审核和病历生成会在业务按钮执行时先产生流式结果。' }}</pre>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Medical Record</span>
              <h2>AI 草稿、正式病历与归档</h2>
            </div>
            <div class="button-row">
              <el-button
                type="primary"
                text
                :disabled="!clinical.canGenerateMedicalRecordDraft || clinical.loading"
                :loading="clinical.loading"
                @click="clinical.runDoctorMedicalRecordDraft()"
              >
                AI 生成病历
              </el-button>
              <el-button
                type="success"
                text
                :disabled="!clinical.canSaveConfirmedMedicalRecord || clinical.loading"
                :loading="clinical.loading"
                @click="clinical.saveConfirmedMedicalRecord()"
              >
                保存正式病历
              </el-button>
              <el-button
                type="warning"
                text
                :disabled="!clinical.canArchiveCurrentVisit || clinical.loading"
                :loading="clinical.loading"
                @click="clinical.archiveCurrentVisit()"
              >
                归档就诊
              </el-button>
            </div>
          </div>
          <div class="panel-subhead">
            <strong>病历流程</strong>
            <el-tag :type="medicalRecordWorkflowTag.type" effect="light">
              {{ medicalRecordWorkflowTag.label }}
            </el-tag>
          </div>
          <el-alert
            v-if="clinical.prescription && !clinical.medicalRecordPrescription"
            class="mb-12"
            type="warning"
            :closable="false"
            title="处方尚未确认，确认处方后才能生成病历草稿"
          />
          <el-form label-position="top" class="inline-form">
            <el-form-item label="主诉">
              <el-input v-model="clinical.medicalRecordContent.chiefComplaint" />
            </el-form-item>
            <el-form-item label="现病史">
              <el-input v-model="clinical.medicalRecordContent.presentIllness" type="textarea" :rows="2" />
            </el-form-item>
            <el-form-item label="既往史">
              <el-input v-model="clinical.medicalRecordContent.pastHistory" />
            </el-form-item>
            <el-form-item label="体格检查">
              <el-input v-model="clinical.medicalRecordContent.physicalExam" />
            </el-form-item>
            <el-form-item label="检查检验摘要">
              <el-input v-model="clinical.medicalRecordContent.auxiliaryExamSummary" type="textarea" :rows="2" />
            </el-form-item>
            <el-form-item label="诊断与治疗意见">
              <el-input v-model="clinical.medicalRecordContent.diagnosis" />
              <el-input v-model="clinical.medicalRecordContent.treatmentAdvice" class="mt-8" />
            </el-form-item>
          </el-form>
          <div class="status-list">
            <div>
              <span>draftId</span>
              <strong>{{ clinical.medicalRecordDraftId || '-' }}</strong>
            </div>
            <div>
              <span>medicalRecordId</span>
              <strong data-testid="doctor-medical-record-id">{{ clinical.medicalRecordId || '-' }}</strong>
            </div>
            <div>
              <span>archiveId</span>
              <strong>{{ clinical.archive?.archiveId || '-' }}</strong>
            </div>
            <div>
              <span>archiveStatus</span>
              <strong data-testid="doctor-archive-status">{{ clinical.archiveStatus || '-' }}</strong>
            </div>
          </div>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Visit Summary</span>
              <h2>患者与预问诊摘要</h2>
            </div>
            <el-icon><Memo /></el-icon>
          </div>
          <div class="clinical-note">
            <strong>{{ currentVisit?.patientName || clinical.patientName }}</strong>
            <span>{{ currentVisit?.chiefComplaint || clinical.triage?.summary || '等待接诊后展示患者摘要。' }}</span>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="历史病历查询">
              <el-input v-model="clinical.recordSearchKeyword" placeholder="患者姓名或患者ID" />
            </el-form-item>
            <el-button class="wide-action" type="primary" text @click="clinical.searchMedicalRecords()">查询病案</el-button>
          </el-form>
          <el-table :data="clinical.doctorMedicalRecords" empty-text="暂无历史病历">
            <el-table-column prop="recordId" label="recordId" width="110" />
            <el-table-column prop="patientName" label="患者" width="90" />
            <el-table-column prop="diagnosis" label="诊断" min-width="130" />
            <el-table-column prop="archiveStatus" label="归档" width="90" />
            <el-table-column label="操作" width="86">
              <template #default="{ row }">
                <el-button text type="primary" @click="clinical.viewDoctorMedicalRecord(row)">查看</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-descriptions
            v-if="clinical.selectedDoctorMedicalRecord"
            class="mt-8"
            :column="1"
            border
            size="small"
          >
            <el-descriptions-item label="主诉">
              {{ clinical.selectedDoctorMedicalRecord.chiefComplaint || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="现病史">
              {{ clinical.selectedDoctorMedicalRecord.presentIllness || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="既往史">
              {{ clinical.selectedDoctorMedicalRecord.pastHistory || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="体格检查">
              {{ clinical.selectedDoctorMedicalRecord.physicalExam || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="辅助检查">
              {{ clinical.selectedDoctorMedicalRecord.auxiliaryExamSummary || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="处置摘要">
              {{ clinical.selectedDoctorMedicalRecord.treatmentSummary || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="诊断">
              {{ clinical.selectedDoctorMedicalRecord.diagnosis || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="治疗意见">
              {{ clinical.selectedDoctorMedicalRecord.treatmentAdvice || '-' }}
            </el-descriptions-item>
          </el-descriptions>
        </section>
      </aside>
    </section>
  </main>
</template>
