<script setup lang="ts">
import { Check, DocumentAdd, MagicStick, Phone, WarnTriangleFilled } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'

const clinic = useClinicStore()

const visitBadges = [
  { label: '过敏史', value: '头孢类', tone: 'danger' },
  { label: '预问诊', value: '已绑定', tone: 'success' },
  { label: '费用', value: '已支付', tone: 'success' },
  { label: 'AI风险', value: '中', tone: 'warning' },
]
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-4">
      <PanelHeader eyebrow="Queue" title="候诊队列">
        <el-button :icon="Phone" type="primary" @click="clinic.callNext">叫下一位</el-button>
      </PanelHeader>
      <div class="queue-list">
        <button v-for="ticket in clinic.queue" :key="ticket.id" :class="{ active: clinic.activeTicket?.id === ticket.id }">
          <strong>{{ ticket.no }}</strong>
          <span>{{ ticket.patient }}</span>
          <el-tag size="small" effect="plain">{{ ticket.status }}</el-tag>
        </button>
      </div>
    </section>

    <section class="work-card span-8 doctor-hero-card">
      <PanelHeader eyebrow="Visit Case" title="坐诊工作台">
        <el-button :icon="Check" @click="clinic.acceptVisit">接诊</el-button>
      </PanelHeader>
      <div class="patient-strip">
        <div class="patient-avatar">{{ clinic.patient.name.slice(0, 1) }}</div>
        <div class="patient-strip-main">
          <strong>{{ clinic.patient.name }} · {{ clinic.patient.gender }} · {{ clinic.patient.age }}岁</strong>
          <span>{{ clinic.visitCaseId }} / {{ clinic.registration.department }} / {{ clinic.registration.time }}</span>
        </div>
        <div class="visit-badges">
          <span v-for="badge in visitBadges" :key="badge.label" :class="['visit-badge', badge.tone]">
            {{ badge.label }} {{ badge.value }}
          </span>
        </div>
      </div>
      <div class="clinic-two-col">
        <div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="患者">{{ clinic.patient.name }}</el-descriptions-item>
            <el-descriptions-item label="过敏史">{{ clinic.patient.allergy }}</el-descriptions-item>
            <el-descriptions-item label="VisitCase">{{ clinic.visitCaseId }}</el-descriptions-item>
            <el-descriptions-item label="分诊">{{ clinic.triage.department }}</el-descriptions-item>
          </el-descriptions>
          <el-input v-model="clinic.initialConsultation" class="mt" :rows="4" type="textarea" />
        </div>
        <div class="ai-advice-box">
          <span>AI 预问诊摘要</span>
          <p>{{ clinic.chiefComplaint }}</p>
          <small>{{ clinic.triage.ragHits.join(' / ') }}</small>
        </div>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="AI Diagnosis" title="辅助诊断与医嘱建议">
        <el-button :icon="MagicStick" type="primary">生成建议</el-button>
      </PanelHeader>
      <div class="diagnosis-card">
        <strong>{{ clinic.diagnosis }}</strong>
        <p>{{ clinic.aiSuggestion.note }}</p>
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
      <el-button class="mt" :icon="DocumentAdd" @click="clinic.confirmOrders">确认医嘱并生成费用</el-button>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Prescription" title="处方模板与AI审核">
        <el-button :icon="WarnTriangleFilled" type="warning" @click="clinic.reviewPrescription">AI辅助审核</el-button>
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
      <el-alert title="确认处方前必须绑定当前处方版本的 AI 审核记录，医生保留最终确认权。" type="warning" :closable="false" />
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Case Archive" title="病案、病历与归档">
        <el-button type="success" @click="clinic.archiveCase">确认归档</el-button>
      </PanelHeader>
      <div class="archive-grid">
        <article><span>AI病历草稿</span><strong>{{ clinic.archive.recordId }}</strong><p>主诉、现病史、检查检验摘要、处置与用药建议已回填。</p></article>
        <article><span>完整性检查</span><strong>{{ clinic.archive.readiness }}</strong><p>{{ clinic.archive.warnings.join('；') }}</p></article>
        <article><span>归档状态</span><strong>{{ clinic.archive.status }}</strong><p>挂号、初诊、医技、处置、处方、收费、发药均关联到本次 VisitCase。</p></article>
        <article><span>通知状态</span><strong>WS_DELIVERED</strong><p>检查结果、处方风险与病案可归档通知均可补拉。</p></article>
      </div>
    </section>
  </div>
</template>
