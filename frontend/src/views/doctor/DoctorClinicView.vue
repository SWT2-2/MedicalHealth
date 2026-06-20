<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import {
  Checked,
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
            <el-descriptions-item label="医嘱单号">{{ clinical.medicalOrders[0]?.medicalOrderId || clinical.medicalOrders[0]?.id || '-' }}</el-descriptions-item>
            <el-descriptions-item label="医嘱收费单">{{ clinical.medicalOrders[0]?.chargeBillId || '-' }}</el-descriptions-item>
          </el-descriptions>

          <div class="clinical-note">
            <strong>{{ clinical.aiSuggestion?.summary || '等待 AI 辅助诊断建议' }}</strong>
            <span>{{ clinical.aiSuggestion?.examinationSuggestions?.join('、') || '确认后会生成检查/检验/处置建议，并创建收费单。' }}</span>
          </div>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Prescription</span>
              <h2>处方开具与 AI 审核</h2>
            </div>
            <el-button
              data-testid="doctor-prescription-record"
              type="warning"
              :disabled="!clinical.visitCaseId"
              :loading="clinical.loading"
              @click="clinical.runDoctorPrescriptionRecord()"
            >
              处方病历归档
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>prescriptionId</dt><dd data-testid="doctor-prescription-id">{{ clinical.prescriptionId || '-' }}</dd></div>
            <div><dt>aiReviewId</dt><dd>{{ clinical.aiReview?.aiReviewId || '-' }}</dd></div>
            <div><dt>chargeBillId</dt><dd>{{ clinical.prescriptionBillId || '-' }}</dd></div>
            <div><dt>riskLevel</dt><dd>{{ clinical.aiReview?.riskLevel || '-' }}</dd></div>
          </dl>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Medical Record</span>
              <h2>AI 草稿、正式病历与归档</h2>
            </div>
            <el-icon><Checked /></el-icon>
          </div>
          <div class="status-list">
            <div>
              <span>draftId</span>
              <strong>{{ clinical.medicalRecordDraft?.draftId || '-' }}</strong>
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
        </section>
      </aside>
    </section>
  </main>
</template>
