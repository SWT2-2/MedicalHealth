<script setup lang="ts">
import { computed } from 'vue'
import { Check, DocumentAdd, MagicStick, Notebook, Phone, WarnTriangleFilled } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'
import { useVisitEncounterStore } from '../stores/visitEncounter'

const clinic = useClinicStore()
const encounter = useVisitEncounterStore()

const visitBadges = computed(() => [
  { label: '过敏史', value: clinic.patient.allergy || '未登记', tone: clinic.patient.allergy ? 'danger' : 'success' },
  { label: '预问诊', value: clinic.triage.recordId ? '已绑定' : '未绑定', tone: clinic.triage.recordId ? 'success' : 'warning' },
  { label: '费用', value: clinic.registration.payment || '-', tone: clinic.registration.payment === 'PAID' ? 'success' : 'warning' },
  { label: 'AI风险', value: clinic.prescription.risk || '-', tone: clinic.prescription.risk === 'HIGH' ? 'danger' : 'warning' },
])
const patientInitial = computed(() => (clinic.patient.name || '患').slice(0, 1))

async function saveDiagnosis() {
  await encounter.saveDiagnosis(clinic.visitCaseId)
  if (!clinic.diagnosis) clinic.diagnosis = encounter.diagnosisName
}

async function createPrescriptionFromTemplate() {
  const prescription = await encounter.createPrescription(clinic.visitCaseId, clinic.patient.id)
  if (prescription) {
    clinic.prescription.id = String(prescription.prescriptionId || prescription.id || encounter.prescriptionId)
    clinic.prescription.template = clinic.prescription.template || '成人急性呼吸道感染方案'
    clinic.prescription.status = String(prescription.status || 'DRAFT')
    clinic.prescription.items = [...encounter.prescriptionDraft.items]
  }
}

async function reviewCurrentPrescription() {
  const review = await encounter.reviewPrescription(clinic.prescription.id)
  if (review) {
    clinic.prescription.aiReviewId = encounter.aiReviewId
    clinic.prescription.risk = String(review.riskLevel || review.risk || 'LOW')
  }
}

async function confirmCurrentPrescription() {
  const prescription = await encounter.confirmPrescription(clinic.prescription.id, clinic.prescription.aiReviewId || encounter.aiReviewId)
  if (prescription) clinic.prescription.status = String(prescription.status || 'CONFIRMED')
}

async function generateRecordDraft() {
  const draft = await encounter.generateMedicalRecord(clinic.visitCaseId, clinic.patient.id, clinic.patient.name)
  if (draft) {
    clinic.archive.recordId = String(draft.draftId || draft.id || clinic.archive.recordId || '')
  }
}

async function saveRecord() {
  const record = await encounter.saveMedicalRecord(clinic.visitCaseId, clinic.patient.id, clinic.patient.name)
  if (record) {
    clinic.archive.recordId = String(record.medicalRecordId || record.recordId || record.id || clinic.archive.recordId || '')
  }
}
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-4">
      <PanelHeader eyebrow="候诊队列" title="候诊队列">
        <el-button
          :icon="Phone"
          type="primary"
          :loading="clinic.actionLoading.callNext"
          :disabled="clinic.actionLoading.callNext"
          @click="clinic.callNext"
        >
          叫下一位
        </el-button>
      </PanelHeader>
      <div class="queue-list">
        <button
          v-for="ticket in clinic.queue"
          :key="ticket.id"
          type="button"
          :class="{ active: clinic.activeTicket?.id === ticket.id }"
          :disabled="clinic.actionLoading.callQueueTicket || clinic.actionLoading.acceptQueueTicket"
          @click="clinic.handleQueueTicket(ticket)"
        >
          <strong>{{ ticket.no }}</strong>
          <span>{{ ticket.patient }}</span>
          <el-tag size="small" effect="plain">{{ ticket.status }}</el-tag>
        </button>
      </div>
      <div v-if="!clinic.queue.length" class="empty-panel compact">
        <strong>候诊队列为空</strong>
        <span>当前医生暂无待呼叫患者。</span>
      </div>
    </section>

    <section class="work-card span-8 doctor-hero-card">
      <PanelHeader eyebrow="就诊记录" title="坐诊工作台">
        <el-button
          :icon="Check"
          :loading="clinic.actionLoading.acceptVisit"
          :disabled="clinic.actionLoading.acceptVisit || !clinic.visitCaseId"
          @click="clinic.acceptVisit"
        >
          保存接诊
        </el-button>
      </PanelHeader>
      <div v-if="clinic.hasCase" class="patient-strip">
        <div class="patient-avatar">{{ patientInitial }}</div>
        <div class="patient-strip-main">
          <strong>{{ clinic.patient.name || '未命名患者' }} · {{ clinic.patient.gender || '-' }} · {{ clinic.patient.age || '-' }}岁</strong>
          <span>{{ clinic.visitCaseId || '-' }} / {{ clinic.registration.department || '-' }} / {{ clinic.registration.time || '-' }}</span>
        </div>
        <div class="visit-badges">
          <span v-for="badge in visitBadges" :key="badge.label" :class="['visit-badge', badge.tone]">
            {{ badge.label }} {{ badge.value }}
          </span>
        </div>
      </div>
      <div v-else class="empty-panel">
        <strong>暂无接诊对象</strong>
        <span>呼叫或选择候诊患者后，将在此处展示就诊记录。</span>
      </div>
      <div class="clinic-two-col">
        <div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="患者">{{ clinic.patient.name }}</el-descriptions-item>
            <el-descriptions-item label="过敏史">{{ clinic.patient.allergy }}</el-descriptions-item>
            <el-descriptions-item label="就诊记录">{{ clinic.visitCaseId }}</el-descriptions-item>
            <el-descriptions-item label="分诊">{{ clinic.triage.department }}</el-descriptions-item>
          </el-descriptions>
          <el-input v-model="clinic.initialConsultation" class="mt" :rows="4" type="textarea" />
        </div>
        <div class="ai-advice-box">
          <span>AI 预问诊摘要</span>
          <p>{{ clinic.chiefComplaint || '暂无预问诊摘要' }}</p>
          <small>{{ clinic.triage.ragHits.join(' / ') || '-' }}</small>
        </div>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="辅助诊断" title="辅助诊断与医嘱建议">
        <el-button
          :icon="MagicStick"
          type="primary"
          :loading="clinic.actionLoading.aiSuggestion"
          :disabled="clinic.actionLoading.aiSuggestion || !clinic.visitCaseId"
          @click="clinic.generateAiSuggestion"
        >
          生成建议
        </el-button>
      </PanelHeader>
      <div class="diagnosis-card">
        <el-input v-model="encounter.diagnosisName" placeholder="诊断结论" />
        <p>{{ clinic.aiSuggestion.note || '生成后展示诊断依据、医嘱与处置建议。' }}</p>
        <div class="tag-row">
          <el-tag v-for="item in clinic.aiSuggestion.differential" :key="item" type="info">{{ item }}</el-tag>
        </div>
      </div>
      <el-table :data="clinic.orders" size="small" class="clean-table mt">
        <el-table-column prop="name" label="医嘱" />
        <el-table-column prop="type" label="类型" width="130" />
        <el-table-column label="支付" width="90">
          <template #default="{ row }">
            <el-tag :type="row.payment === 'PAID' ? 'success' : 'warning'" effect="light">{{ row.payment }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="170" />
      </el-table>
      <div v-if="!clinic.orders.length" class="empty-panel compact mt">
        <strong>暂无医嘱</strong>
        <span>录入或生成建议后再确认医嘱。</span>
      </div>
      <div class="doctor-action-grid mt">
        <el-select v-model="encounter.medicalOrderDraft.orderType" class="full-select">
          <el-option label="检查" value="EXAMINATION" />
          <el-option label="检验" value="LAB_TEST" />
          <el-option label="处置" value="TREATMENT" />
        </el-select>
        <el-input v-model="encounter.medicalOrderDraft.itemName" placeholder="医嘱项目" />
        <el-button
          :icon="Check"
          :loading="encounter.actionLoading.diagnosis"
          :disabled="encounter.actionLoading.diagnosis || !clinic.visitCaseId"
          @click="saveDiagnosis"
        >
          保存诊断
        </el-button>
        <el-button
          :icon="DocumentAdd"
          type="primary"
          :loading="encounter.actionLoading.order || clinic.actionLoading.confirmOrders"
          :disabled="(encounter.actionLoading.order || clinic.actionLoading.confirmOrders) || !clinic.visitCaseId"
          @click="encounter.confirmMedicalOrder(clinic.visitCaseId)"
        >
          确认医嘱并生成费用
        </el-button>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="处方审核" title="处方模板与AI审核">
        <div class="button-row">
          <el-button
            :icon="DocumentAdd"
            :loading="encounter.actionLoading.prescription"
            :disabled="encounter.actionLoading.prescription || !clinic.visitCaseId || !clinic.patient.id"
            @click="createPrescriptionFromTemplate"
          >
            套用模板开方
          </el-button>
          <el-button
            :icon="WarnTriangleFilled"
            type="warning"
            :loading="encounter.actionLoading.review || clinic.actionLoading.reviewPrescription"
            :disabled="(encounter.actionLoading.review || clinic.actionLoading.reviewPrescription) || !clinic.prescription.id"
            @click="reviewCurrentPrescription"
          >
            AI辅助审核
          </el-button>
        </div>
      </PanelHeader>
      <div class="rx-template rx-template-polished">
        <div>
          <span>套用模板</span>
          <strong>{{ clinic.prescription.template }}</strong>
        </div>
        <div>
          <span>审核记录</span>
          <strong>{{ clinic.prescription.aiReviewId }}</strong>
        </div>
        <el-tag :type="clinic.prescription.risk === 'MEDIUM' ? 'warning' : 'success'">风险 {{ clinic.prescription.risk }}</el-tag>
      </div>
      <div class="medicine-list compact">
        <article v-for="item in clinic.prescription.items" :key="item.name">
          <div>
            <strong>{{ item.name }}</strong>
            <small>{{ item.days }} 天疗程</small>
          </div>
          <span>{{ item.dose }} · {{ item.frequency }}</span>
        </article>
      </div>
      <div v-if="!clinic.prescription.items.length" class="empty-panel compact">
        <strong>暂无处方药品</strong>
        <span>处方保存后可发起审核。</span>
      </div>
      <el-button
        class="mt"
        type="success"
        :loading="encounter.actionLoading.confirmPrescription"
        :disabled="encounter.actionLoading.confirmPrescription || !clinic.prescription.id || !(clinic.prescription.aiReviewId || encounter.aiReviewId)"
        @click="confirmCurrentPrescription"
      >
        医生确认处方
      </el-button>
      <el-alert title="确认处方前必须绑定当前处方版本的 AI 审核记录，医生保留最终确认权。" type="warning" :closable="false" />
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Case Archive" title="病案、病历与归档">
        <div class="button-row">
          <el-button
            :icon="Notebook"
            :loading="encounter.actionLoading.medicalRecord"
            :disabled="encounter.actionLoading.medicalRecord || !clinic.visitCaseId"
            @click="generateRecordDraft"
          >
            AI生成病历
          </el-button>
          <el-button
            :loading="encounter.actionLoading.saveRecord"
            :disabled="encounter.actionLoading.saveRecord || !clinic.visitCaseId"
            @click="saveRecord"
          >
            保存正式病历
          </el-button>
          <el-button
            type="success"
            :loading="clinic.actionLoading.archive"
            :disabled="clinic.actionLoading.archive || !clinic.visitCaseId"
            @click="clinic.archiveCase"
          >
            确认归档
          </el-button>
        </div>
      </PanelHeader>
      <div class="archive-grid">
        <article><span>病历草稿</span><strong>{{ clinic.archive.recordId || '-' }}</strong><p>{{ clinic.initialConsultation || '暂无初诊记录。' }}</p></article>
        <article><span>完整性检查</span><strong>{{ clinic.archive.readiness || '-' }}</strong><p>{{ clinic.archive.warnings.join('；') || '暂无检查结果。' }}</p></article>
        <article><span>归档状态</span><strong>{{ clinic.archive.status || '-' }}</strong><p>{{ clinic.visitCaseId ? '归档将关联本次就诊记录。' : '暂无可归档记录。' }}</p></article>
        <article><span>通知状态</span><strong>{{ clinic.error ? 'ERROR' : 'READY' }}</strong><p>{{ clinic.error || '关键节点完成后会产生通知。' }}</p></article>
      </div>
    </section>
  </div>
</template>
