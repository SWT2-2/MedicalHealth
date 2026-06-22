<script setup lang="ts">
import { ChatDotRound, CreditCard, DocumentChecked, VideoPlay } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'

const clinic = useClinicStore()
</script>

<template>
  <div class="patient-layout">
    <section class="phone-shell">
      <div class="phone-status">
        <span>09:30</span>
        <strong>CloudClinic</strong>
        <i />
      </div>
      <div class="phone-content">
        <p class="eyebrow">Patient Mobile</p>
        <h2>{{ clinic.patient.name }}，今天由 AI 先帮你整理病情</h2>
        <el-input v-model="clinic.chiefComplaint" :rows="5" type="textarea" resize="none" />
        <el-button type="primary" :icon="ChatDotRound" @click="clinic.runTriage">开始智能分诊</el-button>

        <section class="mobile-result">
          <span>推荐科室</span>
          <strong>{{ clinic.triage.department }}</strong>
          <p>{{ clinic.triage.reason }}</p>
          <el-tag type="warning">紧急程度 {{ clinic.triage.urgency }}</el-tag>
        </section>

        <section class="mobile-card">
          <span>已挂号</span>
          <strong>{{ clinic.registration.doctor }}</strong>
          <p>{{ clinic.registration.time }} / {{ clinic.queue[0].no }}</p>
        </section>
      </div>
    </section>

    <section class="page-grid patient-main">
      <section class="work-card span-7">
        <PanelHeader eyebrow="Triage to Registration" title="预问诊与挂号连续体验">
          <el-button :icon="VideoPlay" type="primary" @click="clinic.runTriage">模拟流式问诊</el-button>
        </PanelHeader>
        <div class="chat-timeline">
          <div class="chat-row patient">
            <span>患者</span>
            <p>{{ clinic.chiefComplaint }}</p>
          </div>
        <div class="chat-row ai">
          <span>AI</span>
          <p>{{ clinic.triage.reason }}</p>
          <div class="tag-row">
            <el-tag v-for="hit in clinic.triage.ragHits" :key="hit" effect="plain">{{ hit }}</el-tag>
          </div>
        </div>
        </div>
      </section>

      <section class="work-card span-5">
        <PanelHeader eyebrow="Payment" title="费用与状态">
          <el-button :icon="CreditCard">模拟支付</el-button>
        </PanelHeader>
        <div class="status-stack">
          <div><span>挂号费</span><strong>{{ clinic.registration.payment }}</strong></div>
          <div><span>检查检验</span><strong>{{ clinic.orders[1].payment }}</strong></div>
          <div><span>处方费用</span><strong>{{ clinic.bill.paid }} 元</strong></div>
          <div><span>发票</span><strong>{{ clinic.bill.invoiceNo }}</strong></div>
        </div>
      </section>

      <section class="work-card span-6">
        <PanelHeader eyebrow="Prescription" title="处方与取药" />
        <div class="medicine-list">
          <article v-for="item in clinic.prescription.items" :key="item.name">
            <strong>{{ item.name }}</strong>
            <span>{{ item.dose }} / {{ item.frequency }} / {{ item.days }}天</span>
          </article>
        </div>
        <el-alert :title="`药房状态：${clinic.pharmacy.status}，${clinic.pharmacy.prepareLine}`" type="success" :closable="false" />
      </section>

      <section class="work-card span-6">
        <PanelHeader eyebrow="Medical Record" title="电子病历">
          <el-button :icon="DocumentChecked" @click="clinic.archiveCase">刷新病案</el-button>
        </PanelHeader>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="病历号">{{ clinic.archive.recordId }}</el-descriptions-item>
          <el-descriptions-item label="诊断">{{ clinic.diagnosis }}</el-descriptions-item>
          <el-descriptions-item label="归档状态">{{ clinic.archive.status }}</el-descriptions-item>
        </el-descriptions>
      </section>
    </section>
  </div>
</template>
