<script setup lang="ts">
import { Check, DataAnalysis, View } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'
import { useMedicalExecutionStore } from '../stores/medicalExecution'

const clinic = useClinicStore()
const execution = useMedicalExecutionStore()
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-5">
      <PanelHeader eyebrow="Tasks" title="检查检验任务">
        <div class="button-row">
          <el-button :loading="execution.loading" :disabled="execution.loading" @click="execution.loadMedicalTechTasks">刷新</el-button>
          <el-button
            :loading="execution.actionLoading.accept"
            :disabled="execution.actionLoading.accept || !clinic.medicalTechTask.id"
            @click="execution.runMedicalTechStep('accept', clinic.medicalTechTask.id)"
          >
            接收
          </el-button>
          <el-button
            :loading="execution.actionLoading.collect"
            :disabled="execution.actionLoading.collect || !clinic.medicalTechTask.id"
            @click="execution.runMedicalTechStep('collect', clinic.medicalTechTask.id)"
          >
            采样
          </el-button>
        </div>
      </PanelHeader>
      <div v-if="clinic.medicalTechTask.id" class="task-card active">
        <span>{{ clinic.medicalTechTask.id }}</span>
        <strong>{{ clinic.orders.find((item) => item.type !== 'TREATMENT')?.name || '检查检验任务' }}</strong>
        <p>{{ clinic.medicalTechTask.status }} / {{ clinic.medicalTechTask.collectionStatus }}</p>
      </div>
      <div v-else class="empty-panel compact">
        <strong>暂无检查检验任务</strong>
        <span>任务创建后将在此处进入结果确认流程。</span>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Image AI" title="影像AI分析展示">
        <el-button
          :icon="View"
          type="primary"
          :loading="execution.actionLoading.imageAnalysis"
          :disabled="execution.actionLoading.imageAnalysis || !clinic.medicalTechTask.id"
          @click="execution.requestImageAnalysis(clinic.medicalTechTask.id)"
        >
          生成影像分析
        </el-button>
      </PanelHeader>
      <div v-if="clinic.medicalTechTask.id" class="image-analysis">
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
      <div v-else class="empty-panel">
        <strong>暂无影像数据</strong>
        <span>检查任务完成采集后显示分析结果。</span>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="AI Preliminary Report" title="AI初步报告">
        <el-button
          :icon="DataAnalysis"
          :loading="execution.actionLoading.aiReport"
          :disabled="execution.actionLoading.aiReport || !clinic.medicalTechTask.id"
          @click="execution.generateAiReport(clinic.medicalTechTask.id)"
        >
          生成初报
        </el-button>
      </PanelHeader>
      <div class="report-paper">
        <strong>{{ clinic.medicalTechTask.aiReport || '暂无初步报告' }}</strong>
        <p>模型输出必须经检查/检验医生复核，最终结果才能回流门诊医生端。</p>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Final Result" title="最终结果录入">
        <el-button
          :icon="Check"
          type="success"
          :loading="execution.actionLoading.finalResult || clinic.actionLoading.medicalTech"
          :disabled="(execution.actionLoading.finalResult || clinic.actionLoading.medicalTech) || !clinic.medicalTechTask.id || !clinic.medicalTechTask.finalResult.trim()"
          @click="execution.saveFinalResult(clinic.medicalTechTask.id, clinic.medicalTechTask.finalResult)"
        >
          确认结果
        </el-button>
      </PanelHeader>
      <el-input v-model="clinic.medicalTechTask.finalResult" :rows="6" type="textarea" />
      <el-alert class="mt" title="结果确认后推送实时通知，并刷新门诊医生就诊概览。" type="success" :closable="false" />
    </section>
  </div>
</template>
