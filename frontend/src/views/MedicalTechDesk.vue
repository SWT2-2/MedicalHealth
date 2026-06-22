<script setup lang="ts">
import { Check, DataAnalysis, View } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'

const clinic = useClinicStore()
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-5">
      <PanelHeader eyebrow="Tasks" title="检查检验任务">
        <el-button :icon="Check" @click="clinic.completeMedicalTech">确认最终结果</el-button>
      </PanelHeader>
      <div class="task-card active">
        <span>{{ clinic.medicalTechTask.id }}</span>
        <strong>血常规 + CRP</strong>
        <p>{{ clinic.medicalTechTask.status }} / {{ clinic.medicalTechTask.sample }}</p>
      </div>
      <div class="task-card">
        <span>MT-DR-7819</span>
        <strong>胸部 DR</strong>
        <p>影像 AI 分析已生成，等待复核。</p>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Image AI" title="影像AI分析展示">
        <el-button :icon="View" type="primary">重新分析</el-button>
      </PanelHeader>
      <div class="image-analysis">
        <div class="ct-frame">
          <span class="hotspot one" />
          <span class="hotspot two" />
          <span class="scan-sweep" />
        </div>
        <div>
          <el-statistic title="异常置信度" :value="0.78" />
          <p>{{ clinic.medicalTechTask.imageAnalysis }}</p>
          <div class="tag-row">
            <el-tag type="warning">需人工复核</el-tag>
            <el-tag>肺纹理</el-tag>
            <el-tag>未见实变</el-tag>
          </div>
        </div>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="AI Preliminary Report" title="AI初步报告">
        <el-button :icon="DataAnalysis">生成初报</el-button>
      </PanelHeader>
      <div class="report-paper">
        <strong>{{ clinic.medicalTechTask.aiReport }}</strong>
        <p>模型输出必须经检查/检验医生复核，最终结果才能回流门诊医生端。</p>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Final Result" title="最终结果录入" />
      <el-input v-model="clinic.medicalTechTask.finalResult" :rows="6" type="textarea" />
      <el-alert class="mt" title="结果确认后推送 WebSocket 通知，并刷新门诊医生 VisitOverview。" type="success" :closable="false" />
    </section>
  </div>
</template>
